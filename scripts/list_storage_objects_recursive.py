import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

def list_folder(prefix=""):
    resp = requests.post(
        f"{url}/storage/v1/object/list/mediaguard-datasets",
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
            all_objs.extend(list_folder(full_path))
        else:
            meta = item.get('metadata', {})
            all_objs.append((full_path, meta.get('size'), meta.get('mimetype')))
    return all_objs

objs = list_folder("")
print(f"Total objects in mediaguard-datasets: {len(objs)}")
for o in objs:
    print(f"  {o[0]:<50} | {o[1]:>10} bytes | {o[2]}")
