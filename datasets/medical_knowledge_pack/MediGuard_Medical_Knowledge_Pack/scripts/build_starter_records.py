"""Regenerates data/starter/records.jsonl from the curated dictionaries below.

PROVENANCE OF THESE RECORDS
---------------------------
Section content was retrieved on 2026-10-20 by reading the DailyMed SPL XML (v2 web service)
through a web-fetch tool that summarises pages. The fetch covered only the first ~100,000
characters of each label, so some later sections (Adverse Reactions, Drug Interactions, Use in
Specific Populations) were NOT retrieved for two labels. Those fields are null with
field_status = "not_retrieved". Text below is a paraphrase, not verbatim label text.

Nothing here has been reviewed by a clinician. verification_status = "extracted_unreviewed".
Anyone extending this file must re-check each entry against the cited label.
"""
from __future__ import annotations

import json
from pathlib import Path

RETRIEVED = "2026-10-20"
API = "https://dailymed.nlm.nih.gov/dailymed/services/v2/spls/{sid}.xml"
HUMAN = "https://dailymed.nlm.nih.gov/dailymed/lookup.cfm?setid={sid}"
LICENSE = (
    "DailyMed drug labeling (US NLM). No reuse terms were stated on the DailyMed web-service page "
    "when checked 2026-10-20; the NLM copyright page was not read. Entries are short paraphrases with "
    "citation, not verbatim copies. Confirm NLM/FDA terms before redistributing outside your own app."
)

CONTENT_FIELDS = [
    "therapeutic_uses", "common_side_effects", "serious_side_effects", "emergency_warning_signs",
    "contraindications", "precautions", "drug_interactions",
    "pregnancy_and_breastfeeding_information", "administration_information", "overdose_information",
]


def make(sid, *, name, ingredients, brand=None, strengths, forms, route, labeler, published, effective,
         version, fields, status, evidence, summary, flags, sections):
    rec = {
        "schema_version": "1.0",
        "record_id": f"mgkp:dailymed:{sid}",
        "generic_name": name,
        "brand_names": brand,
        "active_ingredients": ingredients,
        "strengths": strengths,
        "dosage_forms": forms,
        "route": route,
    }
    for f in CONTENT_FIELDS:
        rec[f] = fields.get(f)
    rec.update({
        "patient_friendly_summary": summary,
        "source_name": "DailyMed (US National Library of Medicine) - SPL drug label",
        "source_url": API.format(sid=sid),
        "citation_url": HUMAN.format(sid=sid),
        "source_document_id": sid,
        "source_section": sections,
        "source_updated_at": effective,
        "source_published_at": published,
        "source_version": str(version),
        "labeler": labeler,
        "retrieved_at": RETRIEVED,
        "license_or_usage_notes": LICENSE,
        "country_or_jurisdiction": "US",
        "verification_status": "extracted_unreviewed",
        "review_flags": flags,
        "record_version": 1,
        "field_status": status,
        "evidence": [{"field": f, "source_section": s, **({"note": n} if n else {})} for f, s, n in evidence],
    })
    return rec


RECORDS = []

