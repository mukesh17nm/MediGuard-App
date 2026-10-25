import pytest

from mgkp.schema import CONTENT_FIELDS, validate_record


def test_not_retrieved_fields_are_null_and_never_empty_or_none_text(records):
    for r in records:
        for f in CONTENT_FIELDS:
            if r["field_status"][f] in ("not_retrieved", "not_in_source"):
                assert r[f] is None


def test_negative_claims_rejected(rec):
    rec["common_side_effects"] = ["None"]
    rec["field_status"]["common_side_effects"] = "present"
    rec["evidence"].append({"field": "common_side_effects", "source_section": "6"})
    assert any("negative" in e for e in validate_record(rec))


def test_null_with_present_status_is_rejected(rec):
    rec["therapeutic_uses"] = None
    assert any("null but field_status" in e for e in validate_record(rec))


def test_no_chunk_is_created_for_unknown_fields(records, chunks):
    metformin = next(r for r in records if r["generic_name"].startswith("metformin"))
    topics = {c["topic"] for c in chunks if c["record_id"] == metformin["record_id"]}
    assert "common_side_effects" not in topics and metformin["common_side_effects"] is None


def test_no_chunk_text_asserts_absence(chunks):
    import re
    pat = re.compile(r"\b(no side effects|no known|no interactions|none reported|has no)\b", re.I)
    assert not [c["chunk_key"] for c in chunks if pat.search(c["text"])]


def test_partial_chunks_say_they_are_partial(records, chunks):
    for c in chunks:
        if c["field_status"] == "partial":
            assert "PARTIAL" in c["text"]
