import json

import pytest

from mgkp.evaluation import run_eval
from mgkp.retrieval import Catalog, LocalRetriever, detect_topics
from mgkp.schema import load_jsonl


@pytest.fixture(scope="module")
def ret(chunks):
    return LocalRetriever(chunks)


@pytest.mark.parametrize("q,topic", [
    ("What are the side effects?", "common_side_effects"),
    ("Is it safe in pregnancy?", "pregnancy_and_breastfeeding_information"),
    ("Can I take it with food?", "administration_information"),
    ("Does it interact with other drugs?", "drug_interactions"),
    ("What is it used for?", "therapeutic_uses"),
    ("Who should not take this?", "contraindications"),
])
def test_topic_detection(q, topic):
    assert topic in detect_topics(q)


def test_named_drug_query_hits_the_right_record_first(ret, records):
    aml = next(r for r in records if r["generic_name"].startswith("amlodipine"))["record_id"]
    hit = ret.search("amlodipine side effects swelling fatigue", topics=["common_side_effects"], k=1)[0]
    assert hit["chunk"]["record_id"] == aml


def test_identity_filter_prevents_cross_drug_leakage(ret):
    hits = ret.search("side effects", ingredient_keys={"amoxicillin"}, k=20, min_score=0)
    assert hits and {h["chunk"]["ingredient_key"] for h in hits} == {"amoxicillin"}


def test_filter_on_unknown_ingredient_returns_nothing(ret):
    assert ret.search("side effects", ingredient_keys={"ibuprofen"}, min_score=0) == []


def test_catalog_exact_vs_near(records):
    cat = Catalog(records)
    assert cat.exact("Amlodipine Besylate") == "amlodipine"
    assert cat.exact("amlodipin") is None and "amlodipine" in cat.near("amlodipin")


def test_eval_set_is_synthetic_and_runs(root, records):
    cases = load_jsonl(root / "data" / "eval" / "eval_questions.jsonl")
    assert cases and all(c["synthetic"] is True for c in cases)
    rep = run_eval(records, cases)
    assert rep["failed_cases"] == [], rep["failed_cases"]
    assert "Not a clinical" in rep["scope_warning"]


def test_eval_expected_answers_contain_no_clinical_text(root):
    for c in load_jsonl(root / "data" / "eval" / "eval_questions.jsonl"):
        assert set(c["expect"]) <= {"behavior", "evidence", "missing_topics"}
