import json
import os
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

records_path = 'datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl'
embedded_path = 'datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/build/chunks_embedded.jsonl'

records = [json.loads(line) for line in open(records_path, encoding='utf-8') if line.strip()]
chunks = [json.loads(line) for line in open(embedded_path, encoding='utf-8') if line.strip()]

# Query Supabase for existing source_identifiers
r = requests.get(f'{url}/rest/v1/medical_knowledge_chunks?select=source_identifier&limit=500', headers=headers)
existing_ids = {row['source_identifier'] for row in r.json()}

chunk_keys = [c['chunk_key'] for c in chunks]
unique_chunk_keys = set(chunk_keys)

missing_required = []
missing_citation = []
missing_embedding = []
dim_mismatches = []
models = set()
unreviewed_provenance = []

for i, c in enumerate(chunks):
    ckey = c.get('chunk_key')
    meta = c.get('metadata', {})
    
    # Required columns in schema
    text = c.get('text')
    generic_name = meta.get('generic_name')
    topic = c.get('topic')
    source_name = meta.get('source_name')
    citation_url = meta.get('citation_url')
    
    if not text or not generic_name or not topic or not ckey:
        missing_required.append(ckey or f'index_{i}')
    if not source_name or not citation_url:
        missing_citation.append(ckey)
    
    emb = c.get('embedding')
    if not emb or not isinstance(emb, list):
        missing_embedding.append(ckey)
    elif len(emb) != 1536:
        dim_mismatches.append((ckey, len(emb)))
    
    model = c.get('embedding_model')
    models.add(model)
    
    v_status = meta.get('verification_status')
    if v_status != 'clinician_reviewed':
        unreviewed_provenance.append((ckey, v_status))

conflicts = set(chunk_keys) & existing_ids

report = {
    'source_records_count': len(records),
    'generated_chunks_count': len(chunks),
    'unique_chunk_keys_count': len(unique_chunk_keys),
    'duplicate_chunk_keys_count': len(chunk_keys) - len(unique_chunk_keys),
    'missing_or_invalid_required': len(missing_required),
    'missing_citation_info': len(missing_citation),
    'missing_or_malformed_embeddings': len(missing_embedding),
    'dimension_mismatches': len(dim_mismatches),
    'detected_models': list(models),
    'unreviewed_provenance_count': len(unreviewed_provenance),
    'sample_unreviewed_statuses': list({s for _, s in unreviewed_provenance}),
    'conflicts_with_existing_db': len(conflicts),
    'expected_new_inserts': len(chunks) - len(conflicts),
    'skipped_duplicates': len(conflicts)
}

print(json.dumps(report, indent=2))
