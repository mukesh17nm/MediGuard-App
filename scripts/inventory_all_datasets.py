import os
import json
import csv
import zipfile

def inspect_all():
    print("="*80)
    print("DETAILED DATASET INVENTORY")
    print("="*80)

    datasets_info = []

    # 1. OpenFDA Bulk partitions
    for i in range(1, 5):
        fn = f"datasets/drug-label-000{i}-of-0014.json.zip"
        if os.path.exists(fn):
            size = os.path.getsize(fn)
            datasets_info.append({
                "filename": fn,
                "format": "ZIP (openFDA bulk drug labels)",
                "size_mb": round(size / (1024*1024), 2),
                "source": "U.S. FDA openFDA API bulk export",
                "notes": "Raw multi-gigabyte drug label partitions"
            })

    # 2. Curated OpenFDA Ingestion Files
    for fn in [
        "datasets/openfda_curated_ingestion_ready.json",
        "datasets/openfda_deduplicated_combined.json",
        "datasets/openfda_targeted_ingestion_ready.json",
        "datasets/openfda_ingestion_ready.json",
        "datasets/openfda_sample.jsonl",
        "datasets/openfda_targeted_eval_sample.jsonl",
        "datasets/proposed_missed_dose_chunks_for_review.json"
    ]:
        if os.path.exists(fn):
            size = os.path.getsize(fn)
            cnt = 0
            fmt = "JSON"
            try:
                if fn.endswith('.jsonl'):
                    fmt = "JSONL"
                    with open(fn, 'r', encoding='utf-8') as f:
                        cnt = sum(1 for line in f if line.strip())
                else:
                    with open(fn, 'r', encoding='utf-8') as f:
                        data = json.load(f)
                        cnt = len(data) if isinstance(data, list) else 1
            except Exception as e:
                cnt = f"Err: {e}"
            datasets_info.append({
                "filename": fn,
                "format": fmt,
                "records": cnt,
                "size_mb": round(size / (1024*1024), 3),
                "source": "openFDA SPL Drug Labels",
                "notes": "Curated/extracted clinical sections"
            })

    # 3. Medical Knowledge Pack
    mkp_path = "datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack"
    if os.path.exists(mkp_path):
        for root, dirs, files in os.walk(mkp_path):
            if '.venv' in root: continue
            for f in files:
                full = os.path.join(root, f)
                rel = os.path.relpath(full, ".")
                ext = os.path.splitext(f)[1]
                size = os.path.getsize(full)
                cnt = 0
                if ext in ['.json', '.jsonl', '.csv']:
                    try:
                        if ext == '.jsonl':
                            with open(full, 'r', encoding='utf-8') as jf:
                                cnt = sum(1 for l in jf if l.strip())
                        elif ext == '.json':
                            with open(full, 'r', encoding='utf-8') as jf:
                                d = json.load(jf)
                                cnt = len(d) if isinstance(d, list) else 1
                        elif ext == '.csv':
                            with open(full, 'r', encoding='utf-8') as cf:
                                cnt = sum(1 for _ in cf) - 1
                    except:
                        pass
                datasets_info.append({
                    "filename": rel,
                    "format": ext.upper().lstrip('.'),
                    "records": cnt,
                    "size_mb": round(size / 1024, 2),
                    "source": "MediGuard Medical Knowledge Pack",
                    "notes": f
                })

    # 4. RxHandBD
    for fn in ["datasets/rxhandbd/Train_Label.csv", "datasets/rxhandbd/Test_Labels.csv", "datasets/rxhandbd_clinical_vocabulary.json"]:
        if os.path.exists(fn):
            size = os.path.getsize(fn)
            cnt = 0
            if fn.endswith('.csv'):
                with open(fn, 'r', encoding='utf-8') as f:
                    cnt = sum(1 for _ in f) - 1
            elif fn.endswith('.json'):
                with open(fn, 'r', encoding='utf-8') as f:
                    d = json.load(f)
                    cnt = len(d) if isinstance(d, list) else len(d.keys())
            datasets_info.append({
                "filename": fn,
                "format": os.path.splitext(fn)[1].upper().lstrip('.'),
                "records": cnt,
                "size_mb": round(size / 1024, 2),
                "source": "RxHandBD (Zenodo/Handwritten Prescriptions)",
                "notes": "Prescription vocabulary & label ground-truth"
            })

    # 5. EmpatheticDialogues & MedDialog
    for fn in [
        "datasets/EmpatheticDialogues/train.csv",
        "datasets/EmpatheticDialogues/valid.csv",
        "datasets/EmpatheticDialogues/test.csv",
        "datasets/MedDialog/train.json",
        "datasets/MedDialog/validation.json"
    ]:
        if os.path.exists(fn):
            size = os.path.getsize(fn)
            datasets_info.append({
                "filename": fn,
                "format": os.path.splitext(fn)[1].upper().lstrip('.'),
                "size_mb": round(size / (1024*1024), 2),
                "source": "Conversational Healthcare Benchmark",
                "notes": "Dialogue fine-tuning/eval data"
            })

    # 6. Structured Medicine Knowledge in data/
    for fn in ["data/medical_knowledge/authoritative_drug_reference.json", "data/medical_knowledge/structured_medicine_knowledge.json"]:
        if os.path.exists(fn):
            size = os.path.getsize(fn)
            with open(fn, 'r', encoding='utf-8') as f:
                d = json.load(f)
                cnt = len(d) if isinstance(d, list) else len(d.keys())
            datasets_info.append({
                "filename": fn,
                "format": "JSON",
                "records": cnt,
                "size_mb": round(size / 1024, 2),
                "source": "MediGuard Internal Clinical Dictionary",
                "notes": "Drug reference metadata"
            })

    for d in datasets_info:
        rec_str = f"{d.get('records')} recs" if 'records' in d else ""
        print(f"[{d['format']:<8}] {d['filename']:<65} | {d['size_mb']:>8} MB/KB | {rec_str:<12} | {d['source']}")

if __name__ == '__main__':
    inspect_all()
