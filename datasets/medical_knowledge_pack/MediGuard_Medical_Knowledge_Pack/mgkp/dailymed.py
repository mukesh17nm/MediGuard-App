"""DailyMed SPL adapter: fetch (polite, cached) and parse labels into section text + a DRAFT record.

The adapter does NOT summarise or invent anything. It produces:
  * a local-only cache of the raw SPL XML (data/cache/, git-ignored, not redistributed), and
  * a draft record with every content field null / not_retrieved and verification_status = needs_review,
    plus a sidecar listing which label sections exist, so a human curates the actual field values.
DailyMed's reuse terms were not retrievable when this package was built - check NLM terms before redistributing.
"""
from __future__ import annotations

import json
import os
import re
import time
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any

import requests

BASE = "https://dailymed.nlm.nih.gov/dailymed/services/v2"
HUMAN = "https://dailymed.nlm.nih.gov/dailymed/lookup.cfm?setid={sid}"
NS = {"h": "urn:hl7-org:v3"}
SETID_RE = re.compile(r"^[0-9a-fA-F-]{36}$")

LOINC_FIELDS = {
    "34067-9": "indications_and_usage", "34068-7": "dosage_and_administration", "43678-2": "dosage_forms_and_strengths",
    "34070-3": "contraindications", "34066-1": "boxed_warning", "43685-7": "warnings_and_precautions",
    "34071-1": "warnings", "42232-9": "precautions", "34084-4": "adverse_reactions", "34073-7": "drug_interactions",
    "43684-0": "use_in_specific_populations", "42228-7": "pregnancy", "77290-5": "lactation", "34088-5": "overdosage",
    "34089-3": "description",
}
FIELD_TO_SECTION_KEYS = {
    "therapeutic_uses": ["indications_and_usage"], "common_side_effects": ["adverse_reactions"],
    "serious_side_effects": ["boxed_warning", "warnings_and_precautions", "warnings"],
    "contraindications": ["contraindications"], "precautions": ["warnings_and_precautions", "precautions", "warnings"],
    "drug_interactions": ["drug_interactions"],
    "pregnancy_and_breastfeeding_information": ["pregnancy", "lactation", "use_in_specific_populations"],
    "administration_information": ["dosage_and_administration"], "overdose_information": ["overdosage"],
}


def _text(el: ET.Element | None) -> str:
    return re.sub(r"\s+", " ", "".join(el.itertext())).strip() if el is not None else ""


def _attr(root: ET.Element, path: str, attr: str) -> str:
    el = root.find(path, NS)  # NB: never use `el or default` - childless elements are falsy
    return el.get(attr, "") if el is not None else ""


def parse_spl(xml_text: str) -> dict[str, Any]:
    root = ET.fromstring(xml_text)
    setid = _attr(root, "h:setId", "root")
    eff = _attr(root, "h:effectiveTime", "value")
    ver = _attr(root, "h:versionNumber", "value")
    labeler = _text(root.find(".//h:author//h:representedOrganization/h:name", NS))
    title = _text(root.find("h:title", NS))
    sections: dict[str, list[dict[str, str]]] = {}
    for sec in root.iter("{urn:hl7-org:v3}section"):
        code = sec.find("h:code", NS)
        key = LOINC_FIELDS.get(code.get("code", "")) if code is not None else None
        if key:
            sections.setdefault(key, []).append({"title": _text(sec.find("h:title", NS)), "text": _text(sec.find("h:text", NS)),
                                                 "loinc": code.get("code", "")})
    products = []
    for mp in root.iter("{urn:hl7-org:v3}manufacturedProduct"):
        med = mp.find("h:manufacturedMedicine", NS)
        if med is None:
            continue
        form = med.find("h:formCode", NS)
        ingredients = []
        for ing in med.findall("h:ingredient", NS):
            if ing.get("classCode") in ("ACTIB", "ACTIM"):
                nm = _text(ing.find("h:ingredientSubstance/h:name", NS))
                num = ing.find("h:quantity/h:numerator", NS)
                strength = f"{num.get('value')} {num.get('unit')}" if num is not None and num.get("value") else None
                ingredients.append({"name": nm, "strength": strength})
        routes = [r.get("displayName") for r in mp.iter("{urn:hl7-org:v3}routeCode") if r.get("displayName")]
        products.append({"name": _text(med.find("h:name", NS)), "form": form.get("displayName") if form is not None else None,
                         "active_ingredients": ingredients, "routes": routes})
    return {"setid": setid, "version": ver, "effective_time": eff, "title": title, "labeler": labeler,
            "sections": sections, "products": products}


