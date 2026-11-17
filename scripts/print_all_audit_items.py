import json

with open('datasets/complete_audit_report.json', 'r', encoding='utf-8') as f:
    d = json.load(f)

for idx, item in enumerate(d.get('datasets_comparison', [])):
    print(f"[{idx+1}] {item.get('name')}")
    print(f"     Path: {item.get('path')}")
    print(f"     Type: {item.get('type')}")
    print(f"     Exists: {item.get('exists')}")
    print(f"     Status: {item.get('status')}")
