#!/usr/bin/env python3
"""
Extract OpenFDA Sample Drug Labels (Streaming)
=============================================
Safely streams drug label records directly from the openFDA ZIP archive
(datasets/drug-label-0001-of-0014.json.zip) without extracting the entire
634MB uncompressed archive to disk or reading it all into memory.

Requirements & Design:
1. Zero external dependencies: Uses Python standard library (zipfile, json).
2. Streaming parser: Reads chunks (64KB) from zipfile.open() and uses
   json.JSONDecoder().raw_decode() to parse individual record objects.
3. Clinical suitability filter:
   - Filters for substantive human prescription/OTC drugs.
   - Requires non-empty indications, dosage, warnings/boxed warning, and
     adverse reactions or drug interactions.
   - Filters out cosmetics, sunscreens, and incomplete records.
4. Deduplication: Tracks set_id and normalized drug names.
5. Saves exactly the target number of records (default: 20) to
   datasets/openfda_sample.jsonl.
6. Validates the generated output file.
"""

import os
import sys
import json
import zipfile
import argparse
from typing import Dict, Any, Optional, List, Set


DEFAULT_ZIP_PATH = os.path.join("datasets", "drug-label-0001-of-0014.json.zip")
DEFAULT_OUTPUT_PATH = os.path.join("datasets", "openfda_sample.jsonl")
DEFAULT_TARGET_COUNT = 20
CHUNK_SIZE = 65536


def clean_section(val: Any) -> Optional[str]:
    """Clean and normalize a clinical section field from openFDA."""
    if not val:
        return None
    if isinstance(val, list):
        items = [str(item).strip() for item in val if str(item).strip()]
        text = "\n\n".join(items)
    else:
        text = str(val).strip()
    return text if text else None


def format_source_url(set_id: Optional[str], record_id: Optional[str]) -> str:
    """Generate canonical DailyMed / openFDA reference URL."""
    if set_id:
        return f"https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid={set_id}"
    if record_id:
        return f"https://api.fda.gov/drug/label.json?search=id:{record_id}"
    return "https://open.fda.gov/apis/drug/label/"


def is_cosmetic_or_sunscreen(obj: Dict[str, Any], brand_names: List[str], generic_names: List[str]) -> bool:
    """Detect non-pharmaceutical cosmetic/sunscreen products."""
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

    # Check active ingredient list if generic name is purely SPF ingredients
    spf_actives = {"octinoxate", "titanium dioxide", "zinc oxide", "octocrylene", "octisalate", "avobenzone", "homosalate"}
    if generic_names:
        generic_tokens = set(generic_names[0].lower().replace(",", " ").replace("%", " ").split())
        if generic_tokens and generic_tokens.issubset(spf_actives | {"and", "with", "&"}):
            return True

    return False


def extract_sample(
    zip_path: str = DEFAULT_ZIP_PATH,
    output_path: str = DEFAULT_OUTPUT_PATH,
    target_count: int = DEFAULT_TARGET_COUNT
) -> List[Dict[str, Any]]:
    """Stream from ZIP, filter suitable clinical records, and write to JSONL."""
    if not os.path.isfile(zip_path):
        raise FileNotFoundError(f"OpenFDA ZIP archive not found: {zip_path}")

    os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)

    print(f"Opening archive: {zip_path}")
    extracted_records: List[Dict[str, Any]] = []
    seen_set_ids: Set[str] = set()
    seen_drug_names: Set[str] = set()
    scanned_count = 0

    with zipfile.ZipFile(zip_path, "r") as z:
        # Find the inner JSON file
        json_filenames = [n for n in z.namelist() if n.endswith(".json")]
        if not json_filenames:
            raise ValueError(f"No JSON file found in {zip_path}")
        inner_filename = json_filenames[0]
        print(f"Streaming from inner file: {inner_filename}")

        with z.open(inner_filename) as f:
            decoder = json.JSONDecoder()
            buf = ""

            # Fast-forward until the "results": [ array is reached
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

            print("Located 'results' array. Streaming and filtering clinical records...")

            while len(extracted_records) < target_count:
                buf = buf.lstrip(" \t\r\n,")
                if not buf:
                    chunk = f.read(CHUNK_SIZE).decode("utf-8", errors="replace")
                    if not chunk:
                        break
                    buf += chunk
                    buf = buf.lstrip(" \t\r\n,")

                if buf.startswith("]"):
                    # End of results array
                    break

                try:
                    obj, end_idx = decoder.raw_decode(buf)
                    buf = buf[end_idx:]
                    scanned_count += 1
                except json.JSONDecodeError:
                    chunk = f.read(CHUNK_SIZE).decode("utf-8", errors="replace")
                    if not chunk:
                        break
                    buf += chunk
                    continue

                if not isinstance(obj, dict):
                    continue

                # Extract OpenFDA metadata
                openfda = obj.get("openfda", {})
                generic_names = openfda.get("generic_name", [])
                brand_names = openfda.get("brand_name", [])
                product_types = openfda.get("product_type", [])
                routes = openfda.get("route", [])
                manufacturers = openfda.get("manufacturer_name", [])

                # Determine primary drug name
                primary_name = None
                if generic_names and generic_names[0].strip():
                    primary_name = generic_names[0].strip().title()
                elif brand_names and brand_names[0].strip():
                    primary_name = brand_names[0].strip()

                if not primary_name:
                    continue

                # Filter out cosmetics and sunscreens
                if is_cosmetic_or_sunscreen(obj, brand_names, generic_names):
                    continue

                # Extract core clinical sections
                indications = clean_section(obj.get("indications_and_usage"))
                dosage = clean_section(obj.get("dosage_and_administration"))
                warnings = clean_section(obj.get("warnings") or obj.get("warnings_and_cautions"))
                boxed_warning = clean_section(obj.get("boxed_warning"))
                adverse = clean_section(obj.get("adverse_reactions"))
                interactions = clean_section(obj.get("drug_interactions"))

                # Clinical suitability rules:
                # 1. Must have indications and usage
                # 2. Must have dosage and administration
                # 3. Must have warnings or boxed warning
                # 4. Must have adverse reactions or drug interactions
                if not indications or not dosage or not (warnings or boxed_warning):
                    continue

                if not adverse and not interactions:
                    continue

                # Identifier & deduplication
                record_id = obj.get("id")
                set_id = obj.get("set_id")
                effective_time = obj.get("effective_time")
                dedup_id = set_id or record_id

                norm_name = primary_name.lower()
                if not dedup_id or dedup_id in seen_set_ids or norm_name in seen_drug_names:
                    continue

                seen_set_ids.add(dedup_id)
                seen_drug_names.add(norm_name)

                # Format publication/effective date
                pub_date = None
                if effective_time and len(str(effective_time)) == 8:
                    s = str(effective_time)
                    pub_date = f"{s[:4]}-{s[4:6]}-{s[6:]}"

                clean_record = {
                    "id": record_id,
                    "set_id": set_id,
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
                    "adverse_reactions": adverse,
                    "drug_interactions": interactions,
                    "source_title": f"FDA DailyMed - {primary_name}",
                    "source_url": format_source_url(set_id, record_id),
                }

                extracted_records.append(clean_record)
                print(f"[{len(extracted_records):02d}/{target_count}] Extracted: {primary_name}")

    print(f"\nScan complete. Examined {scanned_count} raw records.")
    print(f"Successfully extracted {len(extracted_records)} suitable clinical drug records.")

    # Write output to JSONL
    print(f"Writing sample to: {output_path}")
    with open(output_path, "w", encoding="utf-8") as out_f:
        for rec in extracted_records:
            out_f.write(json.dumps(rec, ensure_ascii=False) + "\n")

    return extracted_records


