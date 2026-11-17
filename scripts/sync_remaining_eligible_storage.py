import os
import requests
import dotenv
import mimetypes

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

headers = {
    'apikey': key,
    'Authorization': f"Bearer {key}"
}

files_to_sync = [
    ("datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl", "raw/medical-knowledge/records.jsonl", "application/json"),
    ("datasets/openfda_sample.jsonl", "processed/openfda_sample.jsonl", "application/json"),
    ("datasets/openfda_targeted_eval_sample.jsonl", "processed/openfda_targeted_eval_sample.jsonl", "application/json"),
    ("datasets/openfda_ingestion_ready.json", "processed/openfda_ingestion_ready.json", "application/json"),
    ("datasets/medical_rag_eval_dataset.jsonl", "reports/medical_rag_eval_dataset.jsonl", "application/json"),
    ("datasets/medical_rag_eval_results.json", "reports/medical_rag_eval_results.json", "application/json")
]

print("Syncing remaining eligible datasets (<50MB) to Supabase Storage:")
for local_p, remote_p, mime in files_to_sync:
    if not os.path.exists(local_p):
        print(f"[-] Not found: {local_p}")
        continue
    size = os.path.getsize(local_p)
    up_url = f"{url}/storage/v1/object/mediaguard-datasets/{remote_p}"
    h = {**headers, "Content-Type": mime, "x-upsert": "true"}
    with open(local_p, 'rb') as f:
        r = requests.post(up_url, headers=h, data=f.read())
    status = "SUCCESS" if r.status_code in (200, 201) else f"FAILED (HTTP {r.status_code} {r.text})"
    print(f"  {remote_p:<45} | {size:>10,} bytes | {status}")
