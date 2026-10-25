"""JSON-schema + semantic validation, including provenance and 'unknown is not none' rules."""
from __future__ import annotations

import json
import re
from functools import lru_cache
from pathlib import Path
from typing import Any, Iterable

from jsonschema import Draft202012Validator

ROOT = Path(__file__).resolve().parent.parent
SCHEMA_PATH = ROOT / "schema" / "medical_record.schema.json"

CONTENT_FIELDS = [
    "therapeutic_uses", "common_side_effects", "serious_side_effects", "emergency_warning_signs",
    "contraindications", "precautions", "drug_interactions",
    "pregnancy_and_breastfeeding_information", "administration_information", "overdose_information",
]
NEGATIVE_CLAIM = re.compile(
    r"^\s*(none\b|no known\b|no side effects?\b|no interactions?\b|no contraindications?\b|nothing\b|n/?a\b|not applicable\b)",
    re.I,
)


@lru_cache(maxsize=1)
def _validator() -> Draft202012Validator:
    return Draft202012Validator(json.loads(SCHEMA_PATH.read_text(encoding="utf-8")))


def schema_errors(rec: dict[str, Any]) -> list[str]:
    return [f"{'/'.join(map(str, e.absolute_path)) or '<root>'}: {e.message}" for e in _validator().iter_errors(rec)]


def semantic_errors(rec: dict[str, Any]) -> list[str]:
    errs: list[str] = []
    status = rec.get("field_status") or {}
    evidence_fields = {e.get("field") for e in rec.get("evidence", []) if e.get("source_section")}
    synthetic = rec.get("verification_status") == "synthetic_test_only"
    for f in CONTENT_FIELDS:
        val = rec.get(f)
        st = status.get(f)
        if st is None:
            errs.append(f"{f}: missing field_status entry")
            continue
        if val is None:
            if st not in ("not_retrieved", "not_in_source"):
                errs.append(f"{f}: value is null but field_status is '{st}'")
        else:
            if st not in ("present", "partial", "derived"):
                errs.append(f"{f}: has a value but field_status is '{st}'")
            if not synthetic and f not in evidence_fields:
                errs.append(f"{f}: has a value but no evidence entry with source_section")
            for item in val:
                if NEGATIVE_CLAIM.match(item):
                    errs.append(f"{f}: negative/empty claim '{item[:40]}' - use null + field_status instead")
    if not synthetic:
        if not rec.get("source_document_id"):
            errs.append("non-synthetic record needs source_document_id")
        has_content = any(rec.get(f) is not None for f in CONTENT_FIELDS)
        if not rec.get("evidence") and (has_content or rec.get("verification_status") != "needs_review"):
            errs.append("non-synthetic record needs evidence entries")
        rid = rec.get("record_id", "")
        if rec.get("source_document_id") and not rid.endswith(rec["source_document_id"]):
            errs.append("record_id must end with source_document_id")
    return errs


def validate_record(rec: dict[str, Any]) -> list[str]:
    errs = schema_errors(rec)
    if not errs:
        errs += semantic_errors(rec)
    return errs


def load_jsonl(path: str | Path) -> list[dict[str, Any]]:
    out = []
    with open(path, encoding="utf-8") as fh:
        for n, line in enumerate(fh, 1):
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            try:
                out.append(json.loads(line))
            except json.JSONDecodeError as exc:
                out.append({"__invalid_json__": True, "__line__": n, "__error__": str(exc)})
    return out


def validate_many(records: Iterable[dict[str, Any]]) -> dict[int, list[str]]:
    bad: dict[int, list[str]] = {}
    for i, r in enumerate(records):
        if r.get("__invalid_json__"):
            bad[i] = [f"line {r['__line__']}: invalid JSON ({r['__error__']})"]
            continue
        e = validate_record(r)
        if e:
            bad[i] = e
    return bad
