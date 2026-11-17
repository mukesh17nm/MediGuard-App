import json

with open('datasets/dataset_manifest.json', 'r', encoding='utf-8') as f:
    d = json.load(f)

print(f"Total datasets in dataset_manifest.json: {len(d.get('datasets', []))}")
for ds in d.get('datasets', []):
    print(f"ID: {ds.get('id')}")
    print(f"  Name: {ds.get('name')}")
    print(f"  Archive: {ds.get('archive_path')}")
    print(f"  Local: {ds.get('local_path')}")
    print(f"  Format: {ds.get('format')}")
    print(f"  Status: {ds.get('status')}")
