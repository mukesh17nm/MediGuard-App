import os
import requests
import dotenv
from datetime import datetime, timezone

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
gemini_key = os.environ.get('GEMINI_API_KEY', '')

headers = {'apikey': key, 'Authorization': f'Bearer {key}', 'Content-Type': 'application/json'}

def get_query_embedding(query_text):
    endpoint = f"https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent?key={gemini_key}"
    payload = {
        "model": "models/gemini-embedding-001",
        "content": {"parts": [{"text": query_text}]},
        "taskType": "RETRIEVAL_QUERY",
        "outputDimensionality": 1536
    }
    resp = requests.post(endpoint, json=payload, timeout=30)
    if resp.status_code == 200:
        return resp.json().get('embedding', {}).get('values', [])
    raise RuntimeError(f"Embedding error: {resp.text}")

test_queries = [
    ("What should I do if I missed my morning Pantoprazole dose?", "Pantoprazole Sodium", "MISSED_DOSE"),
    ("What are the approved indications and uses for Cefixime?", "Cefixime Trihydrate", "INDICATIONS_AND_USAGE"),
    ("Can I take Telmisartan during pregnancy and what are its warnings?", "Telmisartan", "WARNINGS_AND_PRECAUTIONS"),
    ("What happens if I forget to take my Telmisartan tablet?", "Telmisartan", "MISSED_DOSE"),
    ("What are the drug interactions and side effects of Cetirizine?", "Cetirizine Hydrochloride", "DRUG_INTERACTIONS")
]

print("="*80)
print("TESTING RETRIEVAL ON NEWLY INGESTED MEDICAL KNOWLEDGE (327 CHUNKS)")
print("="*80)

passed = 0
for q, expected_drug, expected_section in test_queries:
    print(f"\nQuery: '{q}'")
    vec = get_query_embedding(q)

    # Call match_medical_knowledge RPC
    rpc_url = f"{url}/rest/v1/rpc/match_medical_knowledge"
    payload = {
        "query_embedding": f"[{','.join(f'{x:.8g}' for x in vec)}]",
        "match_threshold": 0.50,
        "match_count": 3
    }
    r = requests.post(rpc_url, headers=headers, json=payload)
    if r.status_code != 200:
        print(f"  [-] RPC failed: HTTP {r.status_code} {r.text}")
        continue

    matches = r.json()
    print(f"  RPC returned {len(matches)} matches:")
    matched_target = False
    for m in matches:
        dname = m.get('drug_name')
        sec = m.get('clinical_section')
        sim = m.get('similarity', 0.0)
        print(f"    - [{sim:.4f}] {dname} | {sec} | {m.get('source_title')}")
        if expected_drug.lower() in dname.lower() and (expected_section == sec or sim > 0.65):
            matched_target = True

    if matched_target:
        passed += 1
        print("  -> PASSED: Expected clinical drug retrieved with high similarity.")
    else:
        print("  -> FAILED: Expected clinical drug was not matched.")

print(f"\nTotal Retrieval Tests Passed: {passed} / {len(test_queries)}")
