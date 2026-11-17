import json

with open('data/medical_knowledge/structured_medicine_knowledge.json', 'r', encoding='utf-8') as f:
    drugs = json.load(f)

for d in drugs:
    gname = d.get('generic_name')
    print(f"\nDrug: {gname}")
    print(f"  Brand names: {d.get('brand_names')[:4]}")
    print(f"  Approved uses: {d.get('approved_uses')[:100]}...")
    print(f"  Side effects: {d.get('side_effects')[:100]}...")
    print(f"  Warnings: {d.get('serious_warnings')[:100]}...")
    print(f"  Contraindications: {d.get('contraindications')[:100]}...")
    print(f"  Interactions: {d.get('drug_interactions')[:100]}...")
    print(f"  Source URL: {d.get('source_url')}")
