import os
import requests
import dotenv
from collections import Counter

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
headers = {'apikey': key, 'Authorization': f'Bearer {key}'}

# 1. Total count
resp = requests.get(f"{url}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,drug_name,clinical_section,embedding_model", headers={**headers, "Range": "0-999", "Prefer": "count=exact"})
content_range = resp.headers.get("content-range", "")
total_count = int(content_range.split("/")[-1]) if "/" in content_range else len(resp.json())
rows = resp.json()

print(f"Total Rows in medical_knowledge_chunks: {total_count}")

# 2. Duplicate detection
sids = [r.get('source_identifier') for r in rows]
sid_counts = Counter(sids)
dups = {k: v for k, v in sid_counts.items() if v > 1}
print(f"Duplicate source_identifier count: {len(dups)}")
if dups:
    print(f"Duplicates found: {dups}")

# 3. Check the two missed-dose records
missed_dose_ids = ['medlineplus-levothyroxine-missed-dose-001', 'medlineplus-amoxicillin-missed-dose-001']
for mid in missed_dose_ids:
    found = any(r.get('source_identifier') == mid for r in rows)
    matched_row = next((r for r in rows if r.get('source_identifier') == mid), None)
    print(f"Record '{mid}': present={found}")
    if matched_row:
        print(f"   Drug: {matched_row.get('drug_name')} | Section: {matched_row.get('clinical_section')} | Model: {matched_row.get('embedding_model')}")

# 4. Model distribution
models = Counter(r.get('embedding_model') for r in rows)
print(f"Embedding models distribution: {dict(models)}")

# 5. Clinical sections distribution
sections = Counter(r.get('clinical_section') for r in rows)
print(f"Clinical sections distribution: {dict(sections)}")

# 6. Distinct drugs count
drugs = Counter(r.get('drug_name') for r in rows)
print(f"Distinct drugs count: {len(drugs)}")
