import json

with open('data/medical_knowledge/authoritative_drug_reference.json', 'r', encoding='utf-8') as f:
    data = json.load(f)

print(f"Total records: {len(data)}")
if data:
    print("Keys of first record:", list(data[0].keys()))
    print("First record sample:", json.dumps(data[0], indent=2)[:400])
