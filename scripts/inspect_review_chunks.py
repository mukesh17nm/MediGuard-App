import json

with open('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/build/chunks_embedded.jsonl', 'r', encoding='utf-8') as f:
    chunks = [json.loads(line) for line in f]

indices = [5, 11, 17, 18, 26, 27]
for idx in indices:
    c = chunks[idx]
    print(f"=== CHUNK #{idx+1}: {c['metadata']['generic_name'].upper()} ({c['topic']}) ===")
    print(c['text'])
    print("-" * 60)

