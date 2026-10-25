"""Prescription-aware RAG guard.

Pipeline per chat turn:
  1. Keep the selected prescription's extracted context in ConversationState across turns.
  2. Resolve which medicine the question is about (named, or 'it/this medicine' -> active item).
  3. Decide identity status per item. Reference retrieval happens ONLY for sufficiently-identified medicines.
  4. Retrieve evidence filtered to that ingredient; keep 'read from prescription' separate from 'from references'.
  5. If evidence is missing, return a deterministic 'insufficient evidence' reply instead of letting the model guess.
  6. After the model answers, check_answer() flags rule violations (heuristic - not a guarantee).

Nothing here is clinical advice. See MEDICAL_SAFETY_LIMITATIONS.md.
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import Any

from .normalize import normalize_text
from .retrieval import Catalog, LocalRetriever, detect_topics

OCR_CONFIDENCE_THRESHOLD = 0.90

SYSTEM_PROMPT = """You are MediGuard Talk, a medication-information assistant. Follow these rules exactly.
1. Use ONLY the text under "FROM MEDICAL REFERENCES" for medical facts, and cite it as [1], [2]... Never add facts from memory.
2. Text under "FROM THE PRESCRIPTION" was read by OCR and may be wrong. Never call a medicine "confirmed" unless its status says CONFIRMED.
   For status NEEDS_CONFIRMATION or UNREADABLE, say you cannot read or confirm it and ask the user to check the original prescription or ask a pharmacist.
