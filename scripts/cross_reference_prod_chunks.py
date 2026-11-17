import os
import json
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

# Fetch all 293 chunks from Supabase
resp = requests.get(
    f"{url}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,drug_name,clinical_section,source_title,source_url,metadata",
    headers={**headers, "Range": "0-999"}
)
prod_chunks = resp.json()
print(f"Total live chunks: {len(prod_chunks)}")

prod_sids = {c['source_identifier']: c for c in prod_chunks}

# Check against openfda_deduplicated_combined.json
if os.path.exists('datasets/openfda_deduplicated_combined.json'):
    with open('datasets/openfda_deduplicated_combined.json', 'r', encoding='utf-8') as f:
        ofda_combined = json.load(f)
    print(f"\nopenfda_deduplicated_combined.json has {len(ofda_combined)} items.")
    matching_sids = [item['source_identifier'] for item in ofda_combined if item.get('source_identifier') in prod_sids]
    print(f"Matching source_identifiers in prod: {len(matching_sids)} / {len(ofda_combined)}")
    missing_in_prod = [item for item in ofda_combined if item.get('source_identifier') not in prod_sids]
    print(f"Items in ofda_combined NOT in prod: {len(missing_in_prod)}")
    if missing_in_prod:
        print("Sample missing items:", [(m.get('drug_name'), m.get('clinical_section'), m.get('source_identifier')) for m in missing_in_prod[:5]])

# Check against openfda_curated_ingestion_ready.json
if os.path.exists('datasets/openfda_curated_ingestion_ready.json'):
    with open('datasets/openfda_curated_ingestion_ready.json', 'r', encoding='utf-8') as f:
        ofda_curated = json.load(f)
    print(f"\nopenfda_curated_ingestion_ready.json has {len(ofda_curated)} items.")
    matching_sids_cur = [item['source_identifier'] for item in ofda_curated if item.get('source_identifier') in prod_sids]
    print(f"Matching source_identifiers in prod: {len(matching_sids_cur)} / {len(ofda_curated)}")
    missing_in_prod_cur = [item for item in ofda_curated if item.get('source_identifier') not in prod_sids]
    print(f"Items in ofda_curated NOT in prod: {len(missing_in_prod_cur)}")

# Check what the 293 live chunks actually have that are NOT in ofda_combined
sids_in_ofda = {item['source_identifier'] for item in ofda_combined if 'source_identifier' in item}
prod_not_in_ofda = [c for c in prod_chunks if c['source_identifier'] not in sids_in_ofda]
print(f"\nLive prod chunks NOT in ofda_combined: {len(prod_not_in_ofda)}")
for c in prod_not_in_ofda[:10]:
    print(" ", c.get('source_identifier'), "|", c.get('drug_name'), "|", c.get('clinical_section'))

# Check migrations to see migration 10 or initial chunks
migration_files = os.listdir('supabase/migrations')
print(f"\nMigration files in supabase/migrations ({len(migration_files)}):")
for mf in sorted(migration_files):
    print(" ", mf)
