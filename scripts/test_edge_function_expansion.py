import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
service_key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

# Create or sign in a test user to get a real access token
test_email = "pipeline_test_user@mediguard.app"
test_password = "TemporaryPassword123!@#"

auth_admin_url = f"{url}/auth/v1/admin/users"
admin_headers = {'apikey': service_key, 'Authorization': f'Bearer {service_key}', 'Content-Type': 'application/json'}

# Ensure user exists
user_resp = requests.post(auth_admin_url, headers=admin_headers, json={
    "email": test_email,
    "password": test_password,
    "email_confirm": True
})

# Sign in as the user
sign_in_url = f"{url}/auth/v1/token?grant_type=password"
anon_headers = {'apikey': os.environ.get('SUPABASE_ANON_KEY', service_key), 'Content-Type': 'application/json'}
sign_in_resp = requests.post(sign_in_url, headers=anon_headers, json={
    "email": test_email,
    "password": test_password
})

if sign_in_resp.status_code != 200:
    print(f"Failed to sign in test user: {sign_in_resp.status_code} {sign_in_resp.text}")
    exit(1)

access_token = sign_in_resp.json().get('access_token')
print("[+] Authenticated JWT session acquired.")

# Test Live Edge Function on newly ingested knowledge: Pantoprazole
ef_url = f"{url}/functions/v1/medical-chat"
ef_headers = {
    'apikey': os.environ.get('SUPABASE_ANON_KEY', service_key),
    'Authorization': f'Bearer {access_token}',
    'Content-Type': 'application/json'
}

test_payload = {
    "query": "I forgot to take my Pantoprazole this morning, what should I do?"
}

print(f"[*] Calling Edge Function: {test_payload['query']}")
ef_resp = requests.post(ef_url, headers=ef_headers, json=test_payload, timeout=45)
print(f"Edge Function Status: HTTP {ef_resp.status_code}")
if ef_resp.status_code == 200:
    res = ef_resp.json()
    print(f"is_grounded: {res.get('is_grounded')}")
    print(f"sources: {res.get('sources')}")
    print(f"reply: {res.get('reply')[:300]}...")
else:
    print(f"Error: {ef_resp.text}")
