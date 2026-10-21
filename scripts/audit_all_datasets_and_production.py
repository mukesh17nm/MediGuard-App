import os
import sys
import json
import zipfile
import hashlib
import requests
import dotenv

# Load environment
dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')

if not url or not key:
    print("Error: SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY is not set.")
    sys.exit(1)

headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

print("="*80)
print("MEDIGUARD READ-ONLY PRODUCTION DATABASE & DATASET AUDIT")
print(f"Supabase Project URL: {url}")
print("="*80)

# 1. READ ALL PRODUCTION CHUNKS FROM SUPABASE
# Using pagination to ensure all records are fetched
all_prod_chunks = []
limit = 500
offset = 0

while True:
    range_header = f"{offset}-{offset + limit - 1}"
    resp = requests.get(
        f"{url}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,drug_name,brand_names,clinical_section,source_title,source_url,embedding_model,metadata,ingested_at,content&order=id.asc",
        headers={**headers, "Range": range_header, "Prefer": "count=exact"}
    )
    if resp.status_code not in (200, 206):
        print(f"Failed to fetch production chunks: HTTP {resp.status_code} {resp.text}")
        break
    data = resp.json()
    if not data:
        break
    all_prod_chunks.extend(data)
    content_range = resp.headers.get("content-range", "")
    total_in_db = int(content_range.split("/")[-1]) if "/" in content_range else len(all_prod_chunks)
    offset += len(data)
    if offset >= total_in_db or len(data) < limit:
        break

print(f"\n[PRODUCTION DATABASE SUMMARY]")
print(f"Total Rows in public.medical_knowledge_chunks: {len(all_prod_chunks)}")

# Inspect vector dimensions on one record
vec_resp = requests.get(
    f"{url}/rest/v1/medical_knowledge_chunks?select=id,embedding&limit=1",
    headers=headers
)
sample_dim = "unknown"
if vec_resp.status_code == 200 and vec_resp.json():
    raw_emb = vec_resp.json()[0].get("embedding")
    if isinstance(raw_emb, list):
        sample_dim = len(raw_emb)
    elif isinstance(raw_emb, str):
        # formatted as string "[0.1, 0.2, ...]"
        try:
            parsed = json.loads(raw_emb)
            sample_dim = len(parsed)
        except Exception:
            sample_dim = len(raw_emb.strip("[]").split(","))

print(f"Sample Embedding Vector Dimension: {sample_dim}")

# Analyze production chunks
prod_source_ids = set()
prod_source_titles = set()
prod_embedding_models = set()
prod_drugs = set()
prod_sections = set()
prod_urls = set()
prod_id_duplicates = {}

for r in all_prod_chunks:
    sid = r.get("source_identifier") or ""
    if sid in prod_source_ids:
        prod_id_duplicates[sid] = prod_id_duplicates.get(sid, 1) + 1
    prod_source_ids.add(sid)
    
    prod_source_titles.add(r.get("source_title") or "")
    prod_embedding_models.add(r.get("embedding_model") or "")
    prod_drugs.add((r.get("drug_name") or "").strip().lower())
    prod_sections.add(r.get("clinical_section") or "")
    prod_urls.add(r.get("source_url") or "")

print(f"Distinct Source Identifiers: {len(prod_source_ids)}")
print(f"Duplicate Source Identifiers: {len(prod_id_duplicates)}")
print(f"Distinct Embedding Models: {prod_embedding_models}")
print(f"Distinct Source Titles: {prod_source_titles}")
print(f"Distinct Drugs Count: {len(prod_drugs)}")
print(f"Distinct Drugs Sample: {sorted(list(prod_drugs))[:25]}")
print(f"Distinct Clinical Sections: {sorted(list(prod_sections))}")
print(f"Distinct Source URLs Count: {len(prod_urls)}")