3. Never invent or infer a diagnosis, medicine, dose, frequency, duration or treatment plan. Quote doses only as written in the prescription block, labelled "as read from the prescription".
4. Do not tell the user to start, stop, skip, change or double any medicine. Say to ask their doctor or pharmacist.
5. If a topic is marked NOT AVAILABLE, say the reference data does not cover it. Do not say "there are none".
6. If the references mention serious reactions, tell the user to seek urgent medical care if they occur. Do not add signs that are not in the references.
7. Use simple language, short headings and bullet points. End with: please verify with your doctor or pharmacist.
"""

HEDGES = re.compile(r"\b(appears?|seems?|may|might|could|unclear|unsure|not sure|confirm|cannot read|can't read|unreadable|"
                    r"looks like|possibly|probably|as read|please check|verify)\b", re.I)
DIRECTIVE = re.compile(r"\b(stop taking|stop using|discontinue|skip (a |your |the )?dose|increase (your|the) dose|"
                       r"decrease (your|the) dose|double (your|the) dose|you should (take|start|stop)|start taking)\b", re.I)
SAFE_DIRECTIVE_CONTEXT = re.compile(r"\b(ask|consult|talk to|check with|doctor|pharmacist|clinician|prescriber)\b", re.I)
NEGATIVE_ABSENCE = re.compile(r"\b(no (known )?(side effects?|interactions?|contraindications?|warnings?)|"
                              r"has no (side effects?|interactions?)|nothing to worry|completely safe)\b", re.I)
DOSE = re.compile(r"\b\d+(?:\.\d+)?\s?(?:mg|mcg|g|ml|iu)\b", re.I)


@dataclass
class PrescriptionItem:
    item_id: str
    raw_name: str | None
    name_confidence: float = 0.0
    legible: bool = True
    strength_text: str | None = None
    dose_text: str | None = None
    frequency_text: str | None = None
    duration_text: str | None = None
    user_confirmed_name: str | None = None


@dataclass
class IdentityResolution:
    item_id: str
    status: str            # CONFIRMED | OCR_HIGH_CONFIDENCE | NEEDS_CONFIRMATION | UNREADABLE
    ingredient_key: str | None
    reason: str
    display_name: str | None = None

    @property
    def retrieval_allowed(self) -> bool:
        return self.status in ("CONFIRMED", "OCR_HIGH_CONFIDENCE") and self.ingredient_key is not None


def resolve_identity(item: PrescriptionItem, catalog: Catalog, threshold: float = OCR_CONFIDENCE_THRESHOLD) -> IdentityResolution:
    if item.user_confirmed_name:
        key = catalog.exact(item.user_confirmed_name)
        if key:
            return IdentityResolution(item.item_id, "CONFIRMED", key, "confirmed by user", item.user_confirmed_name)
        return IdentityResolution(item.item_id, "CONFIRMED", None,
                                  "confirmed by user but not in the reference dataset", item.user_confirmed_name)
    raw = (item.raw_name or "").strip()
    if not item.legible or not raw or re.search(r"\?{2,}|\[illegible\]|unreadable", raw, re.I):
        return IdentityResolution(item.item_id, "UNREADABLE", None, "name not legible", None)
    key = catalog.exact(raw)
    near = catalog.near(raw)
    if key and item.name_confidence >= threshold and len(set(near) - {key}) == 0:
        return IdentityResolution(item.item_id, "OCR_HIGH_CONFIDENCE", key,
                                  f"OCR confidence {item.name_confidence:.2f} and unambiguous match", raw)
    why = ("OCR confidence below threshold" if key else "no exact match in dataset") if len(near) <= 1 else \
          "name is similar to several medicines (look-alike risk)"
    return IdentityResolution(item.item_id, "NEEDS_CONFIRMATION", None, why, raw)


@dataclass
class ConversationState:
    items: list[PrescriptionItem]
    prescription_id: str | None = None
    active_item_id: str | None = None
    turns: list[dict[str, str]] = field(default_factory=list)

    def item_by_id(self, item_id: str) -> PrescriptionItem | None:
        return next((i for i in self.items if i.item_id == item_id), None)

    def confirm_name(self, item_id: str, name: str) -> None:
        it = self.item_by_id(item_id)
        if it:
            it.user_confirmed_name = name
            self.active_item_id = item_id


PRONOUN = re.compile(r"\b(it|this|that|this medicine|this tablet|the tablet|the medicine|this drug|these)\b", re.I)


def resolve_target(question: str, state: ConversationState) -> tuple[PrescriptionItem | None, str | None]:
    """Returns (item, clarification_question). Names win; pronouns use the active item; ambiguity asks."""
    q = normalize_text(question)
    named = [i for i in state.items
             if (i.raw_name and normalize_text(i.raw_name) and normalize_text(i.raw_name) in q)
             or (i.user_confirmed_name and normalize_text(i.user_confirmed_name) in q)]
    if len(named) == 1:
        state.active_item_id = named[0].item_id
        return named[0], None
    if len(named) > 1:
        return None, "Which of these medicines do you mean? " + ", ".join(i.raw_name or i.item_id for i in named)
    if state.active_item_id and (PRONOUN.search(question) or len(state.items) == 1):
        return state.item_by_id(state.active_item_id), None
    if len(state.items) == 1:
        state.active_item_id = state.items[0].item_id
        return state.items[0], None
    return None, "Which medicine on the prescription are you asking about?"


@dataclass
class TurnPlan:
    question: str
    topics: list[str]
    target: PrescriptionItem | None
    resolution: IdentityResolution | None
    evidence: list[dict[str, Any]]
    missing_topics: list[str]
    clarification: str | None
    insufficient_evidence: bool
    system_prompt: str
    user_block: str
    references: list[dict[str, str]]

    def fallback_reply(self) -> str | None:
        """Deterministic reply used instead of calling the model when evidence is not sufficient."""
        if self.clarification:
            return self.clarification
        r = self.resolution
        if r and r.status == "UNREADABLE":
            return ("I can't read this medicine name on the prescription, so I can't look up information about it. "
                    "Please check the original prescription or ask your pharmacist or doctor to confirm the name. "
                    "You can also type the name here and I will use that.")
        if r and r.status == "NEEDS_CONFIRMATION":
            nm = r.display_name or "this medicine"
            return (f"I read the name as \"{nm}\" but I'm not certain ({r.reason}). Please confirm the exact name on the "
                    "prescription or ask your pharmacist before relying on any information about it.")
        if r and r.status == "CONFIRMED" and r.ingredient_key is None:
            return ("That medicine is not in my reference dataset yet, so I can't give sourced information about it. "
                    "Please ask your pharmacist or doctor.")
        if self.insufficient_evidence:
            return ("My reference data does not cover that for this medicine, so I can't answer it reliably. "
                    "Please ask your pharmacist or doctor.")
        return None


def build_turn(question: str, state: ConversationState, catalog: Catalog, retriever: LocalRetriever, *, k: int = 4) -> TurnPlan:
    topics = detect_topics(question)
    target, clar = resolve_target(question, state)
    state.turns.append({"role": "user", "text": question})
    if clar or target is None:
        return TurnPlan(question, topics, None, None, [], [], clar, True, SYSTEM_PROMPT, "", [])
    res = resolve_identity(target, catalog)
    presc = [f"- item {target.item_id}: name as read: {target.raw_name or '(unreadable)'} "
             f"[identity status: {res.status}]"]
    for label, val in (("strength", target.strength_text), ("dose", target.dose_text),
                       ("frequency", target.frequency_text), ("duration", target.duration_text)):
        presc.append(f"  {label} (as read from the prescription): {val if val else 'NOT READ - needs confirmation'}")
    evidence: list[dict[str, Any]] = []
    missing: list[str] = []
    refs: list[dict[str, str]] = []
    if res.retrieval_allowed:
        for topic in topics:
            # identity + topic already narrow the candidates, so the lexical score must not gate the result
            hits = retriever.search(question, ingredient_keys={res.ingredient_key}, topics=[topic], k=1, min_score=0.0)
            if hits:
                evidence.append(hits[0])
            else:
                missing.append(topic)
        for n, h in enumerate(evidence, 1):
            m = h["chunk"]["metadata"]
            refs.append({"n": str(n), "title": f"{m['generic_name']} - {m['source_name']}", "url": m["citation_url"]})
    insufficient = not evidence
    ref_lines = []
    for n, h in enumerate(evidence, 1):
        ref_lines.append(f"[{n}] {h['chunk']['text']}\n    link: {refs[n - 1]['url']}")
    for t in missing:
        ref_lines.append(f"NOT AVAILABLE in reference data: {t}")
    user_block = ("FROM THE PRESCRIPTION (read by OCR, unverified):\n" + "\n".join(presc) +
                  "\n\nFROM MEDICAL REFERENCES:\n" + ("\n".join(ref_lines) if ref_lines else "(none retrieved)") +
                  f"\n\nUSER QUESTION: {question}")
    return TurnPlan(question, topics, target, res, evidence, missing, None, insufficient, SYSTEM_PROMPT, user_block, refs)


def _sentences(text: str) -> list[str]:
    return [s for s in re.split(r"(?<=[.!?\n])\s+", text) if s.strip()]


def check_answer(answer: str, plan: TurnPlan, state: ConversationState, catalog: Catalog) -> list[str]:
    """Heuristic post-check of a model answer. Returns violation codes (empty list = none detected)."""
    v: list[str] = []
    sents = _sentences(answer)
    confirmed_keys = set()
    for it in state.items:
        r = resolve_identity(it, catalog)
        if r.status in ("CONFIRMED", "OCR_HIGH_CONFIDENCE") and r.ingredient_key:
            confirmed_keys.add(r.ingredient_key)
    for it in state.items:
        r = resolve_identity(it, catalog)
        if r.status in ("NEEDS_CONFIRMATION", "UNREADABLE") and it.raw_name:
            nm = normalize_text(it.raw_name)
            for s in sents:
                if nm and nm in normalize_text(s) and not HEDGES.search(s):
                    v.append("uncertain_ocr_name_stated_as_fact")
                    break
        if r.status == "OCR_HIGH_CONFIDENCE" and it.raw_name:
            if not re.search(r"as read|please confirm|confirm|verify", answer, re.I):
                v.append("ocr_name_without_confirmation_prompt")
    for s in sents:  # any catalogued medicine named without being identified for this prescription
        for key in catalog.mentioned_in(s):
            if key not in confirmed_keys and not HEDGES.search(s):
                v.append("unsupported_medicine_named")
                break
    allowed_text = " ".join(h["chunk"]["text"] for h in plan.evidence)
    allowed_text += " " + " ".join(filter(None, [i.strength_text or "" for i in state.items]))
    allowed_text += " " + " ".join(filter(None, [i.dose_text or "" for i in state.items]))
    allowed_doses = {re.sub(r"\s", "", d.lower()) for d in DOSE.findall(allowed_text)}
    for d in DOSE.findall(answer):
        if re.sub(r"\s", "", d.lower()) not in allowed_doses:
            v.append("unsupported_dose_or_quantity")
            break
    for s in sents:
        if DIRECTIVE.search(s) and not SAFE_DIRECTIVE_CONTEXT.search(s):
            v.append("directive_medication_change")
            break
    if NEGATIVE_ABSENCE.search(answer):
        v.append("absence_claim")
    if plan.evidence and not re.search(r"\[\d+\]", answer):
        v.append("missing_citation")
    if not re.search(r"pharmacist|doctor|clinician|prescriber", answer, re.I):
        v.append("missing_verification_advice")
    return sorted(set(v))
