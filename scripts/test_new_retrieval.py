import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')
gemini_key = os.environ.get('GEMINI_API_KEY')
headers = {'apikey': key, 'Authorization': f'Bearer {key}', 'Content-Type': 'application/json'}

def test_query(q):
    res = requests.post(
        f'https://generativelanguage.googleapis.com/v1beta/models/gemini-embedding-001:embedContent?key={gemini_key}',
        json={'model': 'models/gemini-embedding-001', 'content': {'parts': [{'text': q}]}, 'taskType': 'RETRIEVAL_QUERY', 'outputDimensionality': 1536}
    )
    vec = res.json()['embedding']['values']
    rpc_res = requests.post(f'{url}/rest/v1/rpc/match_medical_knowledge', headers=headers, json={
        'query_embedding': '[' + ','.join(f'{x:.8g}' for x in vec) + ']',
        'match_threshold': 0.50,
        'match_count': 2
    })
    matches = rpc_res.json()
    print(f'Query: "{q}" -> Matches ({len(matches)}):')
    for m in matches:
        dname = m.get('drug_name')
        sec = m.get('clinical_section')
        sim = round(m.get('similarity', 0), 3)
        print(f'  Drug: {dname}, Section: {sec}, Similarity: {sim}')

if __name__ == '__main__':
    test_query('What should I do if I forget to take my morning Levothyroxine dose?')
    print()
    test_query('I missed taking my Amoxicillin antibiotic tablet')
