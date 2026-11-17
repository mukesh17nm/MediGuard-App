import os
import json
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

resp = requests.get(f"{url}/rest/v1/medical_knowledge_chunks?select=drug_name", headers={**headers, "Range": "0-999"})
live_drugs = set(r['drug_name'].lower() for r in resp.json())

with open('data/medical_knowledge/structured_medicine_knowledge.json', 'r', encoding='utf-8') as f:
    struct = json.load(f)

print("Comparison of structured_medicine_knowledge to live chunks:")
for d in struct:
    gname = d['generic_name'].lower()
    in_live = any(gname in ld or ld in gname for ld in live_drugs)
    print(f"  {d['generic_name']:<30}: in live DB = {in_live}")
