import os
import sys
import json
import glob
import hashlib
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

print("="*80)
print("PHASE 1: SYSTEM & DATABASE INSPECTION")
print("="*80)

if not url or not key:
    print("SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY missing!")
    sys.exit(1)

headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

# 1. Inspect OpenAPI / Table Schemas
print("\n--- 1. REST SCHEMA INSPECTION ---")
openapi_resp = requests.get(f"{url}/rest/v1/", headers=headers)
if openapi_resp.status_code == 200:
    spec = openapi_resp.json()
    definitions = spec.get('definitions', {})
    paths = spec.get('paths', {})
    print(f"Available tables/views in REST schema ({len(definitions)}):")
    for d in sorted(definitions.keys()):
        print(f"  - {d}")

    print("\nExamine public.medical_knowledge_chunks schema:")
    mkc = definitions.get('medical_knowledge_chunks', {})
    props = mkc.get('properties', {})
    req = mkc.get('required', [])
    for col, meta in props.items():
        is_req = "REQUIRED" if col in req else "OPTIONAL"
        print(f"    col: {col:<25} type: {meta.get('type', 'unknown'):<12} format: {meta.get('format', ''):<12} ({is_req})")

    print("\nExamine public.dataset_ingestion_jobs:")
    if 'dataset_ingestion_jobs' in definitions:
        dij = definitions['dataset_ingestion_jobs']
        for col, meta in dij.get('properties', {}).items():
            print(f"    col: {col:<25} type: {meta.get('type', 'unknown'):<12} format: {meta.get('format', '')}")
    else:
        print("    [NOT FOUND in REST definitions]")

    print("\nExamine public.dataset_audit_records:")
    if 'dataset_audit_records' in definitions:
        dar = definitions['dataset_audit_records']
        for col, meta in dar.get('properties', {}).items():
            print(f"    col: {col:<25} type: {meta.get('type', 'unknown'):<12} format: {meta.get('format', '')}")
    else:
        print("    [NOT FOUND in REST definitions]")

    print("\nRPC functions available in paths:")
    rpc_paths = [p for p in paths.keys() if p.startswith('/rpc/')]
    for rp in rpc_paths:
        print(f"  - {rp}")

# 2. Check direct table endpoints
print("\n--- 2. DIRECT TABLE ENDPOINT CHECKS ---")
for tbl in ['medical_knowledge_chunks', 'dataset_ingestion_jobs', 'dataset_audit_records']:
    r = requests.get(f"{url}/rest/v1/{tbl}?select=count", headers={**headers, "Prefer": "count=exact"})
    print(f"Table '{tbl}': HTTP {r.status_code} - Range: {r.headers.get('content-range', 'N/A')}")

# 3. Check Storage Buckets
print("\n--- 3. STORAGE BUCKET INSPECTION ---")
s_resp = requests.get(f"{url}/storage/v1/bucket", headers=headers)
if s_resp.status_code == 200:
    buckets = s_resp.json()
    print(f"Total buckets: {len(buckets)}")
    for b in buckets:
        print(f"  Bucket: {b.get('id')} | Name: {b.get('name')} | Public: {b.get('public')} | SizeLimit: {b.get('file_size_limit')} | AllowedMIME: {b.get('allowed_mime_types')}")

    # List objects in mediaguard-datasets
    lobj_resp = requests.post(f"{url}/storage/v1/object/list/mediaguard-datasets", headers=headers, json={"prefix": "", "limit": 100})
    print(f"Root objects in mediaguard-datasets: HTTP {lobj_resp.status_code}")
    if lobj_resp.status_code == 200:
        for obj in lobj_resp.json():
            print(f"    {obj.get('name')} (id: {obj.get('id')})")
else:
    print(f"Storage buckets query failed: HTTP {s_resp.status_code} {s_resp.text}")

# 4. Check Current 293 Records in medical_knowledge_chunks
print("\n--- 4. MEDICAL_KNOWLEDGE_CHUNKS RECORDS ---")
r_chunks = requests.get(f"{url}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,source_title,drug_name,clinical_section,embedding_model,ingested_at", headers={**headers, "Range": "0-999", "Prefer": "count=exact"})
if r_chunks.status_code in (200, 206):
    chunks = r_chunks.json()
    print(f"Total live chunks: {len(chunks)}")
    sources = set(c.get('source_title') for c in chunks)
    models = set(c.get('embedding_model') for c in chunks)
    sections = set(c.get('clinical_section') for c in chunks)
    drugs = set(c.get('drug_name') for c in chunks)
    print(f"Unique source titles ({len(sources)}): {sources}")
    print(f"Unique drugs count: {len(drugs)}")
    print(f"Embedding models ({len(models)}): {models}")
    print(f"Clinical sections ({len(sections)}): {sections}")
