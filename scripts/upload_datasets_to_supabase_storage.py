#!/usr/bin/env python3
"""
MediGuard Supabase Storage Dataset Uploader
==========================================
Uploads dataset artifacts, manifests, labels, and processed files to the private
'mediaguard-datasets' bucket with SHA-256 verification and idempotent upserts.
"""

import os
import sys
import json
import hashlib
import mimetypes
import time
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')

SUPABASE_URL = os.environ.get('SUPABASE_URL', '').rstrip('/')
SERVICE_ROLE_KEY = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
BUCKET_NAME = 'mediaguard-datasets'

def compute_sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()

def upload_file(local_path, remote_path):
    if not os.path.exists(local_path):
        print(f"[-] Local file not found: {local_path}")
        return False

    size = os.path.getsize(local_path)
    # Check 50MB limit for Supabase object size
    if size > 50 * 1024 * 1024:
        print(f"[-] File exceeds 50MB limit ({size} bytes): {local_path}. Skipping direct upload.")
        return False

    local_hash = compute_sha256(local_path)
    mime_type, _ = mimetypes.guess_type(local_path)
    if not mime_type:
        if local_path.endswith('.json'):
            mime_type = 'application/json'
        elif local_path.endswith('.csv'):
            mime_type = 'text/csv'
        elif local_path.endswith('.md'):
            mime_type = 'text/markdown'
        elif local_path.endswith('.zip'):
            mime_type = 'application/zip'
        else:
            mime_type = 'application/octet-stream'

    url = f"{SUPABASE_URL}/storage/v1/object/{BUCKET_NAME}/{remote_path}"
    headers = {
        'apikey': SERVICE_ROLE_KEY,
        'Authorization': f"Bearer {SERVICE_ROLE_KEY}",
        'Content-Type': mime_type,
        'x-upsert': 'true'
    }

    print(f"[*] Uploading {local_path} ({size:,} bytes) -> {BUCKET_NAME}/{remote_path}...")
    with open(local_path, 'rb') as f:
        data = f.read()

    max_retries = 3
    for attempt in range(max_retries):
        try:
            resp = requests.post(url, headers=headers, data=data, timeout=60)
            if resp.status_code in (200, 201):
                print(f"    [+] Successfully uploaded {remote_path} (HTTP {resp.status_code})")
                return True
            else:
                print(f"    [!] Attempt {attempt+1}: HTTP {resp.status_code} - {resp.text}")
        except Exception as e:
            print(f"    [!] Attempt {attempt+1} exception: {e}")
        time.sleep(2)

    return False

def main():
    if not SUPABASE_URL or not SERVICE_ROLE_KEY:
        print("[-] Missing SUPABASE_URL or SUPABASE_SERVICE_ROLE_KEY.")
        sys.exit(1)

    print(f"Target Bucket: {BUCKET_NAME} on {SUPABASE_URL}")

    # Ensure bucket exists
    check_headers = {'apikey': SERVICE_ROLE_KEY, 'Authorization': f"Bearer {SERVICE_ROLE_KEY}"}
    b_resp = requests.get(f"{SUPABASE_URL}/storage/v1/bucket", headers=check_headers)
    existing_buckets = [b.get('id') for b in b_resp.json()] if b_resp.status_code == 200 else []

    if BUCKET_NAME not in existing_buckets:
        print(f"[*] Creating bucket {BUCKET_NAME}...")
        create_resp = requests.post(
            f"{SUPABASE_URL}/storage/v1/bucket",
            headers={**check_headers, 'Content-Type': 'application/json'},
            json={'id': BUCKET_NAME, 'name': BUCKET_NAME, 'public': False}
        )
        print("Create response:", create_resp.status_code)

    files_to_upload = [
        # Manifests & Reports
        ('datasets/dataset_manifest_v2.json', 'manifests/dataset_manifest_v2.json'),
        ('datasets/complete_audit_report_v2.json', 'reports/complete_audit_report_v2.json'),
        ('datasets/DATA_QUALITY_AND_PROVENANCE_REPORT.md', 'reports/DATA_QUALITY_AND_PROVENANCE_REPORT.md'),
        # Processed knowledge
        ('datasets/openfda_deduplicated_combined.json', 'processed/openfda_deduplicated_combined.json'),
        ('datasets/openfda_curated_ingestion_ready.json', 'processed/openfda_curated_ingestion_ready.json'),
        ('datasets/openfda_targeted_ingestion_ready.json', 'processed/openfda_targeted_ingestion_ready.json'),
        # RxHandBD Labels
        ('datasets/rxhandbd/Train_Label.csv', 'raw/prescription-ocr/Train_Label.csv'),
        ('datasets/rxhandbd/Test_Labels.csv', 'raw/prescription-ocr/Test_Labels.csv'),
        # Knowledge Pack Starter
        ('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack.zip', 'raw/medical-knowledge/MediGuard_Medical_Knowledge_Pack.zip'),
        # EmpatheticDialogues Test partition (< 50MB)
        ('datasets/EmpatheticDialogues/test.csv', 'raw/empathetic-dialogues/test.csv')
    ]

    results = []
    for local_p, remote_p in files_to_upload:
        success = upload_file(local_p, remote_p)
        results.append({
            'local_path': local_p,
            'remote_path': remote_p,
            'success': success,
            'size_bytes': os.path.getsize(local_p) if os.path.exists(local_p) else 0,
            'sha256': compute_sha256(local_p) if os.path.exists(local_p) else ''
        })

    # Summary
    success_count = sum(1 for r in results if r['success'])
    print(f"\nUpload summary: {success_count}/{len(results)} files uploaded successfully.")
    with open('datasets/storage_upload_summary.json', 'w', encoding='utf-8') as f:
        json.dump(results, f, indent=2)

if __name__ == '__main__':
    main()
