#!/usr/bin/env python3
"""
Targeted OpenFDA Drug Label Extraction
======================================
Streams directly from OpenFDA bulk ZIP archives:
  - datasets/drug-label-0001-of-0014.json.zip
  - datasets/drug-label-0002-of-0014.json.zip

Searches and extracts clinical drug labels specifically aligned with
MediGuard's RAG evaluation dataset, targeting the 12 primary-care drugs:
  1. Metformin
  2. Amoxicillin
  3. Omeprazole
  4. Levothyroxine
  5. Amlodipine
  6. Atorvastatin
  7. Lisinopril
  8. Ciprofloxacin
  9. Ibuprofen
  10. Acetaminophen
  11. Gabapentin
  12. Sertraline
  (and Losartan & Azithromycin)

Extracts both standalone formulations and representative combination products.
Zero uncompressed archive extraction to disk; zero full archive memory load.
Saves to candidate dataset: datasets/openfda_targeted_eval_sample.jsonl
"""

import os
import sys
import json
import zipfile
import argparse
from typing import Dict, Any, Optional, List, Set, Tuple

PROJECT_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
DEFAULT_ZIPS = [
    os.path.join(PROJECT_ROOT, "datasets", "drug-label-0001-of-0014.json.zip"),
    os.path.join(PROJECT_ROOT, "datasets", "drug-label-0002-of-0014.json.zip"),
]
DEFAULT_OUTPUT_PATH = os.path.join(PROJECT_ROOT, "datasets", "openfda_targeted_eval_sample.jsonl")
CHUNK_SIZE = 65536

# Evaluation-priority target drugs
TARGET_DRUG_SPECS = {
    "metformin": {"display": "Metformin", "max_records": 2},
    "amoxicillin": {"display": "Amoxicillin", "max_records": 2},
    "omeprazole": {"display": "Omeprazole", "max_records": 2},
    "levothyroxine": {"display": "Levothyroxine", "max_records": 2},
    "amlodipine": {"display": "Amlodipine", "max_records": 2},
    "atorvastatin": {"display": "Atorvastatin", "max_records": 2},
    "lisinopril": {"display": "Lisinopril", "max_records": 2},
    "ciprofloxacin": {"display": "Ciprofloxacin", "max_records": 2},
    "ibuprofen": {"display": "Ibuprofen", "max_records": 2},
    "acetaminophen": {"display": "Acetaminophen", "max_records": 2},
    "gabapentin": {"display": "Gabapentin", "max_records": 2},
    "sertraline": {"display": "Sertraline", "max_records": 2},
    "losartan": {"display": "Losartan", "max_records": 2},
    "azithromycin": {"display": "Azithromycin", "max_records": 2},
}


def clean_section(val: Any) -> Optional[str]:
    """Clean and normalize a clinical section field."""
    if not val:
        return None
    if isinstance(val, list):
        items = [str(item).strip() for item in val if str(item).strip()]
        text = "\n\n".join(items)
    else:
        text = str(val).strip()
    return text if text else None


def format_source_url(set_id: Optional[str], record_id: Optional[str]) -> str:
    """Construct canonical DailyMed reference URL."""
    if set_id:
        return f"https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid={set_id}"
    if record_id:
        return f"https://api.fda.gov/drug/label.json?search=id:{record_id}"
    return "https://open.fda.gov/apis/drug/label/"


def is_cosmetic_or_topical_sunscreen(brand_names: List[str], generic_names: List[str]) -> bool:
    """Filter out non-pharmaceutical cosmetics, lipsticks, and pure sunscreens."""
    cosmetic_keywords = {
        "sunscreen", "lip gloss", "lipstick", "foundation", "concealer",
        "shampoo", "conditioner", "cleanser", "moisturizer", "mascara",
        "eyeliner", "blush", "primer", "bb cream", "cc cream"
    }
    all_names = [n.lower() for n in brand_names + generic_names]
    for name in all_names:
        for kw in cosmetic_keywords:
            if kw in name:
                return True
    return False


def matches_target(all_names_lower: str, target_key: str) -> bool:
    """Check if record names match target drug keyword."""
    return target_key in all_names_lower


def is_combination_product(generic_names: List[str], brand_names: List[str]) -> bool:
    """Check if formulation is a combination product."""
    all_text = " ".join([g.lower() for g in generic_names] + [b.lower() for b in brand_names])
    comb_indicators = [" and ", " with ", "/", ",", " + "]
    return any(ind in all_text for ind in comb_indicators)