# ---------------------------------------------------------------- metformin (Granules India)
RECORDS.append(make(
    "8cd5555c-f6b2-28d8-e053-2a95a90a5f1e",
    name="metformin hydrochloride", ingredients=["metformin hydrochloride"],
    strengths=["500 mg", "850 mg", "1000 mg"], forms=["tablet, film coated"], route=["oral"],
    labeler="Granules India Ltd", published="2026-06-30", effective="2026-06-29", version=15,
    sections="Sections 1, 2, 3, 4, 5.1-5.3, Boxed Warning (see evidence)",
    fields={
        "therapeutic_uses": ["Used with diet and exercise to improve blood sugar control in adults and children aged 10 years and older with type 2 diabetes."],
        "serious_side_effects": ["Lactic acidosis: postmarketing cases have caused deaths; early symptoms can be subtle and nonspecific (boxed warning)."],
        "contraindications": [
            "Severe kidney impairment (eGFR below 30 mL/min/1.73 m2).",
            "Known hypersensitivity to metformin.",
            "Acute or chronic metabolic acidosis, including diabetic ketoacidosis.",
        ],
        "precautions": [
            "Lactic acidosis risk is higher with kidney impairment, age 65 or older, iodinated contrast imaging, surgery, low-oxygen states, heavy alcohol use, liver impairment, and certain drugs (5.1).",
            "May lower vitamin B12; the label advises periodic blood checks (5.2).",
            "Risk of low blood sugar rises when combined with insulin or insulin secretagogues; those doses may need lowering (5.3).",
        ],
        "drug_interactions": ["Certain drugs, such as topiramate, are named among lactic acidosis risk factors in the boxed warning. The dedicated Drug Interactions section (7) was not retrieved."],
        "administration_information": ["Tablets are taken with meals (Section 2)."],
    },
    status={
        "therapeutic_uses": "present", "common_side_effects": "not_retrieved", "serious_side_effects": "partial",
        "emergency_warning_signs": "not_retrieved", "contraindications": "present", "precautions": "partial",
        "drug_interactions": "partial", "pregnancy_and_breastfeeding_information": "not_retrieved",
        "administration_information": "present", "overdose_information": "not_retrieved",
        "route": "derived", "dosage_forms": "present", "strengths": "present",
    },
    evidence=[
        ("therapeutic_uses", "1 Indications and Usage", None),
        ("serious_side_effects", "Boxed Warning: Lactic Acidosis", None),
        ("contraindications", "4 Contraindications", None),
        ("precautions", "5.1, 5.2, 5.3", "Only 5.1-5.3 were read; later 5.x subsections not retrieved."),
        ("drug_interactions", "Boxed Warning (topiramate named as a risk factor)", "Partial; Section 7 not read."),
        ("administration_information", "2 Dosage and Administration", None),
        ("route", "derived from dosage form 'tablet' taken with meals", "Route not read from SPL route element."),
        ("dosage_forms", "3 Dosage Forms and Strengths", None),
        ("strengths", "3 Dosage Forms and Strengths", None),
    ],
    summary="Metformin is a tablet used with diet and exercise for type 2 diabetes. It is taken with meals. The label carries a boxed warning about lactic acidosis, a rare but serious condition, and lists kidney problems as an important risk factor. Side effects, interactions and pregnancy information were not retrieved for this record.",
    flags=["truncated_source_read: Sections 5.4 onward, 6, 7, 8 and 10 were not read", "repackager_or_generic_label: confirm against the reference label for your market"],
))

