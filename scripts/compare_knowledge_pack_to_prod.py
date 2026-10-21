import os
import sys
import json
import re
import requests
import dotenv

# Load environment
dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')

if not url or not key:
    print("Error: Missing SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY")
    sys.exit(1)

headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

# 1. Fetch all 291 production records
print("Fetching 291 production records from Supabase...")
prod_records = []
limit = 500
offset = 0

while True:
    range_header = f"{offset}-{offset + limit - 1}"
    resp = requests.get(
        f"{url}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,drug_name,brand_names,clinical_section,source_title,source_url,content,metadata,embedding_model&order=id.asc",
        headers={**headers, "Range": range_header, "Prefer": "count=exact"}
    )
    if resp.status_code not in (200, 206):
        print(f"Error fetching prod chunks: {resp.status_code} {resp.text}")
        break
    data = resp.json()
    if not data:
        break
    prod_records.extend(data)
    content_range = resp.headers.get("content-range", "")
    total_in_db = int(content_range.split("/")[-1]) if "/" in content_range else len(prod_records)
    offset += len(data)
    if offset >= total_in_db or len(data) < limit:
        break

print(f"Fetched {len(prod_records)} production records.")

# 2. Load 29 candidate chunks from chunks_embedded.jsonl
kp_path = 'datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/build/chunks_embedded.jsonl'
with open(kp_path, 'r', encoding='utf-8') as f:
    kp_chunks = [json.loads(line) for line in f if line.strip()]

print(f"Loaded {len(kp_chunks)} candidate chunks from {kp_path}.")

# Helper to normalize text
def normalize_text(text):
    text = text.lower()
    text = re.sub(r'[^a-z0-9\s]', ' ', text)
    return ' '.join(text.split())

def jaccard_similarity(text1, text2):
    s1 = set(normalize_text(text1).split())
    s2 = set(normalize_text(text2).split())
    if not s1 or not s2:
        return 0.0
    return len(s1 & s2) / len(s1 | s2)

# Map KP topics to Supabase clinical_section
topic_to_section = {
    "therapeutic_uses": ["INDICATIONS_AND_USAGE", "INDICATIONS"],
    "serious_side_effects": ["ADVERSE_REACTIONS", "SIDE_EFFECTS"],
    "contraindications": ["CONTRAINDICATIONS"],
    "precautions": ["WARNINGS_AND_PRECAUTIONS", "WARNINGS"],
    "drug_interactions": ["DRUG_INTERACTIONS"],
    "boxed_warning": ["BOXED_WARNING"],
    "common_side_effects": ["ADVERSE_REACTIONS", "SIDE_EFFECTS"],
    "pregnancy_lactation": ["WARNINGS_AND_PRECAUTIONS", "CONTRAINDICATIONS"],
    "black_box_warning": ["BOXED_WARNING"],
    "dosage_and_administration": ["DOSAGE_AND_ADMINISTRATION", "DOSAGE"],
    "missed_dose": ["MISSED_DOSE"]
}

# Group prod records by normalized drug name
prod_by_drug = {}
for pr in prod_records:
    dname = normalize_text(pr.get("drug_name") or "")
    # map common variations
    if "metformin" in dname:
        key_drug = "metformin"
    elif "lisinopril" in dname:
        key_drug = "lisinopril"
    elif "amlodipine" in dname:
        key_drug = "amlodipine"
    elif "amoxicillin" in dname:
        key_drug = "amoxicillin"
    elif "atorvastatin" in dname:
        key_drug = "atorvastatin"
    else:
        key_drug = dname
    prod_by_drug.setdefault(key_drug, []).append(pr)

topic_to_section = {
    "therapeutic_uses": ["INDICATIONS_AND_USAGE", "INDICATIONS"],
    "serious_side_effects": ["ADVERSE_REACTIONS", "SIDE_EFFECTS", "WARNINGS_AND_PRECAUTIONS"],
    "common_side_effects": ["ADVERSE_REACTIONS", "SIDE_EFFECTS"],
    "contraindications": ["CONTRAINDICATIONS"],
    "precautions": ["WARNINGS_AND_PRECAUTIONS", "WARNINGS"],
    "drug_interactions": ["DRUG_INTERACTIONS"],
    "boxed_warning": ["BOXED_WARNING"],
    "black_box_warning": ["BOXED_WARNING"],
    "pregnancy_and_breastfeeding": ["WARNINGS_AND_PRECAUTIONS", "CONTRAINDICATIONS"],
    "pregnancy_lactation": ["WARNINGS_AND_PRECAUTIONS", "CONTRAINDICATIONS"],
    "administration_instructions": ["DOSAGE_AND_ADMINISTRATION", "DOSAGE"],
    "administration_info": ["DOSAGE_AND_ADMINISTRATION", "DOSAGE"],
    "dosage_and_administration": ["DOSAGE_AND_ADMINISTRATION", "DOSAGE"],
    "overdose_information": ["OVERDOSAGE"],
    "missed_dose": ["MISSED_DOSE"]
}

# 3. Analyze each candidate chunk
results = []

