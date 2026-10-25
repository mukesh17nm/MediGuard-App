"""Duplicate, collision, look-alike and outdated/conflict detection. Nothing here picks a winner silently."""
from __future__ import annotations

import hashlib
import json
from collections import defaultdict
from typing import Any

from .normalize import ingredient_key, name_similarity, normalize_strength, normalize_text
from .schema import CONTENT_FIELDS

LOOKALIKE_THRESHOLD = 0.70  # heuristic only; character similarity misses pairs like tramadol/trazodone


def content_hash(rec: dict[str, Any]) -> str:
    """Hash of clinically meaningful content only (not retrieval date or record_version)."""
    keys = ["generic_name", "active_ingredients", "strengths", "dosage_forms", "route", *CONTENT_FIELDS,
            "source_document_id", "source_version", "source_updated_at"]
    payload = {k: rec.get(k) for k in keys}
    return hashlib.sha256(json.dumps(payload, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


def record_ingredient_key(rec: dict[str, Any]) -> str:
    return ingredient_key(rec.get("active_ingredients") or [rec.get("generic_name", "")])


def find_exact_duplicates(records: list[dict[str, Any]]) -> list[tuple[int, int, str]]:
    """(index_a, index_b, reason) for same record_id or same (source, document id) or identical content."""
    seen_id, seen_doc, seen_hash = {}, {}, {}
    out = []
    for i, r in enumerate(records):
        rid = r.get("record_id")
        doc = (r.get("source_name"), r.get("source_document_id")) if r.get("source_document_id") else None
        h = content_hash(r)
        for table, key, why in ((seen_id, rid, "same record_id"), (seen_doc, doc, "same source document"),
                                (seen_hash, h, "identical content")):
            if key is None:
                continue
            if key in table:
                out.append((table[key], i, why))
            else:
                table[key] = i
    return out


def find_brand_generic_collisions(records: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Brand name equal to another record's generic/ingredient, or one brand mapped to different ingredient sets."""
    findings = []
    brand_map: dict[str, set[str]] = defaultdict(set)
    generic_keys = {record_ingredient_key(r): r.get("record_id") for r in records}
    for r in records:
        rk = record_ingredient_key(r)
        for b in r.get("brand_names") or []:
            nb = normalize_text(b)
            brand_map[nb].add(rk)
            for gk, gid in generic_keys.items():
                if gk and nb == normalize_text(gk) and gk != rk:
                    findings.append({"type": "brand_equals_other_generic", "brand": b, "record_id": r["record_id"],
                                     "other_record_id": gid})
    for b, keys in brand_map.items():
        if len(keys) > 1:
            findings.append({"type": "brand_maps_to_multiple_ingredient_sets", "brand": b, "ingredient_keys": sorted(keys)})
    return findings


def find_lookalikes(records: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Different ingredient sets whose names are similar. Informational: never merge, and warn in chat."""
    keys = sorted({record_ingredient_key(r) for r in records})
    out = []
    for i, a in enumerate(keys):
        for b in keys[i + 1:]:
            if a != b and name_similarity(a, b) >= LOOKALIKE_THRESHOLD:
                out.append({"type": "lookalike_names", "a": a, "b": b, "similarity": round(name_similarity(a, b), 3)})
    return out


def find_conflicts(records: list[dict[str, Any]], existing: dict[str, dict[str, Any]] | None = None) -> list[dict[str, Any]]:
    """Flag, never resolve:
    - same source document seen with different version/date (one of them is outdated)
    - same ingredient+form+strength from different documents whose content disagrees (needs human review)
    """
    existing = existing or {}
    out: list[dict[str, Any]] = []
    for r in records:
        old = existing.get(r["record_id"])
        if old and old.get("content_hash") != content_hash(r):
            nv, ov = str(r.get("source_version") or ""), str(old.get("source_version") or "")
            nd, od = r.get("source_updated_at") or "", old.get("source_updated_at") or ""
            if nd and od and nd < od:
                out.append({"type": "incoming_is_older_than_stored", "record_id": r["record_id"], "incoming": nd, "stored": od})
            elif nd == od and nv == ov:
                out.append({"type": "content_changed_without_new_source_version", "record_id": r["record_id"]})
            else:
                out.append({"type": "source_updated", "record_id": r["record_id"], "from": ov or od, "to": nv or nd})
    groups: dict[tuple, list[dict[str, Any]]] = defaultdict(list)
    for r in records:
        sig = (record_ingredient_key(r), tuple(sorted(normalize_text(x) for x in (r.get("dosage_forms") or []))),
               tuple(sorted(normalize_strength(x) for x in (r.get("strengths") or []))))
        groups[sig].append(r)
    for sig, rs in groups.items():
        docs = {r.get("source_document_id") for r in rs}
        if len(docs) > 1:
            for f in CONTENT_FIELDS:
                vals = {json.dumps(r.get(f), sort_keys=True) for r in rs if r.get(f) is not None}
                if len(vals) > 1:
                    out.append({"type": "multi_source_disagreement", "ingredient_key": sig[0], "field": f,
                                "record_ids": [r["record_id"] for r in rs]})
    return out
