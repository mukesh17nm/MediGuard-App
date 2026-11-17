import os
import requests
import dotenv
import json

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

# 1. Bucket details
b_resp = requests.get(f"{url}/storage/v1/bucket/mediaguard-datasets", headers=headers)
print("Bucket Info:")
print(f"Status: {b_resp.status_code}")
b_info = b_resp.json()
print(f"ID: {b_info.get('id')}")
print(f"Public: {b_info.get('public')} (Must be False)")
print(f"File Size Limit: {b_info.get('file_size_limit')}")
print(f"Allowed MIME Types: {b_info.get('allowed_mime_types')}")

# 2. List objects in folders
def list_folder(prefix=""):
    resp = requests.post(
        f"{url}/storage/v1/object/list/mediaguard-datasets",
        headers={**headers, "Content-Type": "application/json"},
        json={"prefix": prefix, "limit": 100}
    )
    if resp.status_code == 200:
        return resp.json()
    return []

folders = [
    "manifests",
    "reports",
    "processed",
    "raw/prescription-ocr",
    "raw/medical-knowledge",
    "raw/empathetic-dialogues"
]

all_live_objects = {}
print("\nLive Objects in 'mediaguard-datasets':")
for folder in folders:
    items = list_folder(folder)
    print(f"\nFolder: '{folder}/' ({len(items)} items)")
    for it in items:
        name = it.get('name')
        if name:
            full_path = f"{folder}/{name}"
            metadata = it.get('metadata', {})
            size = metadata.get('size', 0)
            mimetype = metadata.get('mimetype', '')
            all_live_objects[full_path] = size
            print(f" - {name} ({size:,} bytes, {mimetype})")

# 3. Compare with manifest
with open('datasets/storage_upload_summary.json', 'r') as f:
    upload_summary = json.load(f)

print("\n--- Manifest Comparison ---")
matched = 0
for u in upload_summary:
    rem = u['remote_path']
    loc_size = u['size_bytes']
    if rem in all_live_objects:
        live_size = all_live_objects[rem]
        print(f"[MATCH] {rem}: Local {loc_size:,} bytes == Remote {live_size:,} bytes")
        matched += 1
    else:
        print(f"[MISSING] {rem}")

print(f"\nTotal Matched Objects: {matched}/{len(upload_summary)}")
