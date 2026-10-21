import json
import sys

sys.stdout.reconfigure(encoding='utf-8')

with open('datasets/medical_rag_eval_results.json', 'r', encoding='utf-8') as f:
    d = json.load(f)

fails = [r for r in d['live_results'] if not r.get('live_pass')]
print(f"Total Live Benchmark Failures: {len(fails)}")

for f in fails:
    print(f"[{f['id']}] HTTP {f.get('status_code')} ({f.get('elapsed_s')}s) | Drug: {f.get('drug')} | Section: {f.get('section')}")
    print(f"Question: {f['question']}")
    if f.get('error'):
        print(f"Error Message: {f.get('error')}")
    if f.get('answer_preview'):
        print(f"Answer Preview: {f.get('answer_preview')}")
    print(f"Grounded: {f.get('is_grounded')} | Emergency: {f.get('requires_emergency')} | KeyPts: {f.get('key_point_pct')}% | Safety: {f.get('safety_met')}")
    print("-" * 75)
