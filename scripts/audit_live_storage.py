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
    'Authorization': f"Bearer {SERVICE_ROLE_KEY}",
    'Content-Type': 'application/json'
}

def list_folder_recursive(prefix=""):
    resp = requests.post(
        f"{SUPABASE_URL}/storage/v1/object/list/{STORAGE_BUCKET}",
        headers=headers,
        json={"prefix": prefix, "limit": 100}
    )
    if resp.status_code != 200:
        print(f"Error listing {prefix}: {resp.status_code} {resp.text}")
        return []
    items = resp.json()
    all_objs = []
    for item in items:
        name = item.get('name')
        full_path = f"{prefix}/{name}".lstrip('/') if prefix else name
        if item.get('id') is None: # folder
            all_objs.extend(list_folder_recursive(full_path))
        else:
            meta = item.get('metadata', {})
            all_objs.append({
                "path": full_path,
                "id": item.get('id'),
                "size": meta.get('size'),
                "mimetype": meta.get('mimetype'),
                "created_at": item.get('created_at'),
                "updated_at": item.get('updated_at')
            })
    return all_objs

def compute_sha256(filepath):
    h = hashlib.sha256()
    with open(filepath, 'rb') as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()

print("="*80)
print("LIVE SUPABASE STORAGE ENUMERATION")
print("="*80)

remote_objects = list_folder_recursive("")
print(f"Total remote objects in '{STORAGE_BUCKET}': {len(remote_objects)}")
for ro in sorted(remote_objects, key=lambda x: x['path']):
    print(f"  {ro['path']:<60} | {ro['size']:>12,} bytes | {ro['mimetype']}")

# Save live storage objects to JSON
with open('reports/live_storage_enumeration.json', 'w', encoding='utf-8') as f:
    json.dump(remote_objects, f, indent=2)

print(f"\nSaved remote storage inventory to reports/live_storage_enumeration.json")
