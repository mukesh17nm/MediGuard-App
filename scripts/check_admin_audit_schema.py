import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

resp = requests.get(f"{url}/rest/v1/", headers=headers)
defs = resp.json().get('definitions', {})
print("admin_audit_logs columns:")
for col, m in defs.get('admin_audit_logs', {}).get('properties', {}).items():
    print(f"  {col}: {m.get('type')}")
