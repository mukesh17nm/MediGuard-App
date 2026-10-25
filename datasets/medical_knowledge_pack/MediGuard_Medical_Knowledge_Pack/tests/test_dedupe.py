import copy

from mgkp.dedupe import (content_hash, find_brand_generic_collisions, find_conflicts, find_exact_duplicates,
                         find_lookalikes, record_ingredient_key)
from mgkp.normalize import ingredient_key


def test_ingredient_key_strips_trailing_salts_only():
    assert ingredient_key("amlodipine besylate") == "amlodipine"
    assert ingredient_key(["amlodipine and benazepril hydrochloride"]) == "amlodipine+benazepril"
    assert ingredient_key("sodium bicarbonate") != ingredient_key("potassium bicarbonate")


def test_combination_never_equals_single_ingredient():
    assert ingredient_key("amlodipine") != ingredient_key("amlodipine and olmesartan medoxomil")


def test_exact_duplicate_detected(records):
    dup = copy.deepcopy(records[0])
    assert find_exact_duplicates([records[0], dup])


def test_brand_equals_other_generic(records):
    a, b = copy.deepcopy(records[0]), copy.deepcopy(records[1])
    a["brand_names"] = [b["generic_name"].split()[0]]
    f = find_brand_generic_collisions([a, b])
    assert any(x["type"] == "brand_equals_other_generic" for x in f)


def test_one_brand_two_ingredient_sets(records):
    a, b = copy.deepcopy(records[0]), copy.deepcopy(records[1])
    a["brand_names"] = b["brand_names"] = ["SharedBrand"]
    assert any(x["type"] == "brand_maps_to_multiple_ingredient_sets" for x in find_brand_generic_collisions([a, b]))


def test_lookalikes_flagged_not_merged(records):
    a, b = copy.deepcopy(records[0]), copy.deepcopy(records[1])
    a["active_ingredients"], a["generic_name"] = ["hydroxyzine"], "hydroxyzine"
    b["active_ingredients"], b["generic_name"] = ["hydralazine"], "hydralazine"
    assert find_lookalikes([a, b]) and record_ingredient_key(a) != record_ingredient_key(b)


def test_older_incoming_version_is_conflict(records):
    r = records[0]
    old = {r["record_id"]: {"content_hash": "different", "source_version": "99", "source_updated_at": "2030-01-01"}}
    assert any(c["type"] == "incoming_is_older_than_stored" for c in find_conflicts([r], old))


def test_multi_source_disagreement_flagged_for_review(records):
    a = copy.deepcopy(records[2]); b = copy.deepcopy(records[2])
    b["source_document_id"] = "other-doc"; b["record_id"] = "mgkp:dailymed:other-doc"
    b["contraindications"] = ["A different statement"]
    assert any(c["type"] == "multi_source_disagreement" for c in find_conflicts([a, b]))


def test_content_hash_ignores_retrieval_date(records):
    a = copy.deepcopy(records[0]); b = copy.deepcopy(records[0]); b["retrieved_at"] = "2030-01-01"
    assert content_hash(a) == content_hash(b)


def test_starter_dataset_has_no_exact_duplicates(records):
    assert find_exact_duplicates(records) == []
