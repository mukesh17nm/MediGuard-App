import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')
gemini_key = os.environ.get('GEMINI_API_KEY')
headers = {'apikey': key, 'Authorization': f'Bearer {key}', 'Content-Type': 'application/json'}

embed_url = 'https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent'
embed_payload = {
    'model': 'models/gemini-embedding-001',
    'content': {'parts': [{'text': 'What is the dosage for Metformin?'}]},
    'taskType': 'RETRIEVAL_QUERY',
    'outputDimensionality': 1536
}
res = requests.post(embed_url, headers={'x-goog-api-key': gemini_key, 'Content-Type': 'application/json'}, json=embed_payload)
vec = res.json()['embedding']['values']
print('Query vector length:', len(vec))

rpc_payload = {
    'query_embedding': '[' + ','.join(f'{x:.8g}' for x in vec) + ']',
    'match_threshold': 0.40,
    'match_count': 3
}
rpc_res = requests.post(f'{url}/rest/v1/rpc/match_medical_knowledge', headers=headers, json=rpc_payload)
print('RPC Status:', rpc_res.status_code)
results = rpc_res.json()
print('Returned matches count:', len(results))
for i, m in enumerate(results):
    dname = m.get('drug_name')
    sec = m.get('clinical_section')
    sim = round(m.get('similarity', 0), 4)
    stitle = m.get('source_title')
    print(f'Match {i+1}: Drug={dname}, Section={sec}, Sim={sim}, Title={stitle}')