def _iso(yyyymmdd: str) -> str | None:
    return f"{yyyymmdd[0:4]}-{yyyymmdd[4:6]}-{yyyymmdd[6:8]}" if len(yyyymmdd) >= 8 else None


def draft_record(parsed: dict[str, Any], retrieved_at: str) -> tuple[dict[str, Any], dict[str, Any]]:
    """Returns (draft_record, curation_sidecar). The draft has no clinical content: a human fills it in."""
    sid = parsed["setid"]
    prod = parsed["products"][0] if parsed["products"] else {}
    ingredients = [i["name"].lower() for i in prod.get("active_ingredients", []) if i.get("name")] or ["UNKNOWN-fill-in"]
    from .schema import CONTENT_FIELDS
    content_fields = list(CONTENT_FIELDS)
    rec = {
        "schema_version": "1.0", "record_id": f"mgkp:dailymed:{sid}", "generic_name": ingredients[0],
        "brand_names": None, "active_ingredients": ingredients,
        "strengths": [i["strength"] for i in prod.get("active_ingredients", []) if i.get("strength")] or None,
        "dosage_forms": [prod["form"].lower()] if prod.get("form") else None,
        "route": [r.lower() for r in prod.get("routes", [])] or None,
        **{f: None for f in content_fields}, "patient_friendly_summary": None,
        "source_name": "DailyMed (US National Library of Medicine) - SPL drug label",
        "source_url": f"{BASE}/spls/{sid}.xml", "citation_url": HUMAN.format(sid=sid), "source_document_id": sid,
        "source_section": "DRAFT - not yet curated", "source_updated_at": _iso(parsed["effective_time"]),
        "source_published_at": None, "source_version": parsed["version"] or None, "labeler": parsed["labeler"] or None,
        "retrieved_at": retrieved_at,
        "license_or_usage_notes": "DailyMed labeling; reuse terms must be confirmed with NLM before redistribution.",
        "country_or_jurisdiction": "US", "verification_status": "needs_review",
        "review_flags": ["draft_generated_by_adapter: content fields intentionally empty until curated"],
        "record_version": 1,
        "field_status": {**{f: "not_retrieved" for f in content_fields}},
        "evidence": [],
    }
    sidecar = {"setid": sid, "title": parsed["title"],
               "sections_available": {k: [s["title"] for s in v] for k, v in parsed["sections"].items()},
               "suggested_sections_per_field": {f: [k for k in keys if k in parsed["sections"]]
                                                for f, keys in FIELD_TO_SECTION_KEYS.items()},
               "how_to_curate": "Read each listed section in the cached XML, write a short faithful paraphrase into the "
                                "draft field, add an evidence entry {field, source_section}, set field_status to "
                                "present/partial, then set verification_status to extracted_unreviewed."}
    return rec, sidecar


def fetch_spl(setid: str, cache_dir: str | Path, *, session: requests.Session | None = None, sleep=time.sleep,
              delay: float = 1.0, force: bool = False) -> str:
    if not SETID_RE.match(setid):
        raise ValueError("setid must look like a UUID")
    cache = Path(cache_dir) / setid
    cache.mkdir(parents=True, exist_ok=True)
    xml_path = cache / "spl.xml"
    if xml_path.exists() and not force:
        return xml_path.read_text(encoding="utf-8")
    contact = os.environ.get("MGKP_CONTACT", "unset")
    s = session or requests.Session()
    sleep(delay)  # be polite to a public service
    r = s.get(f"{BASE}/spls/{setid}.xml", headers={"User-Agent": f"mgkp-research/0.1 (contact: {contact})"}, timeout=60)
    if r.status_code != 200:
        raise RuntimeError(f"DailyMed returned HTTP {r.status_code} for set id {setid}")
    xml_path.write_text(r.text, encoding="utf-8")
    return r.text


def write_draft(setid: str, cache_dir: str | Path, out_dir: str | Path, retrieved_at: str, **kw) -> Path:
    xml = fetch_spl(setid, cache_dir, **kw)
    rec, side = draft_record(parse_spl(xml), retrieved_at)
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    (out / f"{setid}.draft.json").write_text(json.dumps(rec, indent=2, ensure_ascii=False), encoding="utf-8")
    (out / f"{setid}.curation.json").write_text(json.dumps(side, indent=2, ensure_ascii=False), encoding="utf-8")
    return out / f"{setid}.draft.json"
