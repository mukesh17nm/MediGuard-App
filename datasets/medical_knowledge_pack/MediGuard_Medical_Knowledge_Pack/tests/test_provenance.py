import re

from mgkp.schema import CONTENT_FIELDS, validate_record


def test_every_valued_field_has_evidence_section(records):
    for r in records:
        have = {e["field"] for e in r["evidence"]}
        for f in CONTENT_FIELDS:
            if r[f] is not None:
                assert f in have, f"{r['record_id']}:{f} lacks evidence"


def test_non_synthetic_records_have_traceable_provenance(records):
    for r in records:
        assert r["verification_status"] != "synthetic_test_only"
        assert r["source_url"].startswith("https://")
        assert r["source_document_id"] and r["record_id"].endswith(r["source_document_id"])
        assert r["source_document_id"] in r["source_url"]
        assert r["citation_url"].endswith(r["source_document_id"])
        assert re.match(r"\d{4}-\d{2}-\d{2}", r["retrieved_at"])
        assert r["license_or_usage_notes"]


def test_missing_evidence_is_caught(rec):
    rec["evidence"] = [e for e in rec["evidence"] if e["field"] != "therapeutic_uses"]
    assert any("no evidence" in e for e in validate_record(rec))


def test_record_id_must_match_document_id(rec):
    rec["record_id"] = "mgkp:dailymed:wrong-id"
    assert any("record_id" in e for e in validate_record(rec))


def test_truncated_reads_are_flagged_not_hidden(records):
    for r in records:
        if any(s == "not_retrieved" for s in r["field_status"].values()):
            assert any("truncated" in f for f in r["review_flags"]), r["record_id"]


def test_chunks_carry_citation_metadata(chunks):
    for c in chunks:
        m = c["metadata"]
        assert m["citation_url"].startswith("https://") and m["source_document_id"] and m["retrieved_at"]
        assert "Label section(s):" in c["text"]
