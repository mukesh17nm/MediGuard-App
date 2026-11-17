import json

with open('datasets/knowledge_pack_comparison_report.json', 'r', encoding='utf-8') as f:
    report = json.load(f)

print(f"Total items in comparison report: {len(report)}")
for item in report[:5]:
    print(f"Item: {item.get('chunk_key')} | Drug: {item.get('drug')} | Topic: {item.get('topic')} | Best match sim: {item.get('best_prod_match_sim')} | Match ID: {item.get('best_prod_match_id')} | Rec: {item.get('recommendation')}")
