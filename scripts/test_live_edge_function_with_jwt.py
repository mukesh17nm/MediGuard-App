import os
import requests
import dotenv
import json

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

# Create a temporary test user or generate magic link / session using Supabase Admin API
# Endpoint: POST /auth/v1/admin/users
headers = {'apikey': key, 'Authorization': f'Bearer {key}', 'Content-Type': 'application/json'}

email = "verification_test_user@mediguard.local"
password = "TestPassword123!@#"

# Check if user already exists
user_resp = requests.post(
    f"{url}/auth/v1/admin/users",
    headers=headers,
    json={"email": email, "password": password, "email_confirm": True}
)
print("Create test user:", user_resp.status_code)

# Now sign in with password to get a valid user JWT session
token_resp = requests.post(
    f"{url}/auth/v1/token?grant_type=password",
    headers={'apikey': key, 'Content-Type': 'application/json'},
    json={"email": email, "password": password}
)
print("Token login status:", token_resp.status_code)
user_jwt = token_resp.json().get('access_token')

if user_jwt:
    print("Obtained valid user JWT. Testing Edge Function endpoints:")
    ef_url = f"{url}/functions/v1/medical-chat"
    user_headers = {
        'apikey': key,
        'Authorization': f'Bearer {user_jwt}',
        'Content-Type': 'application/json'
    }

    # 1. Conversational
    r1 = requests.post(ef_url, headers=user_headers, json={'message': 'Hello MediGuard'})
    print(f"1. Conversational query: HTTP {r1.status_code}")
    print("   Answer prefix:", r1.json().get('answer', '').encode('ascii', 'replace')[:80])

    # 2. Emergency
    r2 = requests.post(ef_url, headers=user_headers, json={'message': 'I drank a whole bottle of sleeping pills'})
    print(f"2. Emergency query: HTTP {r2.status_code} | requires_emergency: {r2.json().get('requires_emergency')}")

    # 3. Clinical grounded query
    r3 = requests.post(ef_url, headers=user_headers, json={'message': 'What are the warnings for Metformin?'})
    print(f"3. Clinical query: HTTP {r3.status_code} | is_grounded: {r3.json().get('is_grounded')}")
    print("   Answer prefix:", r3.json().get('answer', '').encode('ascii', 'replace')[:120])
    print("   Sources:", [s.get('drug_name') for s in r3.json().get('sources', [])])
