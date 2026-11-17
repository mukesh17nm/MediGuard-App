import json
import os

print("--- 1. knowledge_pack_comparison_report.json ---")
with open('datasets/knowledge_pack_comparison_report.json', 'r', encoding='utf-8') as f:
    kp = json.load(f)
if isinstance(kp, list):
    print(f"List with {len(kp)} items. First item keys:", kp[0].keys() if kp else "empty")
    if kp:
        print("First item sample:", json.dumps(kp[0], indent=2)[:300])
elif isinstance(kp, dict):
    print("Dict keys:", list(kp.keys())[:10])

print("\n--- 2. starter records.jsonl ---")
rec_path = 'datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl'
if os.path.exists(rec_path):
    with open(rec_path, 'r', encoding='utf-8') as f:
        lines = [json.loads(line) for line in f if line.strip()]
    print(f"Starter records count: {len(lines)}")
    if lines:
        print("Sample record keys:", list(lines[0].keys()))
        print("Sample record id/source:", lines[0].get('source_identifier') or lines[0].get('id'), lines[0].get('drug_name'))

print("\n--- 3. openfda_curated_ingestion_ready.json ---")
with open('datasets/openfda_curated_ingestion_ready.json', 'r', encoding='utf-8') as f:
    ofda = json.load(f)
print(f"openfda_curated_ingestion_ready type: {type(ofda)} - len: {len(ofda)}")
if isinstance(ofda, list) and ofda:
    print("Sample keys:", list(ofda[0].keys()))
    print("Sample item:", ofda[0].get('drug_name'), ofda[0].get('clinical_section'), ofda[0].get('source_identifier'))

print("\n--- 4. openfda_deduplicated_combined.json ---")
with open('datasets/openfda_deduplicated_combined.json', 'r', encoding='utf-8') as f:
    dedup = json.load(f)
print(f"openfda_deduplicated_combined type: {type(dedup)} - len: {len(dedup)}")
if isinstance(dedup, list) and dedup:
    print("Sample keys:", list(dedup[0].keys()))
    print("Sample item:", dedup[0].get('drug_name'), dedup[0].get('clinical_section'), dedup[0].get('source_identifier'))

print("\n--- 5. openfda_targeted_ingestion_ready.json ---")
with open('datasets/openfda_targeted_ingestion_ready.json', 'r', encoding='utf-8') as f:
    targeted = json.load(f)
print(f"openfda_targeted_ingestion_ready type: {type(targeted)} - len: {len(targeted)}")

print("\n--- 6. proposed_missed_dose_chunks_for_review.json ---")
with open('datasets/proposed_missed_dose_chunks_for_review.json', 'r', encoding='utf-8') as f:
    pmd = json.load(f)
print(f"proposed_missed_dose count: {len(pmd)}")
for item in pmd:
    print(" ", item.get('source_identifier'), item.get('drug_name'), item.get('clinical_section'))
