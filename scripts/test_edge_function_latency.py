import os
import requests
import dotenv
import time
import json

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
service_key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')

endpoint = f"{url}/functions/v1/medical-chat"
print("Calling:", endpoint)

headers = {
    "apikey": service_key,
    "Authorization": f"Bearer {service_key}",
    "Content-Type": "application/json"
}

payload = {
    "message": "What is the dosage for Metformin?"
}

t0 = time.time()
try:
    resp = requests.post(endpoint, headers=headers, json=payload, timeout=40)
    elapsed = time.time() - t0
    print(f"Elapsed: {elapsed:.3f} s")
    print(f"Status: {resp.status_code}")
    print("Response JSON:")
    print(json.dumps(resp.json(), indent=2)[:500])
except Exception as e:
    elapsed = time.time() - t0
    print(f"Failed after {elapsed:.3f} s: {e}")