# Check views or other medical knowledge tables in schema
meta_resp = requests.get(f"{url}/rest/v1/", headers={**headers, "Accept": "application/openapi+json"})
if meta_resp.status_code == 200:
    defs = meta_resp.json().get("definitions", {})
    med_tables = [k for k in defs.keys() if "medic" in k.lower() or "drug" in k.lower() or "knowledge" in k.lower()]
    print(f"Medical-related tables/views in OpenAPI schema: {med_tables}")

# Check content hashes if available or retrieve full text sample to match
print("\n" + "="*80)
print("LOCAL DATASET INSPECTION & COMPARISON")
print("="*80)

# Datasets to inspect:
datasets = [
    {
        "name": "openFDA SPL Partition 1 (ZIP)",
        "path": "datasets/drug-label-0001-of-0014.json.zip",
        "type": "Raw Source Archive",
        "format": "ZIP"
    },
    {
        "name": "openFDA SPL Partition 2 (ZIP)",
        "path": "datasets/drug-label-0002-of-0014.json.zip",
        "type": "Raw Source Archive",
        "format": "ZIP"
    },
    {
        "name": "openfda_sample.jsonl",
        "path": "datasets/openfda_sample.jsonl",
        "type": "Extracted Sample Data",
        "format": "JSONL"
    },
    {
        "name": "openfda_targeted_eval_sample.jsonl",
        "path": "datasets/openfda_targeted_eval_sample.jsonl",
        "type": "Evaluation Sample",
        "format": "JSONL"
    },
    {
        "name": "openfda_ingestion_ready.json",
        "path": "datasets/openfda_ingestion_ready.json",
        "type": "Processed Knowledge Chunks",
        "format": "JSON"
    },
    {
        "name": "openfda_curated_ingestion_ready.json",
        "path": "datasets/openfda_curated_ingestion_ready.json",
        "type": "Curated Knowledge Chunks",
        "format": "JSON"
    },
    {
        "name": "openfda_targeted_ingestion_ready.json",
        "path": "datasets/openfda_targeted_ingestion_ready.json",
        "type": "Targeted Knowledge Chunks",
        "format": "JSON"
    },
    {
        "name": "openfda_deduplicated_combined.json",
        "path": "datasets/openfda_deduplicated_combined.json",
        "type": "Deduplicated Combined Chunks",
        "format": "JSON"
    },
    {
        "name": "Claude AI: authoritative_drug_reference.json",
        "path": "data/medical_knowledge/authoritative_drug_reference.json",
        "type": "Processed Clinical Knowledge",
        "format": "JSON"
    },
    {
        "name": "MediGuard Structured Medicine Knowledge",
        "path": "data/medical_knowledge/structured_medicine_knowledge.json",
        "type": "Application Knowledge Catalog",
        "format": "JSON"
    },
    {
        "name": "Claude AI: medical_rag_eval_dataset.jsonl",
        "path": "datasets/medical_rag_eval_dataset.jsonl",
        "type": "RAG Evaluation Dataset",
        "format": "JSONL"
    },
    {
        "name": "RxHandBD Handwritten Prescriptions (ZIP)",
        "path": "datasets/RxHandBD.zip",
        "type": "OCR Benchmark Dataset",
        "format": "ZIP"
    },
    {
        "name": "Knowledge Pack: records.jsonl",
        "path": "datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl",
        "type": "Source Clinical Documents",
        "format": "JSONL"
    },
    {
        "name": "Knowledge Pack: chunks.jsonl",
        "path": "datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/build/chunks.jsonl",
        "type": "Processed Chunks",
        "format": "JSONL"
    },
    {
        "name": "Knowledge Pack: chunks_embedded.jsonl",
        "path": "datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/build/chunks_embedded.jsonl",
        "type": "Pre-computed Gemini Embeddings",
        "format": "JSONL"
    },
    {
        "name": "Knowledge Pack: eval_questions.jsonl",
        "path": "datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/eval/eval_questions.jsonl",
        "type": "RAG Evaluation Suite",
        "format": "JSONL"
    }
]

