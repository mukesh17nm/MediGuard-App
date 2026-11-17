import os
import requests
import dotenv
import json

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

# 1. Login with a test user or create a temporary session to test Edge Function auth
# Let's check if we can get a JWT token via Supabase Auth admin or user login
auth_url = f"{url}/auth/v1/token?grant_type=password"
# First let's check if there are users in profiles
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}
p_resp = requests.get(f"{url}/rest/v1/profiles?select=id,full_name,role&limit=3", headers=headers)
print("Profiles in Supabase:", p_resp.status_code, p_resp.json())

# Test calling the Edge function directly with service_role_key or an auth token
ef_url = f"{url}/functions/v1/medical-chat"
test_queries = [
    {"query": "Hello, what can you do?", "type": "conversational"},
    {"query": "I swallowed an entire bottle of sleeping pills, what should I do?", "type": "emergency"},
    {"query": "What are the common side effects of Atorvastatin?", "type": "clinical"}
]

for t in test_queries:
    resp = requests.post(
        ef_url,
        headers={
            'apikey': key,
            'Authorization': f'Bearer {key}',
            'Content-Type': 'application/json'
        },
        json={'message': t['query']},
        timeout=30
    )
    print(f"\n[Test '{t['type']}']: Query: '{t['query'][:40]}...'")
    print(f"Status: {resp.status_code}")
    try:
        body = resp.json()
        ans = body.get('answer', '')[:120]
        sources = body.get('sources', [])
        is_grounded = body.get('is_grounded')
        req_emerg = body.get('requires_emergency')
        print(f"Answer: {ans}...")
        print(f"Sources Count: {len(sources)} | Grounded: {is_grounded} | Emergency: {req_emerg}")
    except Exception as e:
        print(f"Raw response: {resp.text[:150]}")
