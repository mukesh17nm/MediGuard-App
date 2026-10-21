#!/usr/bin/env python3
"""
Convert OpenFDA Sample to Ingestion-Ready Medical Knowledge
===========================================================
Converts sampled OpenFDA drug-label records from datasets/openfda_sample.jsonl
into structured clinical knowledge chunks ready for vector embedding and
ingestion into MediGuard's Supabase medical knowledge base.

Requirements & Standards:
1. Exact Schema Match: Strictly complies with `validate_chunk()` in
   `scripts/ingest_medical_knowledge.py`.
2. Section Normalization: Maps FDA label sections strictly to `ALLOWED_SECTIONS`
   defined in the ingestion script. Never introduces unsupported sections.
3. Strict Fidelity: Uses only fields actually present in the source records.
   Never hallucinates, interpolates, or invents clinical facts.
4. Deterministic Identifiers: Every chunk receives a stable, globally unique
   `source_identifier` based on the FDA SPL `set_id` (or record `id`) and section slug.
5. Deduplication & Pruning: Automatically skips missing/empty sections and
   deduplicates identical chunks.
6. UTF-8 JSON Array: Outputs a valid JSON array to datasets/openfda_ingestion_ready.json.
7. Zero Side Effects: Offline conversion only. Does not generate embeddings,
   call external APIs, or touch remote Supabase tables.
"""

import os
import sys
import json
import argparse
from typing import Dict, Any, List, Optional, Set, Tuple

# Add scripts directory to path to import ingestion validation components
CURRENT_DIR = os.path.dirname(os.path.abspath(__file__))
PROJECT_ROOT = os.path.abspath(os.path.join(CURRENT_DIR, ".."))
if CURRENT_DIR not in sys.path:
    sys.path.insert(0, CURRENT_DIR)

try:
    from ingest_medical_knowledge import validate_chunk, ALLOWED_SECTIONS
except ImportError:
    # Fallback to local definition matching ingest_medical_knowledge.py exactly
    ALLOWED_SECTIONS = {
        "INDICATIONS_AND_USAGE",
        "DOSAGE_AND_ADMINISTRATION",
        "MISSED_DOSE",
        "WARNINGS_AND_PRECAUTIONS",
        "CONTRAINDICATIONS",
        "DRUG_INTERACTIONS",
        "ADVERSE_REACTIONS",
        "OVERDOSAGE",
        "CLINICAL_PHARMACOLOGY",
    }

    def validate_chunk(chunk: Dict[str, Any], index: int) -> Dict[str, Any]:
        required_keys = [
            "drug_name",
            "clinical_section",
            "content",
            "source_title",
            "source_url",
            "source_identifier",
        ]
        for key in required_keys:
            if not chunk.get(key) or not str(chunk[key]).strip():
                raise ValueError(f"Chunk {index} is missing required field: {key}")

        section = str(chunk["clinical_section"]).strip().upper()
        if section not in ALLOWED_SECTIONS:
            raise ValueError(f"Chunk {index} has unsupported section: {section}")

        brand_names = chunk.get("brand_names", [])
        if brand_names is None:
            brand_names = []
        if not isinstance(brand_names, list):
            raise ValueError(f"Chunk {index}: brand_names must be a list.")
        if not all(isinstance(name, str) for name in brand_names):
            raise ValueError(f"Chunk {index}: every brand name must be a string.")

        source_url = str(chunk["source_url"]).strip()
        if not source_url.startswith(("https://", "http://")):
            raise ValueError(f"Chunk {index}: source_url must be an HTTP(S) URL.")

        return {
            "drug_name": str(chunk["drug_name"]).strip(),
            "brand_names": [name.strip() for name in brand_names if name.strip()],
            "clinical_section": section,
            "content": str(chunk["content"]).strip(),
            "source_title": str(chunk["source_title"]).strip(),
            "source_url": source_url,
            "publication_date": chunk.get("publication_date"),
            "source_identifier": str(chunk["source_identifier"]).strip(),
        }


DEFAULT_INPUT_PATH = os.path.join(PROJECT_ROOT, "datasets", "openfda_sample.jsonl")
DEFAULT_OUTPUT_PATH = os.path.join(PROJECT_ROOT, "datasets", "openfda_ingestion_ready.json")