def validate_sample(output_path: str = DEFAULT_OUTPUT_PATH, expected_count: int = DEFAULT_TARGET_COUNT) -> bool:
    """Validate the extracted sample JSONL file."""
    print(f"\n--- Validating {output_path} ---")
    if not os.path.isfile(output_path):
        print(f"ERROR: Output file does not exist: {output_path}")
        return False

    lines = []
    with open(output_path, "r", encoding="utf-8") as f:
        lines = [line.strip() for line in f if line.strip()]

    print(f"Total lines in JSONL: {len(lines)}")
    if len(lines) != expected_count:
        print(f"ERROR: Expected {expected_count} lines, found {len(lines)}")
        return False

    errors = 0
    for idx, line in enumerate(lines, 1):
        try:
            data = json.loads(line)
        except Exception as e:
            print(f"Line {idx}: JSON parse error: {e}")
            errors += 1
            continue

        # Check required fields
        if not data.get("drug_name"):
            print(f"Line {idx}: Missing drug_name")
            errors += 1
        if not data.get("indications_and_usage"):
            print(f"Line {idx}: Missing indications_and_usage")
            errors += 1
        if not data.get("dosage_and_administration"):
            print(f"Line {idx}: Missing dosage_and_administration")
            errors += 1
        if not (data.get("warnings") or data.get("boxed_warning")):
            print(f"Line {idx}: Missing warnings or boxed_warning")
            errors += 1
        if not (data.get("adverse_reactions") or data.get("drug_interactions")):
            print(f"Line {idx}: Missing adverse_reactions and drug_interactions")
            errors += 1
        if not data.get("source_url"):
            print(f"Line {idx}: Missing source_url")
            errors += 1

    if errors == 0:
        print(f"SUCCESS: All {len(lines)} records passed schema and content validation!")
        return True
    else:
        print(f"VALIDATION FAILED: Found {errors} issues.")
        return False


def main():
    parser = argparse.ArgumentParser(description="Extract sample clinical drug labels from OpenFDA ZIP archive.")
    parser.add_argument("--zip-path", default=DEFAULT_ZIP_PATH, help="Path to openFDA ZIP file.")
    parser.add_argument("--output", default=DEFAULT_OUTPUT_PATH, help="Path to output JSONL file.")
    parser.add_argument("--count", type=int, default=DEFAULT_TARGET_COUNT, help="Number of records to extract.")
    parser.add_argument("--validate-only", action="store_true", help="Only validate existing output file.")

    args = parser.parse_args()

    if args.validate_only:
        valid = validate_sample(args.output, args.count)
        sys.exit(0 if valid else 1)

    extract_sample(args.zip_path, args.output, args.count)
    valid = validate_sample(args.output, args.count)
    sys.exit(0 if valid else 1)


if __name__ == "__main__":
    main()
