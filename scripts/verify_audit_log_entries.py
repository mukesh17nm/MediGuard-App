import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

resp = requests.get(f"{url}/rest/v1/dataset_audit_records?job_id=eq.cfcd447e-7826-4431-873e-7f561df60534", headers=headers)
rows = resp.json()
print(f"Total audit records logged for test job: {len(rows)}")
for r in rows:
    print(f"  {r.get('record_identifier'):<28} | {r.get('validation_status'):<16} | {r.get('rejection_reason')}")
