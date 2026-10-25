"""Local, credential-free ingestion pipeline: validate -> dedupe -> conflict-check -> report -> (optionally) record state.

The state file only records what was accepted locally. Supabase writes are a separate, explicit step
(see supabase_adapter.py) and never delete anything.
"""
from __future__ import annotations

import json
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from .dedupe import (content_hash, find_brand_generic_collisions, find_conflicts, find_exact_duplicates,
                     find_lookalikes, record_ingredient_key)
from .schema import validate_record


def _now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def load_state(path: Path) -> dict[str, Any]:
    if path.exists():
        return json.loads(path.read_text(encoding="utf-8"))
    return {"records": {}}


def run_ingest(records: list[dict[str, Any]], state_path: str | Path, *, dry_run: bool = True,
               include_needs_review: bool = False, include_synthetic: bool = False) -> dict[str, Any]:
    state_path = Path(state_path)
    state = load_state(state_path)
    stored = state["records"]

    outcome: dict[int, tuple[str, str]] = {}  # index -> (status, reason)
    valid_idx: list[int] = []
    for i, r in enumerate(records):
        if r.get("__invalid_json__"):
            outcome[i] = ("invalid", f"line {r['__line__']}: invalid JSON")
            continue
        errs = validate_record(r)
        if errs:
            outcome[i] = ("invalid", "; ".join(errs[:6]))
            continue
        if r["verification_status"] == "synthetic_test_only" and not include_synthetic:
            outcome[i] = ("skipped", "synthetic_test_only record (use --include-synthetic for tests)")
            continue
        valid_idx.append(i)

    good = [records[i] for i in valid_idx]
    dup_pairs = find_exact_duplicates(good)
    dup_second = {valid_idx[b]: f"{why} as {good[a]['record_id']}" for a, b, why in dup_pairs}
    for i, why in dup_second.items():
        outcome[i] = ("duplicate", why)

    candidates = [records[i] for i in valid_idx if i not in dup_second]
    conflicts = find_conflicts(candidates, stored)
    conflict_by_id: dict[str, list[dict[str, Any]]] = {}
    for c in conflicts:
        for rid in ([c["record_id"]] if "record_id" in c else c.get("record_ids", [])):
            conflict_by_id.setdefault(rid, []).append(c)

    for i in valid_idx:
        if i in dup_second:
            continue
        r = records[i]
        rid = r["record_id"]
        h = content_hash(r)
        old = stored.get(rid)
        if r["verification_status"] == "needs_review" and not include_needs_review:
            outcome[i] = ("uncertain", "verification_status=needs_review (held back)")
        elif old and old["content_hash"] == h:
            outcome[i] = ("duplicate", "already ingested with identical content")
        elif old:
            kinds = {c["type"] for c in conflict_by_id.get(rid, [])}
            if "incoming_is_older_than_stored" in kinds:
                outcome[i] = ("uncertain", "incoming source version is OLDER than stored; flagged for review")
            elif "content_changed_without_new_source_version" in kinds:
                outcome[i] = ("uncertain", "content changed but source version/date did not; flagged for review")
            elif r["record_version"] <= old.get("record_version", 0):
                outcome[i] = ("uncertain", "source changed but record_version was not incremented")
            else:
                outcome[i] = ("updated", f"newer source or content (record_version {old.get('record_version')} -> {r['record_version']})")
        elif any(c["type"] == "multi_source_disagreement" for c in conflict_by_id.get(rid, [])):
            outcome[i] = ("uncertain", "disagrees with another source for the same ingredient/form/strength")
        else:
            outcome[i] = ("imported", "new record")

    counts = {k: 0 for k in ("imported", "updated", "duplicate", "invalid", "uncertain", "skipped")}
    for st, _ in outcome.values():
        counts[st] += 1
    flagged = [records[i]["record_id"] for i, (st, _) in outcome.items()
               if st in ("imported", "updated") and records[i].get("review_flags")]

    accepted = [records[i] for i, (st, _) in outcome.items() if st in ("imported", "updated")]
    report = {
        "generated_at": _now(), "dry_run": dry_run, "total_input": len(records), "counts": counts,
        "accepted_with_review_flags": flagged,
        "details": [{"index": i, "record_id": records[i].get("record_id"), "status": st, "reason": why}
                    for i, (st, why) in sorted(outcome.items())],
        "brand_generic_collisions": find_brand_generic_collisions(good),
        "lookalike_names": find_lookalikes(good),
        "conflicts": conflicts,
        "notes": ["Counts describe LOCAL validation/acceptance only; no database was contacted."],
    }
    if not dry_run:
        for r in accepted:
            stored[r["record_id"]] = {
                "content_hash": content_hash(r), "record_version": r["record_version"],
                "source_version": r.get("source_version"), "source_updated_at": r.get("source_updated_at"),
                "ingredient_key": record_ingredient_key(r), "accepted_at": _now(),
            }
        state_path.parent.mkdir(parents=True, exist_ok=True)
        state_path.write_text(json.dumps(state, indent=2, sort_keys=True), encoding="utf-8")
    report["accepted_records"] = [r["record_id"] for r in accepted]
    return report


def report_markdown(rep: dict[str, Any]) -> str:
    c = rep["counts"]
    lines = [
        "# Ingestion report", "",
        f"- Generated: {rep['generated_at']}", f"- Dry run: {rep['dry_run']}", f"- Input records: {rep['total_input']}", "",
        "| imported | updated | duplicate | invalid | uncertain | skipped |", "|---|---|---|---|---|---|",
        f"| {c['imported']} | {c['updated']} | {c['duplicate']} | {c['invalid']} | {c['uncertain']} | {c['skipped']} |", "",
        "## Per-record outcome", "",
    ]
    for d in rep["details"]:
        lines.append(f"- `{d['record_id']}` - **{d['status']}**: {d['reason']}")
    if rep["accepted_with_review_flags"]:
        lines += ["", "## Accepted but carrying review flags (not clinician reviewed)", ""]
        lines += [f"- `{r}`" for r in rep["accepted_with_review_flags"]]
    for title, key in (("Brand/generic collisions", "brand_generic_collisions"), ("Look-alike name pairs", "lookalike_names"),
                       ("Conflicts / outdated", "conflicts")):
        lines += ["", f"## {title}", ""]
        lines += [f"- {json.dumps(x)}" for x in rep[key]] or ["- none detected"]
    lines += ["", "> " + rep["notes"][0], ""]
    return "\n".join(lines)
