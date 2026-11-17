import os
import json
import re

print("--- 1. Drugs in authoritative_drug_reference.json ---")
with open('data/medical_knowledge/authoritative_drug_reference.json', 'r', encoding='utf-8') as f:
    auth_drugs = json.load(f)
print(f"Total: {len(auth_drugs)} drugs")
auth_names = set()
for d in auth_drugs:
    name = d.get('name') or d.get('drug_name') or d.get('generic_name')
    auth_names.add(name)
print("Sample:", list(auth_names)[:10])

print("\n--- 2. Drugs in structured_medicine_knowledge.json ---")
with open('data/medical_knowledge/structured_medicine_knowledge.json', 'r', encoding='utf-8') as f:
    struct_drugs = json.load(f)
print(f"Total: {len(struct_drugs)} drugs")
struct_names = set()
for d in struct_drugs:
    name = d.get('name') or d.get('drug_name') or d.get('generic_name')
    struct_names.add(name)
print("Drugs:", struct_names)

print("\n--- 3. Drugs in PrescriptionDrugKnowledge.kt ---")
kt_path = 'app/src/main/java/com/mediguard/app/domain/medical/PrescriptionDrugKnowledge.kt'
if os.path.exists(kt_path):
    with open(kt_path, 'r', encoding='utf-8') as f:
        content = f.read()
    # Find drug names
    matches = re.findall(r'name\s*=\s*"([^"]+)"', content)
    print(f"Drugs found in PrescriptionDrugKnowledge.kt ({len(matches)}):", matches)

print("\n--- 4. Medical Knowledge Pack Starter Records ---")
starter_path = 'datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl'
if os.path.exists(starter_path):
    with open(starter_path, 'r', encoding='utf-8') as f:
        lines = [json.loads(l) for l in f if l.strip()]
    print(f"Starter records: {len(lines)}")
    for l in lines:
        print(" ", l.get('generic_name'), "|", l.get('brand_names'), "|", l.get('source_section'))
