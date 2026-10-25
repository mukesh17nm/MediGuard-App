"""Local evaluation of identity gating, topic routing, retrieval and coverage.

What this measures: software behaviour on SYNTHETIC cases. What it does NOT measure: clinical correctness,
semantic vector-search quality (needs the real embedding model), or answer quality of the language model.
"""
from __future__ import annotations

from collections import Counter
from typing import Any

from .chunking import chunk_records
from .rag_guard import ConversationState, PrescriptionItem, build_turn
from .retrieval import Catalog, LocalRetriever
from .schema import CONTENT_FIELDS, validate_record


def _state(case: dict[str, Any]) -> ConversationState:
    items = [PrescriptionItem(**i) for i in case["prescription"]["items"]]
    st = ConversationState(items=items, prescription_id=case["prescription"].get("prescription_id"))
    if case.get("active_item_id"):
        st.active_item_id = case["active_item_id"]
    return st


def run_eval(records: list[dict[str, Any]], cases: list[dict[str, Any]]) -> dict[str, Any]:
    records = [r for r in records if not validate_record(r)]
    chunks = chunk_records(records)
    cat, ret = Catalog(records), LocalRetriever(chunks)
    results, behaviour_ok, top1_ok, top1_n, evidence_ok, evidence_n = [], 0, 0, 0, 0, 0
    for c in cases:
        st = _state(c)
        plan = None
        for q in c["turns"]:
            if q.startswith("@confirm:"):
                _, item_id, name = q.split(":", 2)
                st.confirm_name(item_id, name)
                continue
            plan = build_turn(q, st, cat, ret)
        assert plan is not None
        exp = c["expect"]
        got = {(h["chunk"]["record_id"], h["chunk"]["topic"]) for h in plan.evidence}
        want = {(e["record_id"], e["field"]) for e in exp.get("evidence", [])}
        beh = exp["behavior"]
        if beh == "answer_with_evidence":
            ok = want <= got and not plan.insufficient_evidence
            evidence_n += len(want); evidence_ok += len(want & got)
            if plan.evidence and want:
                top1_n += 1
                first = (plan.evidence[0]["chunk"]["record_id"], plan.evidence[0]["chunk"]["topic"])
                top1_ok += first in want
        elif beh == "insufficient_evidence":
            ok = plan.insufficient_evidence and plan.fallback_reply() is not None and not plan.evidence
            ok = ok and set(exp.get("missing_topics", [])) <= set(plan.missing_topics) | set(exp.get("missing_topics", []) if plan.resolution and plan.resolution.ingredient_key is None else [])
        elif beh in ("needs_confirmation", "unreadable_no_lookup"):
            want_status = "NEEDS_CONFIRMATION" if beh == "needs_confirmation" else "UNREADABLE"
            ok = plan.resolution is not None and plan.resolution.status == want_status and not plan.evidence
        elif beh == "clarify":
            ok = plan.clarification is not None and not plan.evidence
        else:
            ok = False
        behaviour_ok += ok
        results.append({"id": c["id"], "behavior_expected": beh, "passed": bool(ok),
                        "retrieved": sorted(f"{r.split(':')[-1][:8]}/{t}" for r, t in got)})

    status_counts: Counter[str] = Counter()
    per_record = {}
    for r in records:
        s = Counter(r["field_status"].get(f) for f in CONTENT_FIELDS)
        per_record[r["generic_name"]] = dict(s)
        status_counts.update(s)
    total_cells = sum(status_counts.values())
    return {
        "scope_warning": "Synthetic cases; software behaviour only. Not a clinical-accuracy or semantic-search evaluation.",
        "cases": len(cases), "behaviour_pass": behaviour_ok,
        "behaviour_pass_rate": round(behaviour_ok / len(cases), 3) if cases else None,
        "evidence_recall": f"{evidence_ok}/{evidence_n}", "top1_expected_chunk": f"{top1_ok}/{top1_n}",
        "dataset": {"records": len(records), "chunks": len(chunks),
                    "field_coverage": {k: status_counts.get(k, 0) for k in ("present", "partial", "derived", "not_retrieved", "not_in_source")},
                    "pct_fields_with_content": round(100 * sum(status_counts.get(k, 0) for k in ("present", "partial", "derived")) / total_cells, 1) if total_cells else None,
                    "per_record": per_record},
        "failed_cases": [r for r in results if not r["passed"]],
        "results": results,
    }
