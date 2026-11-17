import csv
import json
import re

def clean_word(w):
    w = w.strip()
    # Remove surrounding quotes, punctuation
    w = re.sub(r'^[^\w]+|[^\w]+$', '', w)
    return w

def main():
    train_labels = 'datasets/rxhandbd/Train_Label.csv'
    test_labels = 'datasets/rxhandbd/Test_Labels.csv'

    vocab = {}
    for path, split in [(train_labels, 'train'), (test_labels, 'test')]:
        with open(path, 'r', encoding='utf-8') as f:
            reader = csv.reader(f)
            header = next(reader)
            for row in reader:
                if len(row) >= 2:
                    img = row[0].strip()
                    text = clean_word(row[1])
                    if not text:
                        continue
                    key = text.lower()
                    if key not in vocab:
                        vocab[key] = {
                            "original_text": text,
                            "count": 0,
                            "splits": set(),
                            "sample_images": []
                        }
                    vocab[key]["count"] += 1
                    vocab[key]["splits"].add(split)
                    if len(vocab[key]["sample_images"]) < 3:
                        vocab[key]["sample_images"].append(img)

    # Convert sets to lists
    export_list = []
    for k, v in sorted(vocab.items(), key=lambda x: -x[1]["count"]):
        export_list.append({
            "token": v["original_text"],
            "token_lower": k,
            "frequency": v["count"],
            "splits": sorted(list(v["splits"])),
            "sample_images": v["sample_images"]
        })

    print(f"Total distinct vocabulary tokens in RxHandBD: {len(export_list)}")
    print("Top 20 most frequent tokens:")
    for item in export_list[:20]:
        print(f"  {item['token']}: {item['frequency']} occurrences")

    with open('datasets/rxhandbd_clinical_vocabulary.json', 'w', encoding='utf-8') as f:
        json.dump(export_list, f, indent=2)

if __name__ == '__main__':
    main()
