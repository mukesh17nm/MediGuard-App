import copy
import json

from mgkp.schema import CONTENT_FIELDS, schema_errors, validate_many, validate_record


def test_all_starter_records_valid(records):
    assert records, "starter dataset is empty"
    assert validate_many(records) == {}


def test_required_field_missing_is_rejected(rec):
    del rec["source_url"]
    assert any("source_url" in e for e in schema_errors(rec))


def test_unknown_property_rejected(rec):
    rec["made_up_field"] = 1
    assert schema_errors(rec)


def test_bad_enum_and_url(rec):
    rec["verification_status"] = "verified_by_ai"
    rec["source_url"] = "http://insecure.example"
    errs = schema_errors(rec)
    assert len(errs) >= 2


def test_empty_list_is_not_allowed_use_null(rec):
    rec["common_side_effects"] = []
    assert schema_errors(rec)


def test_schema_file_is_valid_json(root):
    json.loads((root / "schema" / "medical_record.schema.json").read_text(encoding="utf-8"))


def test_clinician_reviewed_never_claimed_in_starter(records):
    assert all(r["verification_status"] != "clinician_reviewed" for r in records)