# ---------------------------------------------------------------- atorvastatin (Agnitio, 2022)
RECORDS.append(make(
    "dcfc263d-9a3a-48a3-ad17-0e0dcd3a50f5",
    name="atorvastatin calcium", ingredients=["atorvastatin calcium"],
    strengths=["10 mg", "20 mg", "40 mg", "80 mg"], forms=["tablet, film coated"], route=["oral"],
    labeler="Agnitio Inc.", published="2022-10-12", effective="2022-10-01", version=1,
    sections="Sections 1, 2.1, 3, 4, 5.1-5.3, 5.6 (see evidence)",
    fields={
        "therapeutic_uses": [
            "Used with diet to lower the risk of heart attack, stroke, revascularization and angina in adults with several heart-disease risk factors, type 2 diabetes, or coronary heart disease.",
            "Used to lower LDL cholesterol and other blood fats in several lipid disorders, including primary hyperlipidemia and familial hypercholesterolemia (including children aged 10-17 with heterozygous familial hypercholesterolemia).",
        ],
        "serious_side_effects": [
            "Myopathy and rhabdomyolysis (muscle pain, tenderness or weakness with raised CK) (5.1).",
            "Immune-mediated necrotizing myopathy, a rare autoimmune muscle condition reported with statins (5.2).",
        ],
        "contraindications": [
            "Active liver disease, including unexplained persistent raised liver enzymes.",
            "Hypersensitivity to any component.",
            "Pregnancy (as stated in this 2022 label version).",
            "Lactation / breastfeeding (as stated in this 2022 label version).",
        ],
        "precautions": [
            "Muscle-injury risk rises with age 65 or older, uncontrolled hypothyroidism, kidney impairment, interacting drugs and higher doses (5.1).",
            "Liver tests are advised before starting and as clinically indicated (5.3).",
            "Higher rate of hemorrhagic stroke was seen with the 80 mg dose in people with a prior stroke or TIA (5.6; full subsection not read).",
        ],
        "drug_interactions": ["Cross-references in the label name cyclosporine, clarithromycin, itraconazole, certain HIV/HCV protease inhibitors, letermovir, gemfibrozil, niacin, fibrates, colchicine, and large amounts of grapefruit juice (over 1.2 L/day). The Section 7 text itself was not retrieved."],
        "administration_information": ["Can be taken once daily at any time of day, with or without food (2.1)."],
    },
    status={
        "therapeutic_uses": "present", "common_side_effects": "not_retrieved", "serious_side_effects": "partial",
        "emergency_warning_signs": "not_retrieved", "contraindications": "present", "precautions": "partial",
        "drug_interactions": "partial", "pregnancy_and_breastfeeding_information": "not_retrieved",
        "administration_information": "present", "overdose_information": "not_retrieved",
        "route": "derived", "dosage_forms": "present", "strengths": "present",
    },
    evidence=[
        ("therapeutic_uses", "1 Indications and Usage", None),
        ("serious_side_effects", "5.1, 5.2", None),
        ("contraindications", "4 Contraindications", "Pregnancy and lactation listed as contraindications in this label version."),
        ("precautions", "5.1, 5.3, 5.6", "5.4 and 5.5 not read."),
        ("drug_interactions", "Cross-references in Sections 2/4/5", "Partial; Section 7 not read."),
        ("administration_information", "2.1", None),
        ("route", "derived from dosage form 'tablet'", "Route not read from SPL route element."),
        ("dosage_forms", "3 Dosage Forms and Strengths", None),
        ("strengths", "3 Dosage Forms and Strengths", None),
    ],
    summary="Atorvastatin is a statin tablet used with diet to lower cholesterol and reduce the risk of heart attack and stroke in certain people. It can be taken at any time of day. This label version lists active liver disease, pregnancy and breastfeeding as contraindications and warns about serious muscle problems. Common side effects were not retrieved for this record.",
    flags=[
        "older_label_version: effective 2022-10-01, version 1; newer atorvastatin labels exist and wording (for example on pregnancy) may differ - re-check against a current label before relying on it",
        "truncated_source_read: Sections 5.4, 5.5, 6, 7 and 8 were not read",
    ],
))

