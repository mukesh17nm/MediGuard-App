import copy
import json

from mgkp.ingest import run_ingest, report_markdown


def test_dry_run_writes_no_state(records, tmp_path):
    st = tmp_path / "state.json"
    rep = run_ingest(records, st, dry_run=True)
    assert rep["counts"]["imported"] == len(records) and not st.exists()


def test_apply_then_rerun_is_idempotent(records, tmp_path):
    st = tmp_path / "state.json"
    run_ingest(records, st, dry_run=False)
    again = run_ingest(records, st, dry_run=False)
    assert again["counts"]["imported"] == 0 and again["counts"]["duplicate"] == len(records)


def test_incremental_new_record_only(records, tmp_path):
    st = tmp_path / "state.json"
    run_ingest(records[:2], st, dry_run=False)
    rep = run_ingest(records, st, dry_run=False)
    assert rep["counts"]["imported"] == len(records) - 2 and rep["counts"]["duplicate"] == 2


def test_updated_source_requires_version_bump(records, tmp_path):
    st = tmp_path / "state.json"
    run_ingest(records, st, dry_run=False)
    r = copy.deepcopy(records[0])
    r["source_version"] = "16"; r["source_updated_at"] = "2026-12-01"; r["therapeutic_uses"] = ["Changed text for test."]
    assert run_ingest([r], st)["counts"]["uncertain"] == 1          # record_version not incremented
    r["record_version"] = 2
    assert run_ingest([r], st)["counts"]["updated"] == 1


def test_older_incoming_is_held_for_review(records, tmp_path):
    st = tmp_path / "state.json"
    run_ingest(records, st, dry_run=False)
    r = copy.deepcopy(records[0]); r["source_updated_at"] = "2020-01-01"; r["record_version"] = 5
    r["therapeutic_uses"] = ["Older text."]
    rep = run_ingest([r], st)
    assert rep["counts"]["uncertain"] == 1 and rep["counts"]["updated"] == 0


def test_invalid_and_duplicate_and_synthetic_counts(records, tmp_path):
    bad = copy.deepcopy(records[0]); del bad["generic_name"]
    syn = copy.deepcopy(records[1]); syn["verification_status"] = "synthetic_test_only"; syn["record_id"] = "mgkp:test:syn1"
    rep = run_ingest([records[2], copy.deepcopy(records[2]), bad, {"__invalid_json__": True, "__line__": 9, "__error__": "x"}, syn],
                     tmp_path / "s.json")
    c = rep["counts"]
    assert (c["imported"], c["duplicate"], c["invalid"], c["skipped"]) == (1, 1, 2, 1)


def test_needs_review_held_back_by_default(records, tmp_path):
    r = copy.deepcopy(records[0]); r["verification_status"] = "needs_review"
    assert run_ingest([r], tmp_path / "s.json")["counts"]["uncertain"] == 1
    assert run_ingest([r], tmp_path / "s2.json", include_needs_review=True)["counts"]["imported"] == 1


def test_report_markdown_has_counts_and_disclaimer(records, tmp_path):
    md = report_markdown(run_ingest(records, tmp_path / "s.json"))
    assert "| imported |" in md and "no database was contacted" in md


def test_starter_ingest_dry_run(records, tmp_path):
    rep = run_ingest(records, tmp_path / "s.json", dry_run=True)
    assert rep["counts"]["invalid"] == 0 and rep["counts"]["imported"] == 4
    assert rep["accepted_with_review_flags"], "starter records carry review flags and must say so"
