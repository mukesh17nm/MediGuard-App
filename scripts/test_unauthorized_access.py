import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
anon_key = os.environ.get('SUPABASE_ANON_KEY', '')

# We also test without any key or with anon key
print("Testing unauthorized write protection:")

test_record = {
    "drug_name": "UnauthorizedDrug",
    "clinical_section": "DOSAGE_AND_ADMINISTRATION",
    "content": "Malicious unauthorized injection test",
    "source_title": "Fake Source",
    "source_url": "https://fake.com",
    "source_identifier": "unauthorized-test-sid-999",
    "embedding": f"[{','.join(['0.0']*1536)}]"
}

# 1. Anonymous insert to medical_knowledge_chunks
headers_anon = {'apikey': anon_key, 'Authorization': f'Bearer {anon_key}', 'Content-Type': 'application/json'}
r1 = requests.post(f"{url}/rest/v1/medical_knowledge_chunks", headers=headers_anon, json=test_record)
print(f"1. Anon insert into medical_knowledge_chunks: HTTP {r1.status_code} ({'DENIED (PASSED)' if r1.status_code in (401, 403, 400) or 'violates row-level security' in r1.text else 'FAILED'})")

# 2. Anonymous insert to dataset_ingestion_jobs
job_payload = {
    "dataset_name": "unauthorized_job",
    "source_checksum": "fakechecksum",
    "status": "IN_PROGRESS"
}
r2 = requests.post(f"{url}/rest/v1/dataset_ingestion_jobs", headers=headers_anon, json=job_payload)
print(f"2. Anon insert into dataset_ingestion_jobs: HTTP {r2.status_code} ({'DENIED (PASSED)' if r2.status_code in (401, 403, 400) or 'violates row-level security' in r2.text else 'FAILED'})")

# 3. Anonymous insert to dataset_audit_records
audit_payload = {
    "dataset_name": "unauthorized_audit",
    "record_identifier": "fake_rec",
    "validation_status": "VALID"
}
r3 = requests.post(f"{url}/rest/v1/dataset_audit_records", headers=headers_anon, json=audit_payload)
print(f"3. Anon insert into dataset_audit_records: HTTP {r3.status_code} ({'DENIED (PASSED)' if r3.status_code in (401, 403, 400) or 'violates row-level security' in r3.text else 'FAILED'})")

# 4. Anonymous read of private storage bucket
r4 = requests.get(f"{url}/storage/v1/object/authenticated/mediaguard-datasets/manifests/dataset_manifest_v2.json")
print(f"4. Anon read of storage object without token: HTTP {r4.status_code} ({'DENIED (PASSED)' if r4.status_code in (400, 401, 403, 404) else 'FAILED'})")
