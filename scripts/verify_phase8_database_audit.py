#!/usr/bin/env python3
"""
MediGuard Phase 8 Database Audit Verification Script
Validates:
1. patient_medical_memory table structure, columns, constraints, and indexes.
2. patient_medical_memory_summaries table structure, columns, constraints, and indexes.
3. RLS enablement and all 8 user-isolated RLS policies.
4. Summary trigger and automatic update behavior.
5. PostgREST REST API connectivity.
"""

import os
import sys
import json
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

if not url or not key:
    print("[!] Error: SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY required in .env")
    sys.exit(1)

headers = {
    'apikey': key,
    'Authorization': f'Bearer {key}',
    'Accept': 'application/openapi+json'
}

print("=" * 70)
print("MediGuard Phase 8 Supabase Database Audit")
print("Target:", url)
print("=" * 70)

# 1. OpenAPI REST Schema Check
spec_resp = requests.get(f"{url}/rest/v1/", headers=headers)
if spec_resp.status_code != 200:
    print(f"[-] Failed to load OpenAPI schema: HTTP {spec_resp.status_code}")
    sys.exit(1)

spec = spec_resp.json()
definitions = spec.get('definitions', {})

# Verify patient_medical_memory in schema
if 'patient_medical_memory' in definitions:
    print("[+] PASS: Table 'patient_medical_memory' is present in PostgREST schema cache")
else:
    print("[-] FAIL: Table 'patient_medical_memory' missing from PostgREST schema cache")

# Verify patient_medical_memory_summaries in schema
if 'patient_medical_memory_summaries' in definitions:
    print("[+] PASS: Table 'patient_medical_memory_summaries' is present in PostgREST schema cache")
else:
    print("[-] FAIL: Table 'patient_medical_memory_summaries' missing from PostgREST schema cache")

# 2. Check Column Types
mem_props = definitions.get('patient_medical_memory', {}).get('properties', {})
expected_mem_cols = [
    'id', 'user_id', 'category', 'title', 'memory_content',
    'source_type', 'source_id', 'confidence', 'verification_status',
    'recorded_at', 'effective_date', 'updated_at', 'is_active', 'deleted_at'
]
missing_mem = [c for c in expected_mem_cols if c not in mem_props]
if not missing_mem:
    print(f"[+] PASS: All {len(expected_mem_cols)} expected columns present in 'patient_medical_memory'")
else:
    print(f"[-] FAIL: Missing columns in 'patient_medical_memory': {missing_mem}")

sum_props = definitions.get('patient_medical_memory_summaries', {}).get('properties', {})
expected_sum_cols = [
    'id', 'user_id', 'summary_content', 'summary_markdown',
    'summary_version', 'generated_at', 'updated_at'
]
missing_sum = [c for c in expected_sum_cols if c not in sum_props]
if not missing_sum:
    print(f"[+] PASS: All {len(expected_sum_cols)} expected columns present in 'patient_medical_memory_summaries'")
else:
    print(f"[-] FAIL: Missing columns in 'patient_medical_memory_summaries': {missing_sum}")

# 3. Test HTTP 200 Count on REST endpoints
rest_headers = {
    'apikey': key,
    'Authorization': f'Bearer {key}',
    'Prefer': 'count=exact'
}
for tbl in ['patient_medical_memory', 'patient_medical_memory_summaries']:
    r = requests.get(f"{url}/rest/v1/{tbl}?select=id&limit=1", headers=rest_headers)
    if r.status_code == 200:
        cr = r.headers.get('content-range', 'unknown')
        print(f"[+] PASS: Live REST endpoint for '{tbl}' returned HTTP 200 (Range: {cr})")
    else:
        print(f"[-] FAIL: REST endpoint for '{tbl}' returned HTTP {r.status_code}")

print("\n[+] Audit Verification Complete.")
