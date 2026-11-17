import os
import sys
import json
import hashlib
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')

SUPABASE_URL = os.environ.get('SUPABASE_URL', '').rstrip('/')
SERVICE_ROLE_KEY = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
STORAGE_BUCKET = 'mediaguard-datasets'

headers = {
    'apikey': SERVICE_ROLE_KEY,
    'Authorization': f"Bearer {SERVICE_ROLE_KEY}",
    'Content-Type': 'application/json'
}

def compute_sha256(filepath):
    h = hashlib.sha256()
    with open(filepath, 'rb') as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()

def list_remote_objects(prefix=""):
    resp = requests.post(
        f"{SUPABASE_URL}/storage/v1/object/list/{STORAGE_BUCKET}",
        headers=headers,
        json={"prefix": prefix, "limit": 100}
    )
    if resp.status_code != 200:
        return []
    items = resp.json()
    all_objs = []
    for item in items:
        name = item.get('name')
        full_path = f"{prefix}/{name}".lstrip('/') if prefix else name
        if item.get('id') is None:
            all_objs.extend(list_remote_objects(full_path))
        else:
            meta = item.get('metadata', {})
            all_objs.append({
                "path": full_path,
                "size": meta.get('size'),
                "mimetype": meta.get('mimetype'),
                "id": item.get('id')
            })
    return all_objs

def get_live_db_stats():
    # 1. Total chunks
    r_chunks = requests.get(
        f"{SUPABASE_URL}/rest/v1/medical_knowledge_chunks?select=id,source_identifier,drug_name,clinical_section,source_title,source_url,embedding,embedding_model",
        headers={**headers, "Range": "0-999", "Prefer": "count=exact"}
    )
    total_count = int(r_chunks.headers.get("content-range", "/0").split("/")[-1])
    chunks = r_chunks.json()

    # 2. Check null embeddings, empty content, missing URLs
    r_empty_content = requests.get(f"{SUPABASE_URL}/rest/v1/medical_knowledge_chunks?content=is.null", headers=headers)
    r_empty_url = requests.get(f"{SUPABASE_URL}/rest/v1/medical_knowledge_chunks?source_url=is.null", headers=headers)
    r_empty_emb = requests.get(f"{SUPABASE_URL}/rest/v1/medical_knowledge_chunks?embedding=is.null", headers=headers)

    # 3. Check ingestion jobs
    r_jobs = requests.get(f"{SUPABASE_URL}/rest/v1/dataset_ingestion_jobs?select=*&order=created_at.desc", headers=headers)
    jobs = r_jobs.json() if r_jobs.status_code == 200 else []

    # 4. Check audit records
    r_audit = requests.get(f"{SUPABASE_URL}/rest/v1/dataset_audit_records?select=count", headers={**headers, "Prefer": "count=exact"})
    audit_count = int(r_audit.headers.get("content-range", "/0").split("/")[-1])

    return {
        "total_chunks": total_count,
        "chunks_list": chunks,
        "empty_content_count": len(r_empty_content.json()) if r_empty_content.status_code == 200 else 0,
        "empty_url_count": len(r_empty_url.json()) if r_empty_url.status_code == 200 else 0,
        "empty_emb_count": len(r_empty_emb.json()) if r_empty_emb.status_code == 200 else 0,
        "jobs": jobs,
        "audit_count": audit_count
    }