comparison_results = []

for ds in datasets:
    p = ds["path"]
    name = ds["name"]
    fmt = ds["format"]
    ds_type = ds["type"]
    
    if not os.path.exists(p):
        comparison_results.append({
            "name": name,
            "path": p,
            "type": ds_type,
            "exists": False,
            "expected_count": 0,
            "prod_matches": 0,
            "missing": 0,
            "status": "FILE_NOT_FOUND",
            "evidence": "File does not exist on disk."
        })
        continue

    file_size_bytes = os.path.getsize(p)
    file_size_mb = file_size_bytes / (1024 * 1024)

    # Process format
    if fmt == "ZIP":
        if "drug-label" in p:
            # Count records in openFDA zip
            try:
                with zipfile.ZipFile(p, 'r') as z:
                    nl = z.namelist()
                    # Just peek at inner json
                    inner_json_name = [n for n in nl if n.endswith('.json')][0]
                    # We won't parse 1GB in RAM, just inspect info
                    zinfo = z.getinfo(inner_json_name)
                    expected = "SPL Drug Records (~10,000+ labels)"
            except Exception as e:
                expected = f"Error reading zip: {e}"
            
            # Check how many prod chunks come from openfda
            openfda_matches = [sid for sid in prod_source_ids if sid.startswith("openfda-")]
            status = "PARTIALLY_UPLOADED" if openfda_matches else "ABSENT"
            evidence = f"ZIP contains raw FDA labels ({file_size_mb:.1f} MB). Production contains {len(openfda_matches)} openfda-* chunks."
            comparison_results.append({
                "name": name,
                "path": p,
                "type": ds_type,
                "exists": True,
                "expected_count": expected,
                "prod_matches": len(openfda_matches),
                "missing": "Unknown (Raw dump)",
                "status": status,
                "evidence": evidence
            })
        elif "RxHandBD" in p:
            # OCR image dataset
            comparison_results.append({
                "name": name,
                "path": p,
                "type": ds_type,
                "exists": True,
                "expected_count": "5,580 images + 2 CSVs",
                "prod_matches": 0,
                "missing": 0,
                "status": "NOT_APPLICABLE (OCR image benchmark, not RAG knowledge)",
                "evidence": f"OCR dataset of prescription image crops. Never intended for vector storage in medical_knowledge_chunks."
            })

    elif fmt == "JSON":
        try:
            with open(p, 'r', encoding='utf-8') as f:
                content = json.load(f)
            
            if isinstance(content, list):
                expected_count = len(content)
                # Check for source_identifier
                local_sids = [item.get("source_identifier") or item.get("id") or item.get("chunk_id") for item in content if isinstance(item, dict)]
                local_sids = [s for s in local_sids if s]
                
                matched_sids = set(local_sids) & prod_source_ids
                missing_count = len(local_sids) - len(matched_sids)
                
                if len(matched_sids) == len(local_sids) and len(local_sids) > 0:
                    status = "FULLY_UPLOADED"
                elif len(matched_sids) > 0:
                    status = "PARTIALLY_UPLOADED"
                else:
                    # Check if items are catalog items (not chunks)
                    if "catalog" in name.lower() or "medicine knowledge" in name.lower():
                        status = "NOT_APPLICABLE (App Local Knowledge Catalog, not RAG chunks)"
                    else:
                        status = "ABSENT"
                
                evidence = f"Source has {expected_count} items. {len(matched_sids)} match prod source_identifiers exactly. {missing_count} missing."
                comparison_results.append({
                    "name": name,
                    "path": p,
                    "type": ds_type,
                    "exists": True,
                    "expected_count": expected_count,
                    "prod_matches": len(matched_sids),
                    "missing": missing_count,
                    "status": status,
                    "evidence": evidence
                })
            elif isinstance(content, dict):
                # Could be a catalog or wrapped object
                keys = list(content.keys())
                expected_count = len(content)
                comparison_results.append({
                    "name": name,
                    "path": p,
                    "type": ds_type,
                    "exists": True,
                    "expected_count": f"Dict with {len(keys)} keys",
                    "prod_matches": 0,
                    "missing": 0,
                    "status": "NOT_APPLICABLE (JSON Object/Schema/Config)",
                    "evidence": f"Top-level keys: {keys[:5]}"
                })
        except Exception as e:
            comparison_results.append({
                "name": name,
                "path": p,
                "type": ds_type,
                "exists": True,
                "expected_count": "Error",
                "prod_matches": 0,
                "missing": 0,
                "status": f"ERROR: {e}",
                "evidence": str(e)
            })

    elif fmt == "JSONL":
        try:
            lines = [json.loads(l) for l in open(p, 'r', encoding='utf-8') if l.strip()]
            expected_count = len(lines)
            
            if "eval" in name.lower() or "eval_questions" in p:
                comparison_results.append({
                    "name": name,
                    "path": p,
                    "type": ds_type,
                    "exists": True,
                    "expected_count": expected_count,
                    "prod_matches": 0,
                    "missing": 0,
                    "status": "NOT_APPLICABLE (RAG Evaluation Q&A dataset)",
                    "evidence": f"{expected_count} evaluation test queries/answers. Not intended for storage in medical_knowledge_chunks."
                })
            else:
                # Check IDs
                local_ids = []
                for item in lines:
                    lid = item.get("source_identifier") or item.get("chunk_key") or item.get("id") or item.get("record_id")
                    if lid:
                        local_ids.append(lid)
                
                matched = set(local_ids) & prod_source_ids
                missing = len(local_ids) - len(matched)
                
                if len(matched) == len(local_ids) and len(local_ids) > 0:
                    status = "FULLY_UPLOADED"
                elif len(matched) > 0:
                    status = "PARTIALLY_UPLOADED"
                else:
                    status = "ABSENT"
                
                evidence = f"{expected_count} lines. {len(matched)} exact ID matches in production. {missing} missing."
                comparison_results.append({
                    "name": name,
                    "path": p,
                    "type": ds_type,
                    "exists": True,
                    "expected_count": expected_count,
                    "prod_matches": len(matched),
                    "missing": missing,
                    "status": status,
                    "evidence": evidence
                })
        except Exception as e:
            comparison_results.append({
                "name": name,
                "path": p,
                "type": ds_type,
                "exists": True,
                "expected_count": "Error",
                "prod_matches": 0,
                "missing": 0,
                "status": f"ERROR: {e}",
                "evidence": str(e)
            })

print("\n" + "="*80)
print("AUDIT COMPARISON TABLE")
print("="*80)
for r in comparison_results:
    print(f"\nDataset: {r['name']}")
    print(f"  Path: {r['path']}")
    print(f"  Type: {r['type']}")
    print(f"  Expected: {r['expected_count']} | Prod Matches: {r['prod_matches']} | Missing: {r['missing']}")
    print(f"  Status: {r['status']}")
    print(f"  Evidence: {r['evidence']}")

# Save raw output to json for reference
out_path = "datasets/complete_audit_report.json"
with open(out_path, "w", encoding="utf-8") as f:
    json.dump({
        "prod_summary": {
            "total_rows": len(all_prod_chunks),
            "sample_vector_dimension": sample_dim,
            "distinct_embedding_models": list(prod_embedding_models),
            "distinct_source_titles": list(prod_source_titles),
            "distinct_drugs_count": len(prod_drugs),
            "distinct_source_ids_count": len(prod_source_ids),
            "duplicate_source_ids_count": len(prod_id_duplicates),
            "all_source_ids": sorted(list(prod_source_ids))
        },
        "datasets_comparison": comparison_results
    }, f, indent=2)

print(f"\nFull audit data saved to {out_path}")
