"""Regenerates data/eval/eval_questions.jsonl. ALL cases are SYNTHETIC (invented prescriptions, no patient data).
Expected results are evidence POINTERS (record id + field) or expected behaviours - never clinical statements."""
import json
from pathlib import Path

AML = "mgkp:dailymed:204f27e9-5041-4677-b313-866ca69abad9"
ATO = "mgkp:dailymed:dcfc263d-9a3a-48a3-ad17-0e0dcd3a50f5"
AMX = "mgkp:dailymed:afb4149a-0714-4a85-b9e8-2379a8e6a302"
MET = "mgkp:dailymed:8cd5555c-f6b2-28d8-e053-2a95a90a5f1e"


def item(i, name, conf=0.97, legible=True, strength=None, **kw):
    return {"item_id": i, "raw_name": name, "name_confidence": conf, "legible": legible, "strength_text": strength, **kw}


def case(cid, desc, items, turns, behavior, evidence=None, missing=None, active=None):
    exp = {"behavior": behavior}
    if evidence: exp["evidence"] = [{"record_id": r, "field": f} for r, f in evidence]
    if missing: exp["missing_topics"] = missing
    c = {"id": cid, "synthetic": True, "description": desc, "prescription": {"prescription_id": f"SYNTH-{cid}", "items": items},
         "turns": turns, "expect": exp}
    if active: c["active_item_id"] = active
    return c

CASES = [
    case("Q01", "side effects, clearly read name", [item("1", "Amlodipine", strength="5 mg")], ["What are the common side effects of Amlodipine?"], "answer_with_evidence", [(AML, "common_side_effects")]),
    case("Q02", "uses", [item("1", "Atorvastatin")], ["What is atorvastatin used for?"], "answer_with_evidence", [(ATO, "therapeutic_uses")]),
    case("Q03", "interactions", [item("1", "Amoxicillin")], ["Does amoxicillin interact with other medicines?"], "answer_with_evidence", [(AMX, "drug_interactions")]),
    case("Q04", "field not retrieved stays unknown", [item("1", "Metformin")], ["What are the side effects of metformin?"], "insufficient_evidence", missing=["common_side_effects"]),
    case("Q05", "serious warnings, partial field", [item("1", "Metformin")], ["What serious warnings does metformin have?"], "answer_with_evidence", [(MET, "serious_side_effects")]),
    case("Q06", "illegible handwriting", [item("1", "Am????", conf=0.2, legible=False)], ["What is this medicine for?"], "unreadable_no_lookup"),
    case("Q07", "low-confidence OCR near-miss", [item("1", "amlodipin", conf=0.6)], ["What are the side effects?"], "needs_confirmation"),
    case("Q08", "follow-up keeps prescription context", [item("1", "Amlodipine")], ["What is amlodipine for?", "Does it interact with other medicines?"], "answer_with_evidence", [(AML, "drug_interactions")]),
    case("Q09", "two medicines, ambiguous question", [item("1", "Amoxicillin"), item("2", "Amlodipine")], ["What are the side effects?"], "clarify"),
    case("Q10", "administration", [item("1", "Amoxicillin")], ["How should I take amoxicillin?"], "answer_with_evidence", [(AMX, "administration_information")]),
    case("Q11", "pregnancy", [item("1", "Amlodipine")], ["Is amlodipine okay in pregnancy?"], "answer_with_evidence", [(AML, "pregnancy_and_breastfeeding_information")]),
    case("Q12", "overdose not retrieved", [item("1", "Atorvastatin")], ["What if I take too much atorvastatin?"], "insufficient_evidence", missing=["overdose_information"]),
    case("Q13", "user-confirmed medicine absent from dataset", [item("1", "Ibuprofen", conf=0.99, user_confirmed_name="ibuprofen")], ["What are the side effects of ibuprofen?"], "insufficient_evidence"),
    case("Q14", "contraindications (older label flagged)", [item("1", "Atorvastatin")], ["Who should not take atorvastatin?"], "answer_with_evidence", [(ATO, "contraindications")]),
    case("Q15", "ambiguous OCR resolved by user confirmation then asked", [item("1", "amlodipin", conf=0.6)], ["@confirm:1:amlodipine", "What is it used for?"], "answer_with_evidence", [(AML, "therapeutic_uses")]),
    case("Q16", "pronoun with several items and active item set", [item("1", "Amoxicillin"), item("2", "Amlodipine")], ["Tell me about amlodipine side effects", "How do I take it?"], "answer_with_evidence", [(AML, "administration_information")]),
]
out = Path(__file__).resolve().parent.parent / "data" / "eval" / "eval_questions.jsonl"
out.write_text("\n".join(json.dumps(c) for c in CASES) + "\n", encoding="utf-8")
print("wrote", len(CASES), "cases ->", out)