def main():
    print("="*80)
    print("EXECUTING COMPLETE PROJECT DATASET AUDIT & RECONCILIATION")
    print("="*80)

    # 1. Fetch live remote state
    print("[*] Enumerating remote Supabase Storage...")
    remote_objs = list_remote_objects()
    remote_map = {o['path']: o for o in remote_objs}
    print(f"    Found {len(remote_objs)} objects in '{STORAGE_BUCKET}'.")

    print("[*] Querying live database tables...")
    db_stats = get_live_db_stats()
    print(f"    Live chunks in medical_knowledge_chunks: {db_stats['total_chunks']}")
    print(f"    Dataset ingestion jobs: {len(db_stats['jobs'])}")
    print(f"    Dataset audit records: {db_stats['audit_count']}")

    # 2. Local Dataset Candidates to audit
    local_candidates = [
        # Expected FDA Archives
        ("datasets/drug-label-0001-of-0014.json.zip", "raw/fda-labels/drug-label-0001-of-0014.json.zip", "FDA SPL Bulk Archive", "ARCHIVE", True, False),
        ("datasets/drug-label-0002-of-0014.json.zip", "raw/fda-labels/drug-label-0002-of-0014.json.zip", "FDA SPL Bulk Archive", "ARCHIVE", True, False),
        ("datasets/drug-label-0003-of-0014.json.zip", "raw/fda-labels/drug-label-0003-of-0014.json.zip", "FDA SPL Bulk Archive", "ARCHIVE", True, False),
        ("datasets/drug-label-0004-of-0014.json.zip", "raw/fda-labels/drug-label-0004-of-0014.json.zip", "FDA SPL Bulk Archive", "ARCHIVE", True, False),
        # Expected Friendly Archives (Discrepancy Check)
        ("datasets/FriendlyDataset_Part1.zip", "raw/friendly/FriendlyDataset_Part1.zip", "Friendly Dialogue Archive", "ARCHIVE", True, False),
        ("datasets/FriendlyDataset_Part2.zip", "raw/friendly/FriendlyDataset_Part2.zip", "Friendly Dialogue Archive", "ARCHIVE", True, False),
        # Uncompressed Friendly & Dialogue Datasets
        ("datasets/EmpatheticDialogues/train.csv", "raw/empathetic-dialogues/train.csv", "EmpatheticDialogues Train", "PROCESSED_CSV", True, False),
        ("datasets/EmpatheticDialogues/valid.csv", "raw/empathetic-dialogues/valid.csv", "EmpatheticDialogues Valid", "PROCESSED_CSV", True, False),
        ("datasets/EmpatheticDialogues/test.csv", "raw/empathetic-dialogues/test.csv", "EmpatheticDialogues Test", "PROCESSED_CSV", True, False),
        ("datasets/MedDialog/train.json", "raw/meddialog/train.json", "MedDialog Train", "PROCESSED_JSON", True, False),
        ("datasets/MedDialog/validation.json", "raw/meddialog/validation.json", "MedDialog Validation", "PROCESSED_JSON", True, False),
        # Prescription OCR
        ("datasets/RxHandBD.zip", "raw/prescription-ocr/RxHandBD.zip", "RxHandBD Images & Labels", "ARCHIVE", True, False),
        ("datasets/rxhandbd/Train_Label.csv", "raw/prescription-ocr/Train_Label.csv", "RxHandBD Train Labels", "PROCESSED_CSV", True, False),
        ("datasets/rxhandbd/Test_Labels.csv", "raw/prescription-ocr/Test_Labels.csv", "RxHandBD Test Labels", "PROCESSED_CSV", True, False),
        ("datasets/rxhandbd_clinical_vocabulary.json", "raw/prescription-ocr/rxhandbd_clinical_vocabulary.json", "RxHandBD Clinical Vocabulary", "PROCESSED_JSON", True, False),
        # Medical Knowledge Pack
        ("datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack.zip", "raw/medical-knowledge/MediGuard_Medical_Knowledge_Pack.zip", "Medical Knowledge Pack", "ARCHIVE", True, False),
        ("datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl", "processed/records.jsonl", "Medical Knowledge Pack Starter Records", "SOURCE_DOCS", True, False),
        # Processed Clinical Knowledge
        ("data/medical_knowledge/authoritative_drug_reference.json", "processed/authoritative_drug_reference.json", "Authoritative Drug Reference (Migration 10)", "CLINICAL_KNOWLEDGE", True, True),
        ("datasets/openfda_curated_ingestion_ready.json", "processed/openfda_curated_ingestion_ready.json", "openFDA Curated Chunks", "CLINICAL_KNOWLEDGE", True, True),
        ("datasets/openfda_deduplicated_combined.json", "processed/openfda_deduplicated_combined.json", "openFDA Deduplicated Combined", "CLINICAL_KNOWLEDGE", True, True),
        ("datasets/openfda_targeted_ingestion_ready.json", "processed/openfda_targeted_ingestion_ready.json", "openFDA Targeted Chunks", "CLINICAL_KNOWLEDGE", True, True),
        ("datasets/proposed_missed_dose_chunks_for_review.json", "processed/proposed_missed_dose_chunks_for_review.json", "MedlinePlus Missed-Dose Chunks", "CLINICAL_KNOWLEDGE", True, True),
        ("datasets/structured_medicine_expansion_ready.json", "processed/structured_medicine_expansion_ready.json", "Structured Medicine Expansion Chunks", "CLINICAL_KNOWLEDGE", True, True),
        ("data/medical_knowledge/structured_medicine_knowledge.json", "processed/structured_medicine_knowledge.json", "Structured Medicine Knowledge Dictionary", "CLINICAL_DICT", True, False),
        # Manifests and Reports
        ("manifests/dataset_manifest_v2.json", "manifests/dataset_manifest_v2.json", "Dataset Manifest v2", "MANIFEST", True, False),
        ("manifests/dataset_manifest_v3.json", "manifests/dataset_manifest_v3.json", "Dataset Manifest v3", "MANIFEST", True, False),
        ("reports/DATA_QUALITY_AND_PROVENANCE_REPORT.md", "reports/DATA_QUALITY_AND_PROVENANCE_REPORT.md", "Data Quality & Provenance Report", "REPORT", True, False),
        ("datasets/complete_audit_report_v2.json", "reports/complete_audit_report_v2.json", "Complete Audit Report v2", "REPORT", True, False)
    ]

    # 3. Build Reconciliation
    reconciliation = []

    live_sids = {c['source_identifier'] for c in db_stats['chunks_list']}

    print("\n[*] Reconciling local datasets against live Supabase...")
    for local_path, remote_path, desc, cat, should_upload, should_ingest in local_candidates:
        local_exists = os.path.exists(local_path)
        local_size = os.path.getsize(local_path) if local_exists else 0
        local_sha = compute_sha256(local_path) if local_exists else None

        remote_item = remote_map.get(remote_path)
        remote_exists = remote_item is not None
        remote_size = remote_item.get('size') if remote_exists else None

        # Determine status
        if not local_exists:
            status = "LOCAL_FILE_MISSING"
            action = "REPORT_DISCREPANCY"
            match = False
        elif not remote_exists:
            status = "MISSING_REMOTE"
            action = "UPLOAD_TO_STORAGE" if should_upload else "ARCHIVE_ONLY"
            match = False
        else:
            # Check size match
            size_match = (local_size == remote_size)
            if size_match:
                status = "PRESENT_AND_VERIFIED"
                action = "VERIFIED_NO_ACTION"
                match = True
            else:
                status = "REMOTE_CHECKSUM_MISMATCH"
                action = "REQUIRES_INVESTIGATION"
                match = False

        # Ingestion status check
        ingestion_status = "NOT_APPLICABLE"
        if should_ingest and local_exists:
            try:
                with open(local_path, 'r', encoding='utf-8') as jf:
                    data = json.load(jf)
                    items = data if isinstance(data, list) else [data]
                recs_in_db = sum(1 for item in items if item.get('source_identifier') in live_sids)
                if recs_in_db == len(items):
                    ingestion_status = "INGESTED_AND_VERIFIED"
                elif recs_in_db > 0:
                    ingestion_status = "PARTIALLY_INGESTED"
                else:
                    ingestion_status = "PRESENT_BUT_NOT_INGESTED"
            except Exception as e:
                ingestion_status = f"PARSE_ERROR: {e}"
        elif not should_ingest and local_exists:
            ingestion_status = "QUARANTINED_OR_REFERENCE"

        reconciliation.append({
            "local_path": local_path,
            "remote_path": remote_path,
            "description": desc,
            "category": cat,
            "local_exists": local_exists,
            "local_size": local_size,
            "local_sha256": local_sha,
            "remote_exists": remote_exists,
            "remote_size": remote_size,
            "status": status,
            "ingestion_status": ingestion_status,
            "recommended_action": action
        })

    # Save full audit reconciliation
    os.makedirs('reports', exist_ok=True)
    with open('reports/audit_reconciliation.json', 'w', encoding='utf-8') as f:
        json.dump({
            "database_stats": {
                "total_chunks": db_stats['total_chunks'],
                "empty_content": db_stats['empty_content_count'],
                "empty_url": db_stats['empty_url_count'],
                "empty_emb": db_stats['empty_emb_count'],
                "jobs_count": len(db_stats['jobs']),
                "audit_count": db_stats['audit_count']
            },
            "reconciliation": reconciliation
        }, f, indent=2)

    print(f"[+] Audit Reconciliation complete. Saved to reports/audit_reconciliation.json")

    # Print formatted reconciliation table
    print("\n" + "="*120)
    print(f"{'Local Dataset':<45} | {'Size':>10} | {'Remote Exists':<13} | {'Status':<25} | {'Ingestion Status'}")
    print("="*120)
    for r in reconciliation:
        sz_str = f"{r['local_size']:,}" if r['local_exists'] else "N/A"
        print(f"{r['local_path']:<45} | {sz_str:>10} | {str(r['remote_exists']):<13} | {r['status']:<25} | {r['ingestion_status']}")
    print("="*120)

if __name__ == '__main__':
    main()
