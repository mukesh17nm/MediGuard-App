import json

with open('reports/complete_audit_report_v2.json', 'r', encoding='utf-8') as f:
    audit_report = json.load(f)

print(f"Audit report keys: {list(audit_report.keys())}")
for k, v in audit_report.items():
    if isinstance(v, (int, str, float, bool)):
        print(f"  {k}: {v}")
    elif isinstance(v, dict):
        print(f"  {k} (dict with keys): {list(v.keys())}")
        for sk, sv in v.items():
            print(f"     {sk}: {sv}")