def extract_targeted_sample(
    zip_paths: List[str] = DEFAULT_ZIPS,
    output_path: str = DEFAULT_OUTPUT_PATH,
) -> List[Dict[str, Any]]:
    """Incrementally stream through ZIP archives and extract targeted records."""
    target_buckets: Dict[str, List[Dict[str, Any]]] = {k: [] for k in TARGET_DRUG_SPECS}
    seen_set_ids: Set[str] = set()
    seen_signatures: Set[str] = set()

    total_scanned = 0

    for zip_path in zip_paths:
        if not os.path.isfile(zip_path):
            print(f"[!] Warning: ZIP archive not found: {zip_path}, skipping.")
            continue

        print(f"\n[+] Opening archive for targeted stream: {os.path.basename(zip_path)}")
        with zipfile.ZipFile(zip_path, "r") as z:
            json_filenames = [n for n in z.namelist() if n.endswith(".json")]
            if not json_filenames:
                continue
            inner_filename = json_filenames[0]
            print(f"    Streaming inner file: {inner_filename}")

            with z.open(inner_filename) as f:
                decoder = json.JSONDecoder()
                buf = ""

                # Fast-forward to "results": [
                while True:
                    chunk = f.read(CHUNK_SIZE).decode("utf-8", errors="replace")
                    if not chunk:
                        break
                    buf += chunk
                    idx = buf.find('"results":')
                    if idx != -1:
                        bracket = buf.find("[", idx)
                        if bracket != -1:
                            buf = buf[bracket + 1:]
                            break

                print("    Located 'results' array. Streaming & matching targeted drug labels...")

                while True:
                    buf = buf.lstrip(" \t\r\n,")
                    if not buf:
                        chunk = f.read(CHUNK_SIZE).decode("utf-8", errors="replace")
                        if not chunk:
                            break
                        buf += chunk
                        buf = buf.lstrip(" \t\r\n,")

                    if buf.startswith("]"):
                        break

                    try:
                        obj, end_idx = decoder.raw_decode(buf)
                        buf = buf[end_idx:]
                        total_scanned += 1
                    except json.JSONDecodeError:
                        chunk = f.read(CHUNK_SIZE).decode("utf-8", errors="replace")
                        if not chunk:
                            break
                        buf += chunk
                        continue

                    if not isinstance(obj, dict):
                        continue

                    openfda = obj.get("openfda", {})
                    generic_names = openfda.get("generic_name", [])
                    brand_names = openfda.get("brand_name", [])
                    product_types = openfda.get("product_type", [])
                    routes = openfda.get("route", [])
                    manufacturers = openfda.get("manufacturer_name", [])

                    if not generic_names and not brand_names:
                        continue

                    if is_cosmetic_or_topical_sunscreen(brand_names, generic_names):
                        continue

                    # Determine primary drug name
                    primary_name = None
                    if generic_names and generic_names[0].strip():
                        primary_name = generic_names[0].strip().title()
                    elif brand_names and brand_names[0].strip():
                        primary_name = brand_names[0].strip()

                    if not primary_name:
                        continue

                    all_names_lower = " ".join([g.lower() for g in generic_names] + [b.lower() for b in brand_names])

                    # Check against evaluation target drugs
                    matching_targets = [
                        t for t in TARGET_DRUG_SPECS
                        if matches_target(all_names_lower, t)
                    ]

                    if not matching_targets:
                        continue

                    # Extract clinical sections
                    indications = clean_section(obj.get("indications_and_usage"))
                    dosage = clean_section(obj.get("dosage_and_administration"))
                    warnings = clean_section(obj.get("warnings") or obj.get("warnings_and_cautions"))
                    boxed_warning = clean_section(obj.get("boxed_warning"))
                    contraindications = clean_section(obj.get("contraindications"))
                    adverse = clean_section(obj.get("adverse_reactions"))
                    interactions = clean_section(obj.get("drug_interactions"))
                    overdosage = clean_section(obj.get("overdosage"))
                    pharmacology = clean_section(obj.get("clinical_pharmacology"))

                    # Must have dosage AND at least warnings or contraindications or indications
                    if not dosage or not (warnings or boxed_warning or contraindications):
                        continue

                    set_id = obj.get("set_id")
                    record_id = obj.get("id")
                    dedup_id = set_id or record_id

                    if not dedup_id or dedup_id in seen_set_ids:
                        continue

                    is_combo = is_combination_product(generic_names, brand_names)
                    effective_time = obj.get("effective_time")
                    pub_date = None
                    if effective_time and len(str(effective_time)) == 8:
                        s = str(effective_time)
                        pub_date = f"{s[:4]}-{s[4:6]}-{s[6:]}"

                    if "homeopathic" in str(product_types).lower() or "homeopathic" in str(generic_names).lower():
                        continue

                    # Attempt to allocate to matching target buckets
                    allocated = False
                    for target in matching_targets:
                        bucket = target_buckets[target]
                        spec = TARGET_DRUG_SPECS[target]

                        # Check existing composition
                        has_standalone = any(not r["is_combination"] for r in bucket)
                        has_combination = any(r["is_combination"] for r in bucket)

                        # Form a signature to prevent duplicate repackagers of exact same drug & formulation
                        signature = f"{target}-{is_combo}-{primary_name.lower()[:20]}"
                        if signature in seen_signatures:
                            continue

                        should_add = False
                        if not is_combo and not has_standalone:
                            # Prioritize getting a pure standalone record
                            if len(bucket) >= spec["max_records"]:
                                combo_indices = [idx for idx, r in enumerate(bucket) if r["is_combination"]]
                                if combo_indices:
                                    removed = bucket.pop(combo_indices[-1])
                                    print(f"    [Replaced COMBO with STANDALONE for {target}]: {removed['drug_name']} -> {primary_name}")
                            should_add = True
                        elif is_combo and not has_combination and len(bucket) < spec["max_records"]:
                            should_add = True
                        elif len(bucket) < spec["max_records"]:
                            should_add = True

                        if should_add:
                            seen_set_ids.add(dedup_id)
                            seen_signatures.add(signature)

                            rec_data = {
                                "id": record_id,
                                "set_id": set_id,
                                "target_key": target,
                                "is_combination": is_combo,
                                "drug_name": primary_name,
                                "generic_name": generic_names[0].strip() if generic_names else None,
                                "brand_names": [b.strip() for b in brand_names if b.strip()],
                                "manufacturer_name": manufacturers[0].strip() if manufacturers else None,
                                "product_type": product_types[0].strip() if product_types else "HUMAN PRESCRIPTION DRUG",
                                "route": routes,
                                "effective_time": pub_date,
                                "indications_and_usage": indications,
                                "dosage_and_administration": dosage,
                                "warnings": warnings,
                                "boxed_warning": boxed_warning,
                                "contraindications": contraindications,
                                "adverse_reactions": adverse,
                                "drug_interactions": interactions,
                                "overdosage": overdosage,
                                "clinical_pharmacology": pharmacology,
                                "source_title": f"FDA DailyMed - {primary_name}",
                                "source_url": format_source_url(set_id, record_id),
                            }
                            bucket.append(rec_data)
                            allocated = True
                            combo_str = "COMBO" if is_combo else "SOLO"
                            print(f"    [+ Found {TARGET_DRUG_SPECS[target]['display']}] ({combo_str:5s}) {primary_name} ({len(bucket)}/{spec['max_records']})")

                    # If all target buckets are full and have standalone representations, break early
                    all_filled = all(
                        len(target_buckets[t]) >= TARGET_DRUG_SPECS[t]["max_records"] and
                        any(not r["is_combination"] for r in target_buckets[t])
                        for t in TARGET_DRUG_SPECS
                    )
                    if all_filled:
                        print("\n[+] All target drug buckets successfully filled with standalone + combination labels!")
                        break

    # Compile all extracted records
    all_extracted: List[Dict[str, Any]] = []
    print("\n" + "=" * 65)
    print(" Targeted OpenFDA Record Extraction Results")
    print("=" * 65)
    for target, spec in TARGET_DRUG_SPECS.items():
        recs = target_buckets[target]
        print(f"  - {spec['display']:<18}: {len(recs)} records")
        for r in recs:
            combo_tag = "[COMBO]" if r["is_combination"] else "[STANDALONE]"
            print(f"      {combo_tag:<14} {r['drug_name']}")
            all_extracted.append(r)

    print(f"\nTotal scanned raw records: {total_scanned}")
    print(f"Total targeted clinical records extracted: {len(all_extracted)}")

    # Deduplicate in case a record was shared across buckets
    unique_records = []
    final_seen = set()
    for r in all_extracted:
        rid = r.get("set_id") or r.get("id")
        if rid not in final_seen:
            final_seen.add(rid)
            unique_records.append(r)

    print(f"Total distinct candidate records to write: {len(unique_records)}")

    # Write candidate sample to separate JSONL
    os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)
    with open(output_path, "w", encoding="utf-8") as out_f:
        for r in unique_records:
            out_f.write(json.dumps(r, ensure_ascii=False) + "\n")

    print(f"Saved candidate dataset to: {output_path}")
    return unique_records


def main():
    parser = argparse.ArgumentParser(description="Targeted OpenFDA clinical drug label extraction.")
    parser.add_argument("--output", default=DEFAULT_OUTPUT_PATH, help="Path for candidate JSONL output.")
    args = parser.parse_args()

    extract_targeted_sample(DEFAULT_ZIPS, args.output)


if __name__ == "__main__":
    main()