# ---------------------------------------------------------------- amlodipine (RemedyRepack)
RECORDS.append(make(
    "204f27e9-5041-4677-b313-866ca69abad9",
    name="amlodipine besylate", ingredients=["amlodipine besylate"],
    strengths=["5 mg"], forms=["tablet"], route=["oral"],
    labeler="RemedyRepack Inc. (repackager)", published="2026-10-12", effective="2026-10-09", version=18,
    sections="Sections 1, 3, 4, 5.1-5.3, 6, 7, 8.1, 8.2, 10, 12.3 (see evidence)",
    fields={
        "therapeutic_uses": [
            "Treatment of high blood pressure (hypertension).",
            "Treatment of coronary artery disease, including chronic stable angina, vasospastic (Prinzmetal's/variant) angina, and angiographically documented coronary artery disease in people without heart failure or with ejection fraction of 40% or higher.",
        ],
        "common_side_effects": [
            "Swelling (edema), which is dose-related.",
            "Fatigue, nausea, abdominal pain and sleepiness (somnolence).",
            "Dizziness, flushing and palpitations (listed in trial tables).",
        ],
        "contraindications": ["Known sensitivity to amlodipine."],
        "precautions": [
            "Symptomatic low blood pressure can occur, especially with severe aortic stenosis (5.1).",
            "Angina or heart attack can worsen after starting or increasing the dose, mainly in severe obstructive coronary disease (5.2).",
            "In severe liver impairment the dose should be increased slowly because elimination is slower (5.3).",
        ],
        "drug_interactions": [
            "Moderate or strong CYP3A inhibitors raise amlodipine levels; dose reduction and monitoring may be needed.",
            "CYP3A inducers: blood pressure should be monitored closely.",
            "Sildenafil: monitor for low blood pressure.",
            "Simvastatin: the label limits simvastatin to 20 mg daily with amlodipine.",
            "Cyclosporine or tacrolimus: monitor blood levels and adjust dose as needed.",
        ],
        "pregnancy_and_breastfeeding_information": [
            "Pregnancy: available human data are insufficient to establish a drug-associated risk; animal studies showed no teratogenicity, but high doses in rats reduced litter size and increased intrauterine deaths (8.1).",
            "Breastfeeding: amlodipine passes into breast milk; no adverse infant effects were observed in the cited data (8.2).",
        ],
        "administration_information": ["The label states food does not alter absorption (12.3); the retrieved text gave no explicit with/without-food instruction."],
        "overdose_information": ["Overdose may cause excessive vasodilation with marked low blood pressure and possible reflex fast heart rate; hemodialysis is unlikely to help because the drug is highly protein bound (Section 10)."],
    },
    status={
        "therapeutic_uses": "present", "common_side_effects": "present", "serious_side_effects": "not_retrieved",
        "emergency_warning_signs": "not_retrieved", "contraindications": "present", "precautions": "present",
        "drug_interactions": "present", "pregnancy_and_breastfeeding_information": "present",
        "administration_information": "partial", "overdose_information": "present",
        "route": "derived", "dosage_forms": "present", "strengths": "present",
    },
    evidence=[
        ("therapeutic_uses", "1 Indications and Usage (1.1, 1.2)", None),
        ("common_side_effects", "6 Adverse Reactions", None),
        ("contraindications", "4 Contraindications", None),
        ("precautions", "5.1, 5.2, 5.3", None),
        ("drug_interactions", "7 Drug Interactions", None),
        ("pregnancy_and_breastfeeding_information", "8.1 Pregnancy, 8.2 Lactation", None),
        ("administration_information", "12.3 Pharmacokinetics (food effect)", "No explicit Section 2 administration text retrieved."),
        ("overdose_information", "10 Overdosage", None),
        ("route", "derived from dosage form 'tablet'", "Route not read from SPL route element."),
        ("dosage_forms", "3 Dosage Forms and Strengths", None),
        ("strengths", "3 Dosage Forms and Strengths", "Strength of this repackaged product only."),
    ],
    summary="Amlodipine is a tablet used for high blood pressure and for certain types of chest pain (angina) from coronary artery disease. The label lists swelling, tiredness, nausea, abdominal pain and sleepiness among reported effects, and describes interactions with some drugs including simvastatin and sildenafil. Serious side effects were not separately retrieved for this record.",
    flags=["repackager_label: original manufacturer not named in the retrieved text", "truncated_source_read: final ~12,000 characters of the SPL were not read"],
))

