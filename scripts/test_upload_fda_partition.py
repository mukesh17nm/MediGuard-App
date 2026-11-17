import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

local_path = 'datasets/drug-label-0001-of-0014.json.zip'
remote_path = 'raw/fda-labels/drug-label-0001-of-0014.json.zip'

if not os.path.exists(local_path):
    print("File not found")
    exit(1)

file_size = os.path.getsize(local_path)
print(f"Testing upload of {local_path} ({file_size:,} bytes, {round(file_size/(1024*1024), 2)} MB)...")

upload_url = f"{url}/storage/v1/object/mediaguard-datasets/{remote_path}"
headers = {
    'apikey': key,
    'Authorization': f"Bearer {key}",
    'Content-Type': 'application/zip',
    'x-upsert': 'true'
}

with open(local_path, 'rb') as f:
    r = requests.post(upload_url, headers=headers, data=f)

print(f"Response Status: HTTP {r.status_code}")
print(f"Response Body: {r.text[:300]}")