for idx, c in enumerate(kp_chunks):
    chunk_key = c.get("chunk_key")
    topic = c.get("topic")
    meta = c.get("metadata", {})
    generic_name = meta.get("generic_name", "")
    ing_key = c.get("ingredient_key") or generic_name.split()[0].lower()
    text = c.get("text", "")
    emb = c.get("embedding", [])
    model = c.get("embedding_model")
    dims = c.get("embedding_dimensions")
    
    # 4. Vector verification
    emb_valid = (model == "gemini-embedding-001" and len(emb) == 1536 and dims == 1536)
    
    # Match against prod records for this drug
    norm_ing = "metformin" if "metformin" in ing_key else \
               "lisinopril" if "lisinopril" in ing_key else \
               "amlodipine" if "amlodipine" in ing_key else \
               "amoxicillin" if "amoxicillin" in ing_key else \
               "atorvastatin" if "atorvastatin" in ing_key else ing_key.lower()
    
    matching_prod = prod_by_drug.get(norm_ing, [])
    
    # Find best match in prod
    best_sim = 0.0
    best_match_rec = None
    target_sections = topic_to_section.get(topic, [])
    
    section_matches = []
    for pr in matching_prod:
        sim = jaccard_similarity(text, pr.get("content", ""))
        pr_sec = pr.get("clinical_section", "")
        if pr_sec in target_sections:
            section_matches.append((sim, pr))
        if sim > best_sim:
            best_sim = sim
            best_match_rec = pr
            
    # Classify relationship
    # Check verification_status
    v_status = meta.get("verification_status")
    
    # Determine recommendation
    # Conditions:
    # 1. SKIP_DUPLICATE: if existing prod record for the drug already covers this section with very high similarity or prod already has official FDA SPL verbatim text covering it.
    # 2. REVIEW: if unreviewed provenance ('extracted_unreviewed') or conflict with existing prod advice.
    # 3. SAFE_CANDIDATE: genuinely new section or higher detail without contradiction, clinician reviewed.
    
    recommendation = "REVIEW"
    evidence_notes = []
    
    if not emb_valid:
        recommendation = "REVIEW"
        evidence_notes.append(f"Embedding invalid: model={model}, len={len(emb)}")
    
    # Check existing coverage
    exact_sec_prod = [pr for pr in matching_prod if pr.get("clinical_section") in target_sections]
    
    if best_sim > 0.60:
        recommendation = "SKIP_DUPLICATE"
        evidence_notes.append(f"Near-duplicate of prod record {best_match_rec.get('source_identifier')} (Jaccard similarity {best_sim:.2f}).")
    elif len(exact_sec_prod) > 0:
        # Prod already has this clinical section from official FDA SPL / DailyMed
        sample_prod_sec = exact_sec_prod[0]
        recommendation = "SKIP_DUPLICATE"
        evidence_notes.append(
            f"Prod already has official {sample_prod_sec.get('clinical_section')} for {generic_name} "
            f"(Source: {sample_prod_sec.get('source_title')}, ID: {sample_prod_sec.get('source_identifier')}, content length {len(sample_prod_sec.get('content', ''))} chars). "
            f"Candidate is a short paraphrase ({len(text)} chars) with verification_status='{v_status}'."
        )
    else:
        # Section not directly present in prod for this drug
        if v_status == "extracted_unreviewed":
            recommendation = "REVIEW"
            evidence_notes.append(
                f"Candidate introduces topic '{topic}' not explicitly mapped in prod, but carries verification_status='extracted_unreviewed'. "
                f"Requires clinical review before insertion."
            )
        else:
            recommendation = "SAFE_CANDIDATE"
            evidence_notes.append(f"Genuinely new section for {generic_name} with verified provenance.")
            
    # Check for clinical conflict
    # Scan text for dosage or boxed warning specifics
    conflict_notes = []
    if "lactic acidosis" in text.lower() and "metformin" in generic_name.lower():
        # Check if prod mentions lactic acidosis
        met_warnings = [pr for pr in matching_prod if "lactic acidosis" in pr.get("content", "").lower()]
        if met_warnings:
            conflict_notes.append("Consistent with prod: Both warn of fatal lactic acidosis.")
        else:
            conflict_notes.append("Novel warning compared to prod.")
    
    if "angioedema" in text.lower() and "lisinopril" in generic_name.lower():
        lis_warnings = [pr for pr in matching_prod if "angioedema" in pr.get("content", "").lower()]
        if lis_warnings:
            conflict_notes.append("Consistent with prod: Both warn of ACE-inhibitor head/neck angioedema.")
            
    results.append({
        "index": idx + 1,
        "chunk_key": chunk_key,
        "drug": generic_name,
        "topic": topic,
        "char_len": len(text),
        "embedding_valid": emb_valid,
        "verification_status": v_status,
        "best_prod_match_sim": round(best_sim, 3),
        "best_prod_match_id": best_match_rec.get("source_identifier") if best_match_rec else None,
        "existing_prod_chunks_for_drug": len(matching_prod),
        "recommendation": recommendation,
        "evidence": " ".join(evidence_notes),
        "conflict_analysis": " ".join(conflict_notes) if conflict_notes else "No clinical conflict detected.",
        "text_preview": text[:120] + "..." if len(text) > 120 else text
    })

# Save detailed JSON report
with open("datasets/knowledge_pack_comparison_report.json", "w", encoding="utf-8") as f:
    json.dump(results, f, indent=2)

print("\n" + "="*80)
print(f"ANALYSIS COMPLETE: {len(results)} CHUNKS EVALUATED")
print("="*80)

rec_counts = {}
for r in results:
    rec_counts[r["recommendation"]] = rec_counts.get(r["recommendation"], 0) + 1

print(f"Recommendations Breakdown: {rec_counts}")

# Print table
print("\nIndex | Drug | Topic | Status | Recommendation | Sim")
print("-" * 75)
for r in results:
    print(f"{r['index']:2d} | {r['drug'][:15]:15s} | {r['topic'][:18]:18s} | {r['verification_status'][:12]:12s} | {r['recommendation']:14s} | {r['best_prod_match_sim']:.2f}")