# ---------------------------------------------------------------- amoxicillin capsule (RemedyRepack)
RECORDS.append(make(
    "afb4149a-0714-4a85-b9e8-2379a8e6a302",
    name="amoxicillin", ingredients=["amoxicillin"],
    strengths=["500 mg"], forms=["capsule"], route=["oral"],
    labeler="RemedyRepack Inc. (repackager)", published="2026-08-07", effective="2026-08-06", version=12,
    sections="Sections 1, 2.1, 3, 4, 5.1-5.6, 6.1, 7, 8.1, lactation subsection, 10 (see evidence)",
    fields={
        "therapeutic_uses": [
            "Treatment of infections caused by susceptible, beta-lactamase-negative bacteria in the ear, nose and throat, genitourinary tract, skin and lower respiratory tract.",
            "In adults, also used in combination regimens for Helicobacter pylori infection with duodenal ulcer disease.",
        ],
        "common_side_effects": [
            "Diarrhea, rash, vomiting and nausea (each reported in more than 1% of patients).",
            "In H. pylori combination therapy: diarrhea, headache and taste disturbance were most frequent.",
        ],
        "serious_side_effects": [
            "Serious and sometimes fatal allergic (anaphylactic) reactions (5.1).",
            "Severe skin reactions (5.2).",
            "Drug-induced enterocolitis syndrome, mainly in children, with delayed prolonged vomiting (5.3).",
            "Clostridioides difficile-associated diarrhea, which can occur even weeks after use (5.4).",
        ],
        "contraindications": ["Previous serious hypersensitivity reaction (such as anaphylaxis or Stevens-Johnson syndrome) to amoxicillin or other beta-lactam antibacterials, including penicillins and cephalosporins."],
        "precautions": [
            "Stop the drug if a serious allergic or severe skin reaction occurs (5.1, 5.2).",
            "Any diarrhea during or after treatment should be evaluated (5.4).",
            "Avoid use without a proven or strongly suspected bacterial infection, to limit drug-resistant bacteria (5.5).",
            "Not recommended in people with infectious mononucleosis because of a high rash risk (5.6).",
        ],
        "drug_interactions": [
            "Probenecid: not recommended; raises and prolongs amoxicillin levels (7.1).",
            "Oral anticoagulants: may prolong prothrombin time/INR; monitoring advised (7.2).",
            "Allopurinol: increased risk of rash (7.3).",
            "Oral contraceptives: effectiveness may be reduced (7.4).",
            "Other antibacterials (chloramphenicol, macrolides, sulfonamides, tetracyclines): possible interference shown in vitro; clinical significance unclear (7.5).",
        ],
        "pregnancy_and_breastfeeding_information": [
            "Pregnancy: animal studies showed no fetal harm, but there are no adequate human studies; use only if clearly needed (8.1).",
            "Breastfeeding: penicillins pass into breast milk and may sensitize infants; use with caution.",
        ],
        "administration_information": ["Taken at the start of a meal to reduce stomach upset (2.1)."],
        "overdose_information": ["Stop the drug, treat symptoms and give supportive care; maintain fluids to reduce crystalluria risk; hemodialysis can remove amoxicillin (Section 10)."],
    },
    status={
        "therapeutic_uses": "present", "common_side_effects": "present", "serious_side_effects": "present",
        "emergency_warning_signs": "not_retrieved", "contraindications": "present", "precautions": "present",
        "drug_interactions": "present", "pregnancy_and_breastfeeding_information": "present",
        "administration_information": "present", "overdose_information": "present",
        "route": "derived", "dosage_forms": "present", "strengths": "partial",
    },
    evidence=[
        ("therapeutic_uses", "1 Indications and Usage", None),
        ("common_side_effects", "6.1 Clinical Trials Experience", None),
        ("serious_side_effects", "5.1, 5.2, 5.3, 5.4", None),
        ("contraindications", "4 Contraindications", None),
        ("precautions", "5.1-5.6", None),
        ("drug_interactions", "7.1-7.5", None),
        ("pregnancy_and_breastfeeding_information", "8.1 Pregnancy and lactation subsection", "Lactation subsection number not captured."),
        ("administration_information", "2.1", None),
        ("overdose_information", "10 Overdosage", None),
        ("route", "derived from dosage form 'capsule'", "Route not read from SPL route element."),
        ("dosage_forms", "3 Dosage Forms and Strengths", None),
        ("strengths", "3 Dosage Forms and Strengths", "Section 11 also mentions 250 mg capsules; Section 3 lists only 500 mg."),
    ],
    summary="Amoxicillin is an antibiotic capsule for certain bacterial infections. It is taken at the start of a meal. The label warns about serious allergic reactions, severe skin reactions and C. difficile-associated diarrhea, and lists a past serious reaction to penicillins or cephalosporins as a contraindication. It lists interactions with probenecid, anticoagulants, allopurinol and oral contraceptives.",
    flags=["repackager_label: original manufacturer not named in the retrieved text", "strength_discrepancy: Section 3 lists 500 mg only; Section 11 mentions 250 mg", "truncated_source_read: final ~11,000 characters of the SPL were not read"],
))


def main() -> None:
    out = Path(__file__).resolve().parent.parent / "data" / "starter" / "records.jsonl"
    out.parent.mkdir(parents=True, exist_ok=True)
    with out.open("w", encoding="utf-8", newline="\n") as fh:
        for r in RECORDS:
            fh.write(json.dumps(r, ensure_ascii=False, sort_keys=False) + "\n")
    print(f"wrote {len(RECORDS)} records -> {out}")


if __name__ == "__main__":
    main()
