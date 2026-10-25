"""Turns records into retrieval chunks. Only fields that actually have content produce a chunk,
so 'unknown' can never be embedded as a statement like 'no side effects'."""
from __future__ import annotations

import hashlib
import json
from typing import Any

from .dedupe import record_ingredient_key
from .schema import CONTENT_FIELDS

TOPIC_TITLES = {
    "therapeutic_uses": "What it is used for",
    "common_side_effects": "Common side effects",
    "serious_side_effects": "Serious side effects",
    "emergency_warning_signs": "Warning signs needing urgent care",
    "contraindications": "Who should not use it (contraindications)",
    "precautions": "Precautions and warnings",
    "drug_interactions": "Drug interactions",
    "pregnancy_and_breastfeeding_information": "Pregnancy and breastfeeding",
    "administration_information": "How it is taken (administration)",
    "overdose_information": "Overdose",
}


def _sections_for(rec: dict[str, Any], field: str) -> str:
    return "; ".join(e["source_section"] for e in rec.get("evidence", []) if e["field"] == field)


def chunk_record(rec: dict[str, Any]) -> list[dict[str, Any]]:
    ik = record_ingredient_key(rec)
    strengths = ", ".join(rec.get("strengths") or []) or "strength not retrieved"
    forms = ", ".join(rec.get("dosage_forms") or []) or "form not retrieved"
    route = ", ".join(rec.get("route") or []) or "route not retrieved"
    chunks = []
    for field in CONTENT_FIELDS:
        items = rec.get(field)
        if not items:
            continue
        status = rec["field_status"].get(field)
        header = (f"Medicine: {rec['generic_name']} ({forms}; {strengths}; {route}). "
                  f"Source: {rec['source_name']}, document {rec.get('source_document_id')}, "
                  f"label effective {rec.get('source_updated_at')}.")
        body = "\n".join(f"- {i}" for i in items)
        partial_note = ("\nNote: this list is PARTIAL - the source label contains more than was retrieved."
                        if status == "partial" else "")
        text = (f"{header}\nTopic: {TOPIC_TITLES[field]}\n{body}{partial_note}\n"
                f"Label section(s): {_sections_for(rec, field)}.")
        group = f"{rec['record_id']}#{field}"
        h = hashlib.sha256(text.encode()).hexdigest()[:16]
        chunks.append({
            "chunk_key": f"{group}#{h}",
            "group": group,
            "record_id": rec["record_id"],
            "topic": field,
            "ingredient_key": ik,
            "text": text,
            "field_status": status,
            "metadata": {
                "kp": True, "kp_chunk_key": f"{group}#{h}", "kp_group": group, "kp_record_id": rec["record_id"],
                "kp_topic": field, "kp_dataset_version": "0.1.0-starter", "kp_record_version": rec["record_version"],
                "generic_name": rec["generic_name"], "ingredient_key": ik, "field_status": status,
                "source_name": rec["source_name"], "source_url": rec["source_url"],
                "citation_url": rec.get("citation_url") or rec["source_url"],
                "source_document_id": rec.get("source_document_id"), "source_updated_at": rec.get("source_updated_at"),
                "retrieved_at": rec["retrieved_at"], "verification_status": rec["verification_status"],
                "country_or_jurisdiction": rec["country_or_jurisdiction"], "license_note": rec["license_or_usage_notes"],
            },
        })
    return chunks


def chunk_records(records: list[dict[str, Any]]) -> list[dict[str, Any]]:
    out: list[dict[str, Any]] = []
    for r in records:
        out.extend(chunk_record(r))
    return out


def write_jsonl(path, rows) -> int:
    n = 0
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        for r in rows:
            fh.write(json.dumps(r, ensure_ascii=False) + "\n")
            n += 1
    return n
