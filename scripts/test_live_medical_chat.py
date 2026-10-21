import os
import requests
import dotenv
import time
import json

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')

# Get ephemeral token for verified user
u_resp = requests.get(f'{url}/auth/v1/admin/users/005b5448-a280-49f9-8458-d2ca530b5b8f', headers={'apikey': key, 'Authorization': f'Bearer {key}'})
email = u_resp.json().get('email')
link_resp = requests.post(f'{url}/auth/v1/admin/generate_link', headers={'apikey': key, 'Authorization': f'Bearer {key}'}, json={'type': 'magiclink', 'email': email})
link_data = link_resp.json()
verify_resp = requests.post(f'{url}/auth/v1/verify', headers={'apikey': key}, json={'type': 'magiclink', 'token_hash': link_data.get('hashed_token')})
user_token = verify_resp.json().get('access_token')

endpoint = f"{url}/functions/v1/medical-chat"
print("Calling medical-chat with authenticated user token...")

headers = {
    "apikey": key,
    "Authorization": f"Bearer {user_token}",
    "Content-Type": "application/json"
}

payload = {
    "message": "What is the dosage for Metformin?"
}

t0 = time.time()
try:
    resp = requests.post(endpoint, headers=headers, json=payload, timeout=60)
    elapsed = time.time() - t0
    print(f"Total Elapsed: {elapsed:.3f} s")
    print(f"Status Code: {resp.status_code}")
    print("Response Headers:")
    for hk, hv in resp.headers.items():
        if 'execution' in hk.lower() or 'sb-' in hk.lower() or 'time' in hk.lower() or 'cf-' in hk.lower():
            print(f"  {hk}: {hv}")
    try:
        data = resp.json()
        print("Response JSON Keys:", list(data.keys()))
        print("Answer preview:", data.get('answer', '')[:200])
        print("Sources count:", len(data.get('sources', [])))
        print("is_grounded:", data.get('is_grounded'))
        print("requires_emergency:", data.get('requires_emergency'))
    except Exception as je:
        print("Response text:", resp.text[:400])
except Exception as e:
    elapsed = time.time() - t0
    print(f"Request failed after {elapsed:.3f} s: {e}")