# Mapping of supported FDA record fields to ALLOWED_SECTIONS
# Order determines conversion sequence for each drug
SUPPORTED_SECTION_MAPPINGS = [
    {
        "field": "indications_and_usage",
        "clinical_section": "INDICATIONS_AND_USAGE",
        "slug": "indications",
        "title_suffix": "Indications and Usage",
    },
    {
        "field": "dosage_and_administration",
        "clinical_section": "DOSAGE_AND_ADMINISTRATION",
        "slug": "dosage",
        "title_suffix": "Dosage and Administration",
    },
    {
        "field": "boxed_warning",
        "clinical_section": "WARNINGS_AND_PRECAUTIONS",
        "slug": "boxed-warning",
        "title_suffix": "Boxed Warning",
    },
    {
        "field": "warnings",
        "clinical_section": "WARNINGS_AND_PRECAUTIONS",
        "slug": "warnings",
        "title_suffix": "Warnings and Precautions",
    },
    {
        "field": "contraindications",
        "clinical_section": "CONTRAINDICATIONS",
        "slug": "contraindications",
        "title_suffix": "Contraindications",
    },
    {
        "field": "drug_interactions",
        "clinical_section": "DRUG_INTERACTIONS",
        "slug": "interactions",
        "title_suffix": "Drug Interactions",
    },
    {
        "field": "adverse_reactions",
        "clinical_section": "ADVERSE_REACTIONS",
        "slug": "adverse-reactions",
        "title_suffix": "Adverse Reactions",
    },
    {
        "field": "overdosage",
        "clinical_section": "OVERDOSAGE",
        "slug": "overdosage",
        "title_suffix": "Overdosage",
    },
    {
        "field": "clinical_pharmacology",
        "clinical_section": "CLINICAL_PHARMACOLOGY",
        "slug": "pharmacology",
        "title_suffix": "Clinical Pharmacology",
    },
]

# Fields in openFDA record that are intentionally not mapped to ALLOWED_SECTIONS
UNSUPPORTED_SECTION_FIELDS = {}


def convert_record_to_chunks(
    record: Dict[str, Any],
    record_index: int,
    seen_identifiers: Set[str],
    seen_content_hashes: Set[Tuple[str, str, str]],
    stats: Dict[str, Any],
) -> List[Dict[str, Any]]:
    """
    Extracts supported clinical sections from a single openFDA record
    into valid ingestion chunks.
    """
    drug_name = str(record.get("drug_name") or "").strip()
    if not drug_name:
        stats["records_missing_drug_name"] += 1
        return []

    brand_names = record.get("brand_names") or []
    if isinstance(brand_names, list):
        clean_brands = [str(b).strip() for b in brand_names if str(b).strip()]
    else:
        clean_brands = []

    set_id = record.get("set_id") or record.get("id") or f"rec-{record_index}"
    source_url = record.get("source_url") or f"https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid={set_id}"
    publication_date = record.get("effective_time")

    generated_chunks: List[Dict[str, Any]] = []

    # Track unmapped/unsupported sections
    for unsup_field, reason in UNSUPPORTED_SECTION_FIELDS.items():
        if record.get(unsup_field):
            stats["skipped_unsupported_sections"][unsup_field] = (
                stats["skipped_unsupported_sections"].get(unsup_field, 0) + 1
            )

    # Process supported clinical sections
    for mapping in SUPPORTED_SECTION_MAPPINGS:
        field = mapping["field"]
        clinical_section = mapping["clinical_section"]
        slug = mapping["slug"]
        title_suffix = mapping["title_suffix"]

        raw_val = record.get(field)
        if not raw_val or not str(raw_val).strip():
            stats["skipped_empty_sections"][field] = (
                stats["skipped_empty_sections"].get(field, 0) + 1
            )
            continue

        content = str(raw_val).strip()

        # Generate stable, unique source identifier
        source_identifier = f"openfda-{set_id}-{slug}"

        # Deduplication check: identifier
        if source_identifier in seen_identifiers:
            stats["duplicate_identifiers_skipped"] += 1
            continue

        # Deduplication check: identical content for same drug & section
        content_key = (drug_name.lower(), clinical_section, content)
        if content_key in seen_content_hashes:
            stats["duplicate_content_skipped"] += 1
            continue

        chunk = {
            "drug_name": drug_name,
            "brand_names": clean_brands,
            "clinical_section": clinical_section,
            "content": content,
            "source_title": f"FDA DailyMed - {drug_name} {title_suffix}",
            "source_url": source_url,
            "publication_date": publication_date,
            "source_identifier": source_identifier,
        }

        # Validate with existing ingestion schema
        try:
            validated = validate_chunk(chunk, stats["total_chunks_validated"] + 1)
            seen_identifiers.add(source_identifier)
            seen_content_hashes.add(content_key)
            generated_chunks.append(validated)
            stats["total_chunks_validated"] += 1
            stats["chunks_by_section"][clinical_section] = (
                stats["chunks_by_section"].get(clinical_section, 0) + 1
            )
        except Exception as exc:
            stats["validation_failures"].append({
                "record_index": record_index,
                "drug_name": drug_name,
                "section": clinical_section,
                "error": str(exc)
            })

    return generated_chunks


