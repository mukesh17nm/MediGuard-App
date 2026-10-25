import pytest

from mgkp.rag_guard import (ConversationState, PrescriptionItem, build_turn, check_answer, resolve_identity)
from mgkp.retrieval import Catalog, LocalRetriever


@pytest.fixture(scope="module")
def env(records, chunks):
    return Catalog(records), LocalRetriever(chunks)


def state(*items):
    return ConversationState(items=list(items))


def test_unreadable_name_blocks_lookup_and_asks_for_confirmation(env):
    cat, ret = env
    st = state(PrescriptionItem("1", "Am????", 0.2, legible=False))
    plan = build_turn("What is this medicine for?", st, cat, ret)
    assert plan.resolution.status == "UNREADABLE" and plan.evidence == []
    assert "can't read" in plan.fallback_reply() and "pharmacist" in plan.fallback_reply()
    assert "(none retrieved)" in plan.user_block


def test_low_confidence_ocr_is_not_confirmed_and_not_looked_up(env):
    cat, ret = env
    st = state(PrescriptionItem("1", "amlodipin", 0.6))
    plan = build_turn("What are the side effects?", st, cat, ret)
    assert plan.resolution.status == "NEEDS_CONFIRMATION" and plan.evidence == []
    assert "not certain" in plan.fallback_reply()


def test_high_confidence_exact_ocr_allowed_but_labelled_ocr(env):
    cat, ret = env
    r = resolve_identity(PrescriptionItem("1", "Amlodipine", 0.97), cat)
    assert r.status == "OCR_HIGH_CONFIDENCE" and r.status != "CONFIRMED"


def test_high_confidence_but_non_exact_still_needs_confirmation(env):
    cat, _ = env
    assert resolve_identity(PrescriptionItem("1", "Amlodipne", 0.99), cat).status == "NEEDS_CONFIRMATION"


def test_only_user_confirmation_gives_confirmed(env):
    cat, _ = env
    r = resolve_identity(PrescriptionItem("1", "amlodipin", 0.6, user_confirmed_name="amlodipine"), cat)
    assert r.status == "CONFIRMED" and r.ingredient_key == "amlodipine"


def test_context_retained_across_followups(env):
    cat, ret = env
    st = state(PrescriptionItem("1", "Amoxicillin", 0.98, strength_text="500 mg"),
               PrescriptionItem("2", "Amlodipine", 0.98))
    build_turn("Tell me about amlodipine side effects", st, cat, ret)
    p2 = build_turn("How do I take it?", st, cat, ret)
    assert p2.target.item_id == "2" and st.active_item_id == "2"
    assert {h["chunk"]["ingredient_key"] for h in p2.evidence} == {"amlodipine"}
    assert len(st.turns) == 2 and "FROM THE PRESCRIPTION" in p2.user_block


def test_ambiguous_question_with_two_medicines_asks_which(env):
    cat, ret = env
    st = state(PrescriptionItem("1", "Amoxicillin", 0.98), PrescriptionItem("2", "Amlodipine", 0.98))
    plan = build_turn("What are the side effects?", st, cat, ret)
    assert plan.clarification and plan.evidence == []


def test_prescription_text_and_references_are_separated(env):
    cat, ret = env
    st = state(PrescriptionItem("1", "Amlodipine", 0.98, strength_text="5 mg", dose_text=None))
    blk = build_turn("What is it used for?", st, cat, ret).user_block
    assert blk.index("FROM THE PRESCRIPTION") < blk.index("FROM MEDICAL REFERENCES") < blk.index("USER QUESTION")
    assert "dose (as read from the prescription): NOT READ - needs confirmation" in blk


def test_missing_field_is_reported_not_available_never_none(env):
    cat, ret = env
    st = state(PrescriptionItem("1", "Metformin", 0.98))
    plan = build_turn("What are the side effects?", st, cat, ret)
    assert "NOT AVAILABLE in reference data: common_side_effects" in plan.user_block
    assert plan.insufficient_evidence and "does not cover" in plan.fallback_reply()


def test_confirmed_but_unknown_medicine_gets_no_invented_info(env):
    cat, ret = env
    st = state(PrescriptionItem("1", "Ibuprofen", 0.99, user_confirmed_name="ibuprofen"))
    plan = build_turn("Side effects?", st, cat, ret)
    assert plan.evidence == [] and "not in my reference dataset" in plan.fallback_reply()


# ---- answer checker -------------------------------------------------------------------------------------------
def plan_for(env, st, q):
    cat, ret = env
    return build_turn(q, st, cat, ret), cat


def test_checker_blocks_uncertain_ocr_name_stated_as_fact(env):
    st = state(PrescriptionItem("1", "amlodipin", 0.6))
    plan, cat = plan_for(env, st, "What is this for?")
    bad = "You are taking amlodipin, which treats blood pressure. Ask your pharmacist if unsure."
    assert "uncertain_ocr_name_stated_as_fact" in check_answer(bad, plan, st, cat)
    good = "The name looks like \"amlodipin\" but I can't be sure. Please confirm with your pharmacist."
    assert "uncertain_ocr_name_stated_as_fact" not in check_answer(good, plan, st, cat)


def test_checker_blocks_unreadable_name_being_filled_in_with_a_medicine(env):
    st = state(PrescriptionItem("1", "Am????", 0.2, legible=False))
    plan, cat = plan_for(env, st, "What is this?")
    assert "unsupported_medicine_named" in check_answer("This is Amlodipine. Ask your doctor.", plan, st, cat)


def test_checker_flags_invented_dose_directive_absence_and_missing_citation(env):
    st = state(PrescriptionItem("1", "Amlodipine", 0.98, strength_text="5 mg"))
    plan, cat = plan_for(env, st, "What are the side effects?")
    v = check_answer("Amlodipine has no side effects. Take 20 mg and stop taking it if you feel odd.", plan, st, cat)
    assert {"unsupported_dose_or_quantity", "directive_medication_change", "absence_claim", "missing_citation",
            "missing_verification_advice"} <= set(v)


def test_checker_accepts_a_compliant_answer(env):
    st = state(PrescriptionItem("1", "Amlodipine", 0.98, strength_text="5 mg"))
    plan, cat = plan_for(env, st, "What are the side effects?")
    ans = ("The prescription appears to say Amlodipine 5 mg (as read from the prescription - please confirm).\n"
           "From the label [1]: swelling, tiredness and nausea were reported.\n"
           "Please verify with your doctor or pharmacist; ask them before changing any medicine.")
    assert check_answer(ans, plan, st, cat) == []


def test_system_prompt_contains_core_safety_rules():
    from mgkp.rag_guard import SYSTEM_PROMPT as P
    for needle in ("Never invent", "NEEDS_CONFIRMATION", "NOT AVAILABLE", "doctor or pharmacist", "[1]"):
        assert needle in P
