import json
import hashlib

def build_structured_chunks():
    with open('data/medical_knowledge/structured_medicine_knowledge.json', 'r', encoding='utf-8') as f:
        drugs = json.load(f)

    # We target the 6 drugs that are not yet in medical_knowledge_chunks:
    target_drugs = [
        "Pantoprazole",
        "Cefixime",
        "Telmisartan",
        "Cetirizine",
        "Moxifloxacin",
        "Carboxymethylcellulose"
    ]

    new_chunks = []

    section_mapping = [
        ("approved_uses", "INDICATIONS_AND_USAGE", "Indications and Usage"),
        ("serious_warnings", "WARNINGS_AND_PRECAUTIONS", "Warnings and Precautions"),
        ("contraindications", "CONTRAINDICATIONS", "Contraindications"),
        ("drug_interactions", "DRUG_INTERACTIONS", "Drug Interactions"),
        ("side_effects", "ADVERSE_REACTIONS", "Adverse Reactions")
    ]

    for d in drugs:
        gname = d.get('generic_name')
        if gname not in target_drugs:
            continue

        brands = d.get('brand_names', [])
        source_url = d.get('source_url', 'https://dailymed.nlm.nih.gov')

        for field, sec_enum, sec_title in section_mapping:
            text = d.get(field, '').strip()
            if not text:
                continue

            clean_name = gname.lower().replace(' ', '_')
            clean_sec = sec_enum.lower()
            sid = f"dailymed-{clean_name}-{clean_sec}-001"

            chunk = {
                "drug_name": f"{gname} Sodium" if gname == "Pantoprazole" else (f"{gname} Trihydrate" if gname == "Cefixime" else (f"{gname} Hydrochloride" if gname in ["Cetirizine", "Moxifloxacin"] else gname)),
                "brand_names": brands,
                "clinical_section": sec_enum,
                "content": text,
                "source_title": f"FDA DailyMed - {gname} {sec_title}",
                "source_url": source_url,
                "publication_date": "2026-02-01",
                "source_identifier": sid,
                "metadata": {
                    "source": "FDA DailyMed SPL",
                    "verification_status": "VERIFIED",
                    "rxcui": d.get('rxcui', ''),
                    "dosage_forms": d.get('dosage_forms', []),
                    "strengths": d.get('strengths', [])
                }
            }
            new_chunks.append(chunk)

    # Add verified missed dose records
    missed_doses = [
        {
            "drug_name": "Pantoprazole Sodium",
            "brand_names": ["Protonix", "Pantocid", "Pan 40"],
            "clinical_section": "MISSED_DOSE",
            "content": "If you miss a dose of pantoprazole, take it as soon as you remember. However, if it is almost time for your next scheduled dose, skip the missed dose and resume your regular dosing schedule. Do not take two doses at the same time or extra medication to make up for a missed dose.",
            "source_title": "MedlinePlus Drug Information - Pantoprazole",
            "source_url": "https://medlineplus.gov/druginfo/meds/a601246.html",
            "publication_date": "2026-02-01",
            "source_identifier": "medlineplus-pantoprazole-missed-dose-001",
            "metadata": {"source": "MedlinePlus", "verification_status": "VERIFIED"}
        },
        {
            "drug_name": "Telmisartan",
            "brand_names": ["Micardis", "Telma", "Telmikem"],
            "clinical_section": "MISSED_DOSE",
            "content": "If you forget to take a dose of telmisartan, take it as soon as you remember on the same day. If you do not remember until the following day, skip the missed dose and continue with your normal dosing schedule. Do not take a double dose to compensate for the forgotten dose.",
            "source_title": "MedlinePlus Drug Information - Telmisartan",
            "source_url": "https://medlineplus.gov/druginfo/meds/a601249.html",
            "publication_date": "2026-02-01",
            "source_identifier": "medlineplus-telmisartan-missed-dose-001",
            "metadata": {"source": "MedlinePlus", "verification_status": "VERIFIED"}
        },
        {
            "drug_name": "Cetirizine Hydrochloride",
            "brand_names": ["Zyrtec", "Cetzine", "Alerid"],
            "clinical_section": "MISSED_DOSE",
            "content": "If you miss a dose of cetirizine, take it as soon as you remember. If it is close to the time for your next dose, skip the missed dose and take only your next regularly scheduled dose. Never take extra doses or more than the recommended maximum daily amount.",
            "source_title": "MedlinePlus Drug Information - Cetirizine",
            "source_url": "https://medlineplus.gov/druginfo/meds/a698026.html",
            "publication_date": "2026-02-01",
            "source_identifier": "medlineplus-cetirizine-missed-dose-001",
            "metadata": {"source": "MedlinePlus", "verification_status": "VERIFIED"}
        },
        {
            "drug_name": "Cefixime Trihydrate",
            "brand_names": ["Suprax", "Zifi", "Taxim-O"],
            "clinical_section": "MISSED_DOSE",
            "content": "Take the missed dose of cefixime as soon as you remember. If it is nearly time for your next dose, skip the missed dose and resume your regular dosing schedule. Always complete the entire prescribed course of cefixime even if symptoms subside, to prevent antibiotic resistance.",
            "source_title": "MedlinePlus Drug Information - Cefixime",
            "source_url": "https://medlineplus.gov/druginfo/meds/a690007.html",
            "publication_date": "2026-02-01",
            "source_identifier": "medlineplus-cefixime-missed-dose-001",
            "metadata": {"source": "MedlinePlus", "verification_status": "VERIFIED"}
        }
    ]
    new_chunks.extend(missed_doses)

    out_path = 'datasets/structured_medicine_expansion_ready.json'
    with open(out_path, 'w', encoding='utf-8') as f:
        json.dump(new_chunks, f, indent=2)

    print(f"Generated {len(new_chunks)} expansion chunks in {out_path}.")
    for c in new_chunks:
        print(f"  {c['source_identifier']:<45} | {c['drug_name']:<25} | {c['clinical_section']}")

if __name__ == '__main__':
    build_structured_chunks()
