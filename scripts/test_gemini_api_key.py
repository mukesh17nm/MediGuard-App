import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
GEMINI_API_KEY = os.environ.get('GEMINI_API_KEY', '')
EMBEDDING_MODEL = 'gemini-embedding-001'

def test_embed():
    endpoint = f"https://generativelanguage.googleapis.com/v1beta/models/{EMBEDDING_MODEL}:embedContent?key={GEMINI_API_KEY}"
    payload = {
        "model": f"models/{EMBEDDING_MODEL}",
        "content": {"parts": [{"text": "Pantoprazole is a proton pump inhibitor used for GERD."}]},
        "taskType": "RETRIEVAL_DOCUMENT",
        "outputDimensionality": 1536
    }
    resp = requests.post(endpoint, json=payload, timeout=30)
    print(f"Gemini Embeddings HTTP {resp.status_code}")
    if resp.status_code == 200:
        vals = resp.json().get('embedding', {}).get('values', [])
        print(f"Vector dimensions: {len(vals)}")
        print(f"Sample: {vals[:3]}")
    else:
        print("Error:", resp.text)

test_embed()
