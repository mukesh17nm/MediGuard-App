import os
import hashlib
import json
import csv

def compute_sha256(path):
    h = hashlib.sha256()
    with open(path, 'rb') as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()

def audit_empathetic():
    stats = {}
    for split in ['train', 'valid', 'test']:
        p = f'datasets/EmpatheticDialogues/{split}.csv'
        if not os.path.exists(p):
            continue
        size = os.path.getsize(p)
        sha = compute_sha256(p)
        total_rows = 0
        malformed = 0
        contexts = set()
        conv_ids = set()
        with open(p, 'r', encoding='utf-8', errors='replace') as f:
            reader = csv.reader(f)
            header = next(reader)
            for row in reader:
                total_rows += 1
                if len(row) < 6:
                    malformed += 1
                else:
                    conv_ids.add(row[0])
                    contexts.add(row[2])
        stats[split] = {
            'file': p,
            'size_bytes': size,
            'sha256': sha,
            'header': header,
            'utterances': total_rows,
            'distinct_dialogues': len(conv_ids),
            'distinct_emotions': len(contexts),
            'malformed_rows': malformed
        }
    return stats

def audit_meddialog():
    stats = {}
    for split in ['train', 'validation']:
        p = f'datasets/MedDialog/{split}.json'
        if not os.path.exists(p):
            continue
        size = os.path.getsize(p)
        sha = compute_sha256(p)
        with open(p, 'r', encoding='utf-8') as f:
            data = json.load(f)
        empty_patient = 0
        empty_doctor = 0
        for item in data:
            if not item.get('patient_message', '').strip():
                empty_patient += 1
            if not item.get('doctor_response', '').strip():
                empty_doctor += 1
        stats[split] = {
            'file': p,
            'size_bytes': size,
            'sha256': sha,
            'total_dialogues': len(data),
            'empty_patient_messages': empty_patient,
            'empty_doctor_responses': empty_doctor
        }
    return stats

def audit_rxhandbd():
    stats = {}
    for split, fn in [('train', 'Train_Label.csv'), ('test', 'Test_Labels.csv')]:
        p = f'datasets/rxhandbd/{fn}'
        if not os.path.exists(p):
            continue
        size = os.path.getsize(p)
        sha = compute_sha256(p)
        images_dir = f'datasets/rxhandbd/{"Train_Set" if split == "train" else "Test_Set"}'
        images_on_disk = len(os.listdir(images_dir)) if os.path.exists(images_dir) else 0
        missing_images = 0
        tokens = []
        with open(p, 'r', encoding='utf-8') as f:
            reader = csv.reader(f)
            header = next(reader)
            for row in reader:
                if len(row) >= 2:
                    img_path = os.path.join(images_dir, row[0])
                    if not os.path.exists(img_path):
                        missing_images += 1
                    tokens.append(row[1].strip())
        stats[split] = {
            'file': p,
            'size_bytes': size,
            'sha256': sha,
            'header': header,
            'labeled_samples': len(tokens),
            'images_on_disk': images_on_disk,
            'missing_image_files': missing_images,
            'distinct_words': len(set(tokens))
        }
    return stats

def audit_fda_chunks():
    p = 'datasets/openfda_deduplicated_combined.json'
    if not os.path.exists(p):
        return {}
    size = os.path.getsize(p)
    sha = compute_sha256(p)
    with open(p, 'r', encoding='utf-8') as f:
        data = json.load(f)
    drugs = set(d.get('drug_name') for d in data)
    sections = set(d.get('clinical_section') for d in data)
    return {
        'file': p,
        'size_bytes': size,
        'sha256': sha,
        'total_chunks': len(data),
        'distinct_drugs': len(drugs),
        'clinical_sections': sorted(list(sections))
    }

if __name__ == '__main__':
    print('Auditing EmpatheticDialogues...')
    emp = audit_empathetic()
    print('Auditing MedDialog...')
    med = audit_meddialog()
    print('Auditing RxHandBD...')
    rxh = audit_rxhandbd()
    print('Auditing openFDA...')
    fda = audit_fda_chunks()

    full_report = {
        'empathetic_dialogues': emp,
        'meddialog': med,
        'rxhandbd': rxh,
        'openfda_deduplicated': fda
    }

    with open('datasets/complete_audit_report_v2.json', 'w', encoding='utf-8') as f:
        json.dump(full_report, f, indent=2)

    print('Audit complete! Saved to datasets/complete_audit_report_v2.json')
