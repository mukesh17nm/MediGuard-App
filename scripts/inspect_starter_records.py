import json

with open('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl', 'r', encoding='utf-8') as f:
    records = [json.loads(line) for line in f if line.strip()]

print(f"Total records in records.jsonl: {len(records)}")
for r in records:
    print(f"Record: {r.get('record_id')} | Drug: {r.get('generic_name')} | Uses len: {len(r.get('therapeutic_uses', ''))} | Source: {r.get('source_name')}")