def convert_openfda_sample(
    input_path: str = DEFAULT_INPUT_PATH,
    output_path: str = DEFAULT_OUTPUT_PATH,
) -> Tuple[List[Dict[str, Any]], Dict[str, Any]]:
    """
    Main conversion routine. Reads JSONL sample and produces
    validated JSON array matching ingest_medical_knowledge.py schema.
    """
    if not os.path.isfile(input_path):
        raise FileNotFoundError(f"Input sample file not found: {input_path}")

    stats: Dict[str, Any] = {
        "input_records_count": 0,
        "records_missing_drug_name": 0,
        "total_chunks_validated": 0,
        "duplicate_identifiers_skipped": 0,
        "duplicate_content_skipped": 0,
        "skipped_empty_sections": {},
        "skipped_unsupported_sections": {},
        "chunks_by_section": {},
        "validation_failures": [],
    }

    seen_identifiers: Set[str] = set()
    seen_content_hashes: Set[Tuple[str, str, str]] = set()
    all_chunks: List[Dict[str, Any]] = []

    print(f"Reading input records from: {input_path}")
    with open(input_path, "r", encoding="utf-8") as f:
        for idx, line in enumerate(f, 1):
            line_str = line.strip()
            if not line_str:
                continue
            stats["input_records_count"] += 1
            try:
                record = json.loads(line_str)
            except Exception as e:
                stats["validation_failures"].append({
                    "record_index": idx,
                    "drug_name": "UNKNOWN",
                    "section": "NONE",
                    "error": f"JSON parse error on line {idx}: {e}"
                })
                continue

            record_chunks = convert_record_to_chunks(
                record=record,
                record_index=idx,
                seen_identifiers=seen_identifiers,
                seen_content_hashes=seen_content_hashes,
                stats=stats,
            )
            all_chunks.extend(record_chunks)

    # Ensure output directory exists
    os.makedirs(os.path.dirname(output_path) or ".", exist_ok=True)

    print(f"Writing {len(all_chunks)} validated chunks as JSON array to: {output_path}")
    with open(output_path, "w", encoding="utf-8") as out_f:
        json.dump(all_chunks, out_f, indent=2, ensure_ascii=False)

    return all_chunks, stats


def print_conversion_report(stats: Dict[str, Any], output_path: str):
    """Prints a clear summary report of the conversion results."""
    print("\n" + "=" * 70)
    print(" MediGuard OpenFDA Sample Conversion & Validation Report")
    print("=" * 70)
    print(f"Input records processed:           {stats['input_records_count']}")
    print(f"Total output chunks generated:     {stats['total_chunks_validated']}")
    print(f"Duplicate chunks skipped:          {stats['duplicate_identifiers_skipped'] + stats['duplicate_content_skipped']}")
    print(f"Schema validation failures:        {len(stats['validation_failures'])}")

    print("\n[+] Chunks by Clinical Section:")
    for section, count in sorted(stats["chunks_by_section"].items()):
        print(f"    - {section:<30}: {count:3d} chunks")

    print("\n[-] Skipped Empty / Absent Sections:")
    for field, count in sorted(stats["skipped_empty_sections"].items()):
        print(f"    - {field:<30}: {count:3d} records missing/empty")

    if stats["skipped_unsupported_sections"]:
        print("\n[-] Skipped Unsupported Schema Sections:")
        for field, count in sorted(stats["skipped_unsupported_sections"].items()):
            reason = UNSUPPORTED_SECTION_FIELDS.get(field, "Not in ALLOWED_SECTIONS")
            print(f"    - {field:<30}: {count:3d} records ({reason})")

    if stats["validation_failures"]:
        print("\n[!] Validation Failures Encountered:")
        for failure in stats["validation_failures"]:
            print(f"    Record {failure['record_index']} ({failure['drug_name']}): {failure['error']}")
    else:
        print("\n[+] Validation: 100% of generated chunks strictly comply with `validate_chunk()`!")

    print(f"\n[+] Output file: {output_path}")
    if os.path.exists(output_path):
        size_bytes = os.path.getsize(output_path)
        print(f"    File size: {size_bytes / 1024:.1f} KB ({size_bytes:,} bytes)")
    print("=" * 70 + "\n")


def main():
    parser = argparse.ArgumentParser(
        description="Convert OpenFDA sample JSONL to ingestion-ready medical knowledge JSON array."
    )
    parser.add_argument(
        "--input",
        default=DEFAULT_INPUT_PATH,
        help=f"Input JSONL file path (default: {DEFAULT_INPUT_PATH})",
    )
    parser.add_argument(
        "--output",
        default=DEFAULT_OUTPUT_PATH,
        help=f"Output JSON file path (default: {DEFAULT_OUTPUT_PATH})",
    )

    args = parser.parse_args()

    chunks, stats = convert_openfda_sample(
        input_path=args.input,
        output_path=args.output,
    )
    print_conversion_report(stats, args.output)

    if stats["validation_failures"]:
        sys.exit(1)
    sys.exit(0)


if __name__ == "__main__":
    main()
