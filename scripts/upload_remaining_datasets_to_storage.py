import os
import sys
import json
import hashlib
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')

SUPABASE_URL = os.environ.get('SUPABASE_URL', '').rstrip('/')
SERVICE_ROLE_KEY = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
STORAGE_BUCKET = 'mediaguard-datasets'

headers = {
    'apikey': SERVICE_ROLE_KEY,
    'Authorization': f"Bearer {SERVICE_ROLE_KEY}"
}

files_to_upload = [
    ("datasets/RxHandBD.zip", "raw/prescription-ocr/RxHandBD.zip", "application/zip"),
    ("datasets/EmpatheticDialogues/valid.csv", "raw/empathetic-dialogues/valid.csv", "text/csv"),
    ("manifests/dataset_manifest_v3.json", "manifests/dataset_manifest_v3.json", "application/json")
]

print("="*80)
print(f"UPLOADING REMAINING DATASETS WITH STRICT MIME MAPPING")
print("="*80)

for local_path, remote_path, mime in files_to_upload:
    if not os.path.exists(local_path):
        print(f"[-] Not found: {local_path}")
        continue

    size = os.path.getsize(local_path)
    print(f"Uploading {local_path} ({size:,} bytes) as '{mime}' -> {remote_path}...")
    upload_url = f"{SUPABASE_URL}/storage/v1/object/{STORAGE_BUCKET}/{remote_path}"

    upload_headers = {
        **headers,
        "Content-Type": mime,
        "x-upsert": "true"
    }

    with open(local_path, 'rb') as f:
        data = f.read()

    r = requests.post(upload_url, headers=upload_headers, data=data)
    success = r.status_code in (200, 201)
    status_str = "SUCCESS" if success else f"FAILED (HTTP {r.status_code} {r.text})"
    print(f"  Result: {status_str}")
