import os
import sys
import json
from collections import Counter
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}', 'Content-Type': 'application/json'}

ALLOWED_SECTIONS = {
    "INDICATIONS_AND_USAGE",
    "DOSAGE_AND_ADMINISTRATION",
    "MISSED_DOSE",
    "WARNINGS_AND_PRECAUTIONS",
    "CONTRAINDICATIONS",
    "DRUG_INTERACTIONS",
    "ADVERSE_REACTIONS",
    "OVERDOSAGE",
    "CLINICAL_PHARMACOLOGY",
}

print("="*80)
print("FINAL SYSTEM INTEGRITY VERIFICATION (POST-SYNC)")
print("="*80)

# 1. Total records and fetch
resp = requests.get(f"{url}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,drug_name,clinical_section,source_title,source_url,embedding,embedding_model", headers={**headers, "Range": "0-999", "Prefer": "count=exact"})
total_chunks = int(resp.headers.get("content-range", "").split("/")[-1])
chunks = resp.json()

print(f"\n[1] MEDICAL KNOWLEDGE INTEGRITY")
print(f"Total rows in medical_knowledge_chunks: {total_chunks}")

# Deduplication
sids = [c.get('source_identifier') for c in chunks]
sid_counts = Counter(sids)
dups = {k: v for k, v in sid_counts.items() if v > 1}
print(f"Unique source_identifiers: {len(sid_counts)} (Duplicates: {len(dups)})")

# Embeddings, content, urls
missing_emb = sum(1 for c in chunks if not c.get('embedding'))
missing_url = sum(1 for c in chunks if not c.get('source_url'))
missing_content = sum(1 for c in chunks if not c.get('clinical_section'))
invalid_sections = [c.get('clinical_section') for c in chunks if c.get('clinical_section') not in ALLOWED_SECTIONS]

print(f"Missing embeddings: {missing_emb}")
print(f"Missing source URLs: {missing_url}")
print(f"Missing clinical section: {missing_content}")
print(f"Invalid clinical sections: {len(invalid_sections)}")

# Dimension check on sample
sample_emb = eval(chunks[0]['embedding']) if isinstance(chunks[0]['embedding'], str) else chunks[0]['embedding']
print(f"Vector dimensions: {len(sample_emb)} (Model: {chunks[0].get('embedding_model')})")

# 2. Ingestion Jobs History
r_jobs = requests.get(f"{url}/rest/v1/dataset_ingestion_jobs?select=*&order=created_at.desc", headers=headers)
jobs = r_jobs.json()
print(f"\n[2] DATASET INGESTION JOBS ({len(jobs)} jobs logged)")
for j in jobs:
    print(f"  Job {j['id'][:8]}... | {j['dataset_name']:<30} | {j['status']:<10} | Examined: {j['records_examined']} | Imported: {j['records_imported']} | Skipped: {j['records_skipped']} | Rejected: {j['records_rejected']}")

# 3. Dataset Audit Records
r_audit = requests.get(f"{url}/rest/v1/dataset_audit_records?select=validation_status", headers={**headers, "Range": "0-999", "Prefer": "count=exact"})
audit_total = int(r_audit.headers.get("content-range", "").split("/")[-1])
statuses = Counter(r['validation_status'] for r in r_audit.json())
print(f"\n[3] DATASET AUDIT RECORDS ({audit_total} records logged)")
print(f"  Distribution: {dict(statuses)}")

# 4. Storage Objects
def list_folder(prefix=""):
    r = requests.post(f"{url}/storage/v1/object/list/mediaguard-datasets", headers=headers, json={"prefix": prefix, "limit": 100})
    objs = []
    for it in r.json():
        p = f"{prefix}/{it['name']}".lstrip('/') if prefix else it['name']
        if it.get('id') is None:
            objs.extend(list_folder(p))
        else:
            objs.append((p, it.get('metadata', {}).get('size', 0)))
    return objs

all_storage = list_folder("")
print(f"\n[4] SUPABASE STORAGE OBJECTS ({len(all_storage)} live objects)")
for p, s in sorted(all_storage):
    print(f"  {p:<60} | {s:>10,} bytes")
