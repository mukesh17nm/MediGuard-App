import json

with open('datasets/complete_audit_report.json', 'r', encoding='utf-8') as f:
    d = json.load(f)

print(f"Keys in complete_audit_report.json: {list(d.keys())}")
if 'summary' in d:
    print("Summary:", d['summary'])
if 'datasets' in d:
    print("Datasets in audit report:")
    for k, v in d['datasets'].items():
        if isinstance(v, dict):
            print(f"  {k}: {v.get('status')} - {v.get('archive_path') or v.get('file_path')}")
        else:
            print(f"  {k}: {v}")
