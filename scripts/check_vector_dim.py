import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

resp = requests.get(f"{url}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,embedding,embedding_model&limit=2", headers=headers)
rows = resp.json()
for r in rows:
    emb = r.get('embedding')
    emb_len = len(eval(emb)) if isinstance(emb, str) and emb.startswith('[') else (len(emb) if isinstance(emb, list) else 'unknown')
    print(f"Record {r.get('source_identifier')}: model={r.get('embedding_model')}, vector_len={emb_len}")
