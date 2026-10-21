import os
import requests
import dotenv
import time

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
service_key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')
gemini_key = os.environ.get('GEMINI_API_KEY')

print("--- MEASURING INDIVIDUAL BACKEND STAGES ---")

# 1. Measure Auth verification latency
u_resp = requests.get(f'{url}/auth/v1/admin/users/005b5448-a280-49f9-8458-d2ca530b5b8f', headers={'apikey': service_key, 'Authorization': f'Bearer {service_key}'})
email = u_resp.json().get('email')
link_resp = requests.post(f'{url}/auth/v1/admin/generate_link', headers={'apikey': service_key, 'Authorization': f'Bearer {service_key}'}, json={'type': 'magiclink', 'email': email})
verify_resp = requests.post(f'{url}/auth/v1/verify', headers={'apikey': service_key}, json={'type': 'magiclink', 'token_hash': link_resp.json().get('hashed_token')})
user_token = verify_resp.json().get('access_token')

t0 = time.time()
auth_check = requests.get(f'{url}/auth/v1/user', headers={'apikey': service_key, 'Authorization': f'Bearer {user_token}'})
t_auth = time.time() - t0
print(f"Stage 1 - Auth getUser: {t_auth:.3f} s (status {auth_check.status_code})")

# 2. Measure Gemini Query Embedding latency
t0 = time.time()
embed_url = 'https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent'
embed_payload = {
    'model': 'models/gemini-embedding-001',
    'content': {'parts': [{'text': 'What is the dosage for Metformin?'}]},
    'taskType': 'RETRIEVAL_QUERY',
    'outputDimensionality': 1536
}
embed_res = requests.post(embed_url, headers={'x-goog-api-key': gemini_key, 'Content-Type': 'application/json'}, json=embed_payload)
t_embed = time.time() - t0
vec = embed_res.json()['embedding']['values']
print(f"Stage 2 - Gemini Embedding: {t_embed:.3f} s (status {embed_res.status_code})")

# 3. Measure match_medical_knowledge RPC latency
t0 = time.time()
rpc_payload = {
    'query_embedding': '[' + ','.join(f'{x:.8g}' for x in vec) + ']',
    'match_threshold': 0.50,
    'match_count': 8
}
rpc_res = requests.post(f'{url}/rest/v1/rpc/match_medical_knowledge', headers={'apikey': service_key, 'Authorization': f'Bearer {service_key}', 'Content-Type': 'application/json'}, json=rpc_payload)
t_rpc = time.time() - t0
matches = rpc_res.json()
print(f"Stage 3 - Supabase RPC search: {t_rpc:.3f} s (status {rpc_res.status_code}, matches {len(matches)})")

# 4. Measure Gemini Answer Generation latency
# Let's test with gemini-2.5-flash / gemini-2.0-flash / gemini-1.5-flash
for model in ['gemini-2.5-flash', 'gemini-2.0-flash', 'gemini-1.5-flash']:
    t0 = time.time()
    gen_url = f'https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent'
    gen_payload = {
        'contents': [{'role': 'user', 'parts': [{'text': 'Provide a concise 2-sentence summary of metformin dosage.'}]}],
        'generationConfig': {'temperature': 0.2, 'maxOutputTokens': 300}
    }
    gen_res = requests.post(gen_url, headers={'x-goog-api-key': gemini_key, 'Content-Type': 'application/json'}, json=gen_payload)
    t_gen = time.time() - t0
    print(f"Stage 4 - Gemini Generation ({model}): {t_gen:.3f} s (status {gen_res.status_code})")

print("------------------------------------------")
