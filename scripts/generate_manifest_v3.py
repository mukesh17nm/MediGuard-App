import os
import json
import hashlib
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')
url = os.environ.get('SUPABASE_URL', '').rstrip('/')
key = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

def compute_sha256(filepath):
    h = hashlib.sha256()
    with open(filepath, 'rb') as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()

manifest_items = [
    # Manifests & Reports
    {"id": "manifest-v2", "name": "dataset_manifest_v2.json", "local_path": "datasets/dataset_manifest_v2.json", "storage_path": "manifests/dataset_manifest_v2.json", "category": "manifest", "format": "JSON"},
    {"id": "manifest-v3", "name": "dataset_manifest_v3.json", "local_path": "manifests/dataset_manifest_v3.json", "storage_path": "manifests/dataset_manifest_v3.json", "category": "manifest", "format": "JSON"},
    {"id": "audit-report-v2", "name": "complete_audit_report_v2.json", "local_path": "datasets/complete_audit_report_v2.json", "storage_path": "reports/complete_audit_report_v2.json", "category": "report", "format": "JSON"},
    {"id": "data-provenance-report", "name": "DATA_QUALITY_AND_PROVENANCE_REPORT.md", "local_path": "datasets/DATA_QUALITY_AND_PROVENANCE_REPORT.md", "storage_path": "reports/DATA_QUALITY_AND_PROVENANCE_REPORT.md", "category": "report", "format": "MARKDOWN"},
    {"id": "medical-rag-eval-dataset", "name": "medical_rag_eval_dataset.jsonl", "local_path": "datasets/medical_rag_eval_dataset.jsonl", "storage_path": "reports/medical_rag_eval_dataset.jsonl", "category": "report", "format": "JSONL"},
    {"id": "medical-rag-eval-results", "name": "medical_rag_eval_results.json", "local_path": "datasets/medical_rag_eval_results.json", "storage_path": "reports/medical_rag_eval_results.json", "category": "report", "format": "JSON"},

    # Processed Clinical Knowledge
    {"id": "authoritative-drug-ref", "name": "authoritative_drug_reference.json", "local_path": "data/medical_knowledge/authoritative_drug_reference.json", "storage_path": "processed/authoritative_drug_reference.json", "category": "processed_clinical", "format": "JSON", "record_count": 32},
    {"id": "openfda-curated", "name": "openfda_curated_ingestion_ready.json", "local_path": "datasets/openfda_curated_ingestion_ready.json", "storage_path": "processed/openfda_curated_ingestion_ready.json", "category": "processed_clinical", "format": "JSON", "record_count": 259},
    {"id": "openfda-dedup", "name": "openfda_deduplicated_combined.json", "local_path": "datasets/openfda_deduplicated_combined.json", "storage_path": "processed/openfda_deduplicated_combined.json", "category": "processed_clinical", "format": "JSON", "record_count": 262},
    {"id": "openfda-ingestion-ready", "name": "openfda_ingestion_ready.json", "local_path": "datasets/openfda_ingestion_ready.json", "storage_path": "processed/openfda_ingestion_ready.json", "category": "processed_clinical", "format": "JSON", "record_count": 91},
    {"id": "openfda-sample", "name": "openfda_sample.jsonl", "local_path": "datasets/openfda_sample.jsonl", "storage_path": "processed/openfda_sample.jsonl", "category": "processed_clinical", "format": "JSONL", "record_count": 20},
    {"id": "openfda-targeted-eval", "name": "openfda_targeted_eval_sample.jsonl", "local_path": "datasets/openfda_targeted_eval_sample.jsonl", "storage_path": "processed/openfda_targeted_eval_sample.jsonl", "category": "processed_clinical", "format": "JSONL", "record_count": 27},
    {"id": "openfda-targeted", "name": "openfda_targeted_ingestion_ready.json", "local_path": "datasets/openfda_targeted_ingestion_ready.json", "storage_path": "processed/openfda_targeted_ingestion_ready.json", "category": "processed_clinical", "format": "JSON", "record_count": 204},
    {"id": "missed-dose-review", "name": "proposed_missed_dose_chunks_for_review.json", "local_path": "datasets/proposed_missed_dose_chunks_for_review.json", "storage_path": "processed/proposed_missed_dose_chunks_for_review.json", "category": "processed_clinical", "format": "JSON", "record_count": 2},
    {"id": "structured-medicine-expansion", "name": "structured_medicine_expansion_ready.json", "local_path": "datasets/structured_medicine_expansion_ready.json", "storage_path": "processed/structured_medicine_expansion_ready.json", "category": "processed_clinical", "format": "JSON", "record_count": 34},
    {"id": "structured-medicine-knowledge", "name": "structured_medicine_knowledge.json", "local_path": "data/medical_knowledge/structured_medicine_knowledge.json", "storage_path": "processed/structured_medicine_knowledge.json", "category": "processed_clinical", "format": "JSON", "record_count": 12},

    # Raw Datasets & Benchmarks
    {"id": "empathetic-dialogues-test", "name": "test.csv", "local_path": "datasets/EmpatheticDialogues/test.csv", "storage_path": "raw/empathetic-dialogues/test.csv", "category": "raw_dialogue_quarantined", "format": "CSV", "record_count": 10943},
    {"id": "empathetic-dialogues-train", "name": "train.csv", "local_path": "datasets/EmpatheticDialogues/train.csv", "storage_path": "raw/empathetic-dialogues/train.csv", "category": "raw_dialogue_quarantined", "format": "CSV", "record_count": 76673},
    {"id": "empathetic-dialogues-valid", "name": "valid.csv", "local_path": "datasets/EmpatheticDialogues/valid.csv", "storage_path": "raw/empathetic-dialogues/valid.csv", "category": "raw_dialogue_quarantined", "format": "CSV", "record_count": 12030},
    {"id": "meddialog-validation", "name": "validation.json", "local_path": "datasets/MedDialog/validation.json", "storage_path": "raw/meddialog/validation.json", "category": "raw_dialogue_quarantined", "format": "JSON", "record_count": 25174},
    {"id": "medical-knowledge-pack-zip", "name": "MediGuard_Medical_Knowledge_Pack.zip", "local_path": "datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack.zip", "storage_path": "raw/medical-knowledge/MediGuard_Medical_Knowledge_Pack.zip", "category": "raw_knowledge", "format": "ZIP"},
    {"id": "medical-knowledge-pack-records", "name": "records.jsonl", "local_path": "datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/data/starter/records.jsonl", "storage_path": "raw/medical-knowledge/records.jsonl", "category": "raw_knowledge", "format": "JSONL", "record_count": 4},
    {"id": "rxhandbd-full-zip", "name": "RxHandBD.zip", "local_path": "datasets/RxHandBD.zip", "storage_path": "raw/prescription-ocr/RxHandBD.zip", "category": "raw_prescription_ocr", "format": "ZIP"},
    {"id": "rxhandbd-vocab", "name": "rxhandbd_clinical_vocabulary.json", "local_path": "datasets/rxhandbd_clinical_vocabulary.json", "storage_path": "raw/prescription-ocr/rxhandbd_clinical_vocabulary.json", "category": "raw_prescription_ocr", "format": "JSON", "record_count": 1539},
    {"id": "rxhandbd-test-labels", "name": "Test_Labels.csv", "local_path": "datasets/rxhandbd/Test_Labels.csv", "storage_path": "raw/prescription-ocr/Test_Labels.csv", "category": "raw_prescription_ocr", "format": "CSV", "record_count": 1115},
    {"id": "rxhandbd-train-labels", "name": "Train_Label.csv", "local_path": "datasets/rxhandbd/Train_Label.csv", "storage_path": "raw/prescription-ocr/Train_Label.csv", "category": "raw_prescription_ocr", "format": "CSV", "record_count": 4463}
]

for item in manifest_items:
    lp = item['local_path']
    if os.path.exists(lp):
        item['size_bytes'] = os.path.getsize(lp)
        item['sha256'] = compute_sha256(lp)
        item['status'] = "AVAILABLE"
    else:
        item['status'] = "MISSING_LOCAL"

manifest = {
    "manifest_version": "3.1.0",
    "updated_at": "2026-11-01T00:05:00Z",
    "total_datasets": len(manifest_items),
    "datasets": manifest_items
}

manifest_file = 'manifests/dataset_manifest_v3.json'
with open(manifest_file, 'w', encoding='utf-8') as f:
    json.dump(manifest, f, indent=2)

print(f"Generated {manifest_file} with {len(manifest_items)} items.")

# Upload updated manifest to storage
up_url = f"{url}/storage/v1/object/mediaguard-datasets/{manifest_file}"
h = {'apikey': key, 'Authorization': f"Bearer {key}", "Content-Type": "application/json", "x-upsert": "true"}
with open(manifest_file, 'rb') as f:
    r = requests.post(up_url, headers=h, data=f.read())
print(f"Uploaded updated manifest to storage: HTTP {r.status_code}")
