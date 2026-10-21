import json

with open('datasets/knowledge_pack_comparison_report.json', 'r', encoding='utf-8') as f:
    report = json.load(f)

with open('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/build/chunks_embedded.jsonl', 'r', encoding='utf-8') as f:
    chunks = [json.loads(line) for line in f]

for i, (r, c) in enumerate(zip(report, chunks)):
    emb = c.get('embedding', [])
    model = c.get('embedding_model')
    dim = c.get('embedding_dimensions')
    txt = c.get('text', '')
    print(f"| {i+1} | {r['drug']} | {r['topic']} | {r['recommendation']} | {model} ({len(emb)}d) | {r['best_prod_match_id']} |")
