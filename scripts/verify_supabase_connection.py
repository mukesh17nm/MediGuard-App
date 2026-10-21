import os
import requests
import dotenv
import json

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

print(f"Connecting to: {url}")
# 1. OpenAPI definition (table and RPC inspection)
spec_resp = requests.get(f"{url}/rest/v1/", headers={**headers, "Accept": "application/openapi+json"})
print(f"OpenAPI Schema Response: {spec_resp.status_code}")
spec = spec_resp.json()

# Inspect table
table_def = (spec.get("definitions") or {}).get("medical_knowledge_chunks") or {}
properties = sorted(list(table_def.get("properties", {}).keys()))
print(f"Columns in medical_knowledge_chunks: {properties}")

# Inspect RPC
rpc_path = (spec.get("paths") or {}).get("/rpc/match_medical_knowledge")
rpc_params = []
if rpc_path:
    post_params = rpc_path.get("post", {}).get("parameters", [])
    for p in post_params:
        if p.get("in") == "body":
            rpc_params = sorted(list(p.get("schema", {}).get("properties", {}).keys()))
print(f"Parameters in match_medical_knowledge RPC: {rpc_params}")

# 2. Query row count (read-only count header)
count_resp = requests.get(
    f"{url}/rest/v1/medical_knowledge_chunks?select=id",
    headers={**headers, "Range": "0-0", "Prefer": "count=exact"}
)
content_range = count_resp.headers.get("content-range", "")
total_rows = content_range.split("/")[-1] if "/" in content_range else "unknown"
print(f"Total rows in medical_knowledge_chunks: {total_rows}")

# 3. Embedding model and dimension check on existing rows
rows_resp = requests.get(
    f"{url}/rest/v1/medical_knowledge_chunks?select=embedding_model,source_identifier&limit=300",
    headers=headers
)
rows = rows_resp.json()
models = {}
for r in rows:
    m = r.get("embedding_model")
    models[m] = models.get(m, 0) + 1
print(f"Embedding models distribution: {models}")

# 4. Dimension check via RPC test with dummy/zero vector
test_vec = [0.0] * 1536
rpc_test = requests.post(
    f"{url}/rest/v1/rpc/match_medical_knowledge",
    headers={**headers, "Content-Type": "application/json"},
    json={
        "query_embedding": "[" + ",".join(f"{x:.1f}" for x in test_vec) + "]",
        "match_threshold": 0.99,
        "match_count": 1
    }
)
print(f"RPC 1536-dim execution test status: {rpc_test.status_code}")
