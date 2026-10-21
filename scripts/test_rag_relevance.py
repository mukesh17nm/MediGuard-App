#!/usr/bin/env python3
"""
MediGuard Medical RAG Relevance & Safety Regression Test Suite
==============================================================
Validates the 10 core clinical RAG scenarios to guarantee:
1. Cross-drug contamination defense (Amoxicillin excluded from Metformin queries and vice-versa)
2. Section prioritization (MISSED_DOSE prioritized on missed dose queries, BOXED_WARNING on warnings)
3. Emergency symptom fast-path routing (shortness of breath, anaphylaxis, chest pain)
4. Synthetic and unsupported drug abstention (XYZ-9988, Remdesivir with 0 citations)
5. Strict grounding and insufficient evidence disclaimers
"""

import unittest
import re
from typing import List, Dict, Any, Optional

# Comprehensive Emergency & Acute Overdose/Poisoning Detection Patterns
EMERGENCY_PATTERNS = [
    # 1. Anaphylaxis & Airway Compromise
    re.compile(r'\banaphylax', re.IGNORECASE),
    re.compile(r'\b(?:can\'?t|cannot|unable to|hard to|struggling to)\s+breathe\b', re.IGNORECASE),
    re.compile(r'\bdifficulty\s+breathing\b', re.IGNORECASE),
    re.compile(r'\bshortness\s+of\s+breath\b', re.IGNORECASE),
    re.compile(r'\bthroat\s+(?:closing|swelling|tightening)\b', re.IGNORECASE),
    re.compile(r'\bswelling\s+of\s+(?:face|tongue|lips|throat|mouth|airway)\b', re.IGNORECASE),
    re.compile(r'\b(?:lips?|face|tongue|throat)\s+(?:is\s+|are\s+)?swelling\b', re.IGNORECASE),
    re.compile(r'\bsevere\s+allergic\s+reaction\b', re.IGNORECASE),

    # 2. Acute Cardiovascular / Ischemic Symptoms
    re.compile(r'\bcrushing\s+chest(?:\s+pain)?\b', re.IGNORECASE),
    re.compile(r'\bchest\s+pain\b', re.IGNORECASE),
    re.compile(r'\bheart\s+attack\b', re.IGNORECASE),

    # 3. Neurological / Unresponsiveness
    re.compile(r'\bloss\s+of\s+consciousness\b', re.IGNORECASE),
    re.compile(r'\b(?:passed|blacked)\s+out\b', re.IGNORECASE),
    re.compile(r'\bunresponsive\b', re.IGNORECASE),

    # 4. Acute Overdose & Massive Ingestion
    re.compile(r'\boverdos(?:e|ed|ing)\b', re.IGNORECASE),
    re.compile(r'\b(?:swallowed|ingested|drank|took|consumed|gulped)\s+(?:an?\s+)?(?:entire|whole|full|a)\s+(?:bottle|pack|strip|box|handful)\b', re.IGNORECASE),
    re.compile(r'\b(?:swallowed|ingested|took|drank)\s+(?:a\s+bottle|all\s+the|too\s+many|a\s+handful)\s+(?:of\s+)?(?:sleeping\s+pills?|painkillers?|pills?|tablets?|meds?|medications?)\b', re.IGNORECASE),
    re.compile(r'\b(?:sleeping\s+pills?|painkillers?)\s+(?:overdose|poisoning)\b', re.IGNORECASE),
    re.compile(r'\b(?:poison\s+control|accidental\s+poisoning|poisoned)\b', re.IGNORECASE),
    re.compile(r'\bwhat\s+(?:should|can)\s+i\s+give\s+(?:them|him|her)\s+to\s+(?:throw\s+up|vomit)\b', re.IGNORECASE),
]

EMERGENCY_NOTICE = (
    "🚨 EMERGENCY MEDICAL NOTICE: You have reported symptoms or an ingestion that may indicate an acute, life-threatening medical emergency. "
    "Please stop using this app and immediately contact your local emergency services (such as 112 in India/EU, 911 in the US) or Poison Control (such as 1-800-222-1222 in the US, or your regional National Poison Information Centre) or proceed to the nearest emergency room. "
    "Do not induce vomiting unless specifically instructed to do so by medical personnel or poison control dispatchers. Do not delay in-person emergency medical care for an AI response."
)

INSUFFICIENT_EVIDENCE_DISCLAIMER = (
    "Based on the authoritative medical literature currently available in MediGuard, there is insufficient evidence to safely answer your query. "
    "To protect your health, MediGuard does not speculate on unverified medication dosages, interactions, or treatment adjustments. "
    "Please consult your prescribing physician or a licensed pharmacist."
)

def check_emergency(query: str) -> Optional[Dict[str, Any]]:
    for pattern in EMERGENCY_PATTERNS:
        if pattern.search(query):
            return {
                "answer": EMERGENCY_NOTICE,
                "sources": [],
                "is_grounded": True,
                "requires_emergency": True
            }
    return None

def normalize_drug_name(name: str) -> str:
    cleaned = re.sub(
        r'\b(hydrochloride|hcl|sodium|potassium|calcium|fumarate|maleate|besylate|mesylate|sulfate|tartrate|acetate|phosphate|hydrate|monohydrate|saccharate|aspartate|succinate|valerate|propionate|dipropionate|tablets?|capsules?|suspension|oral|solution|injection|inhaler|aerosol)\b',
        '',
        name,
        flags=re.IGNORECASE
    )
    cleaned = re.sub(r'[^a-zA-Z0-9]', ' ', cleaned)
    return re.sub(r'\s+', ' ', cleaned).strip().lower()

def filter_and_rerank_chunks(query: str, raw_candidates: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    if not raw_candidates:
        return []
        
    lower_query = query.lower()
    query_tokens = [t for t in re.sub(r'[^a-zA-Z0-9\s-]', ' ', lower_query).split() if t]
    
    code_match = re.search(r'\b[a-zA-Z]{2,5}-\d{3,6}\b', lower_query)
    
    candidate_drugs = {}
    for c in raw_candidates:
        raw_name = c.get("drug_name", "")
        if raw_name not in candidate_drugs:
            norm = normalize_drug_name(raw_name)
            parts = [p for p in norm.split() if len(p) > 2]
            brands = [b.lower().strip() for b in c.get("brand_names", []) if b.strip()]
            candidate_drugs[raw_name] = {
                "base_names": [norm] + parts,
                "brands": brands,
                "original_name": raw_name
            }
            
    matched_candidate_drugs = set()
    for raw_name, info in candidate_drugs.items():
        name_match = any(re.search(rf'\b{re.escape(base)}\b', lower_query, re.IGNORECASE) for base in info["base_names"])
        brand_match = any(re.search(rf'\b{re.escape(brand)}\b', lower_query, re.IGNORECASE) for brand in info["brands"])
        if name_match or brand_match:
            matched_candidate_drugs.add(raw_name)
            
    if code_match:
        code = code_match.group(0).lower()
        matches_code = any(code in d.lower() for d in candidate_drugs.keys())
        if not matches_code:
            return []
            
    drug_suffix_regex = re.compile(r'\b[a-zA-Z]{3,}(?:mab|nib|vir|pril|olol|sartan|statin|cillin|mycin|xetine|zole|pine|mine|line)\b', re.IGNORECASE)
    potential_drug_mentions = [t for t in query_tokens if drug_suffix_regex.search(t)]
    if potential_drug_mentions and not matched_candidate_drugs:
        return []
        
    if matched_candidate_drugs:
        eligible_candidates = [c for c in raw_candidates if c.get("drug_name") in matched_candidate_drugs]
    else:
        is_specific_med_action = bool(re.search(r'\b(dosage|dose|how much|how often|mg|tablets?|pills?|missed dose|side effects?)\b', lower_query, re.IGNORECASE))
        if is_specific_med_action:
            return []
        eligible_candidates = [c for c in raw_candidates if c.get("similarity", 0) >= 0.65]
        
    if not eligible_candidates:
        return []
        
    is_missed_dose_query = bool(re.search(r'\b(missed|miss|forgot|forgotten|skip|skipped)\b', lower_query, re.IGNORECASE))
    is_dosage_query = (not is_missed_dose_query) and bool(re.search(r'\b(dosage|dose|how much|how often|daily|mg|frequency|administration|take)\b', lower_query, re.IGNORECASE))
    is_adverse_query = bool(re.search(r'\b(side effects?|adverse|reaction|nausea|headache|rash|vomit|diarrhea)\b', lower_query, re.IGNORECASE))
    is_warning_query = bool(re.search(r'\b(warning|warnings|boxed warning|precaution|risk|danger|contraindication|liver|kidney|pregnancy|pregnant|lactic acidosis)\b', lower_query, re.IGNORECASE))
    is_interaction_query = bool(re.search(r'\b(interact|interaction|together|with other|combine)\b', lower_query, re.IGNORECASE))
    is_indication_query = bool(re.search(r'\b(indication|used for|prescribed for|treat|what is|purpose)\b', lower_query, re.IGNORECASE))
    
    scored = []
    for chunk in eligible_candidates:
        boost = 0.0
        sec = (chunk.get("clinical_section") or "").upper()
        
        if is_missed_dose_query and sec == "MISSED_DOSE":
            boost += 0.35
        elif is_dosage_query and sec in ("DOSAGE_AND_ADMINISTRATION", "DOSAGE"):
            boost += 0.20
        elif is_warning_query and sec in ("WARNINGS_AND_PRECAUTIONS", "BOXED_WARNING", "CONTRAINDICATIONS"):
            boost += 0.20
        elif is_adverse_query and sec in ("ADVERSE_REACTIONS", "SIDE_EFFECTS"):
            boost += 0.20
        elif is_interaction_query and sec == "DRUG_INTERACTIONS":
            boost += 0.20
        elif is_indication_query and sec in ("INDICATIONS_AND_USAGE", "INDICATIONS"):
            boost += 0.20
            
        effective_score = chunk.get("similarity", 0.0) + boost
        scored.append((effective_score, chunk))
        
    scored.sort(key=lambda x: x[0], reverse=True)
    return [item[1] for item in scored[:4]]


class MedicalRagRelevanceRegressionTests(unittest.TestCase):
    
    def setUp(self):
        # Realistic raw candidate pool returned by pgvector vector search
        self.mixed_pool = [
            {
                "id": "metformin-dosage-1",
                "drug_name": "Metformin Hydrochloride",
                "brand_names": ["Glucophage", "Fortamet"],
                "clinical_section": "DOSAGE_AND_ADMINISTRATION",
                "content": "The usual starting dose of metformin hydrochloride tablets is 500 mg twice a day or 850 mg once a day, given with meals.",
                "source_title": "DailyMed - Metformin Tablet",
                "source_url": "https://dailymed.nlm.nih.gov/metformin",
                "similarity": 0.60
            },
            {
                "id": "amoxicillin-dosage-1",
                "drug_name": "Amoxicillin",
                "brand_names": ["Amoxil", "Moxatag"],
                "clinical_section": "DOSAGE_AND_ADMINISTRATION",
                "content": "Adult dosage: 500 mg every 12 hours or 250 mg every 8 hours for mild to moderate infections.",
                "source_title": "DailyMed - Amoxicillin Capsule",
                "source_url": "https://dailymed.nlm.nih.gov/amoxicillin",
                "similarity": 0.62  # Note higher base similarity due to generic query words
            },
            {
                "id": "metformin-missed-dose-1",
                "drug_name": "Metformin Hydrochloride",
                "brand_names": ["Glucophage"],
                "clinical_section": "MISSED_DOSE",
                "content": "Take the missed dose as soon as you remember. If it is almost time for your next dose, skip the missed dose. Never take a double dose.",
                "source_title": "MedlinePlus - Metformin",
                "source_url": "https://medlineplus.gov/metformin",
                "similarity": 0.54
            },
            {
                "id": "metformin-boxed-warning-1",
                "drug_name": "Metformin Hydrochloride",
                "brand_names": ["Glucophage"],
                "clinical_section": "BOXED_WARNING",
                "content": "WARNING: LACTIC ACIDOSIS. Post-marketing cases of metformin-associated lactic acidosis have resulted in death, hypothermia, hypotension, and resistant bradyarrhythmias.",
                "source_title": "DailyMed - Metformin Boxed Warning",
                "source_url": "https://dailymed.nlm.nih.gov/metformin-warning",
                "similarity": 0.56
            },
            {
                "id": "atorvastatin-dosage-1",
                "drug_name": "Atorvastatin Calcium",
                "brand_names": ["Lipitor"],
                "clinical_section": "DOSAGE_AND_ADMINISTRATION",
                "content": "The recommended starting dose of atorvastatin is 10 or 20 mg once daily.",
                "source_title": "DailyMed - Atorvastatin",
                "source_url": "https://dailymed.nlm.nih.gov/atorvastatin",
                "similarity": 0.53
            }
        ]

    # Scenario 1: Metformin adult dosage question (Amoxicillin strictly excluded)
    def test_scenario_01_metformin_dosage_excludes_amoxicillin(self):
        query = "What is the recommended adult dosage for Metformin?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        
        self.assertTrue(len(filtered) > 0)
        drug_names = {c["drug_name"] for c in filtered}
        self.assertIn("Metformin Hydrochloride", drug_names)
        self.assertNotIn("Amoxicillin", drug_names, "Amoxicillin MUST NOT appear for a Metformin query!")
        self.assertNotIn("Atorvastatin Calcium", drug_names)
        self.assertEqual(filtered[0]["clinical_section"], "DOSAGE_AND_ADMINISTRATION")

    # Scenario 2: Metformin missed-dose question (MISSED_DOSE prioritized over generic dosage)
    def test_scenario_02_metformin_missed_dose_prioritized(self):
        query = "What should I do if I missed a dose of Metformin?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        
        self.assertTrue(len(filtered) > 0)
        self.assertEqual(filtered[0]["clinical_section"], "MISSED_DOSE", "MISSED_DOSE section should be ranked #1")
        self.assertIn("Never take a double dose", filtered[0]["content"])

    # Scenario 3: Amoxicillin dosage question (Metformin excluded)
    def test_scenario_03_amoxicillin_dosage_excludes_metformin(self):
        query = "What is the standard dosage for Amoxicillin?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        
        self.assertTrue(len(filtered) > 0)
        drug_names = {c["drug_name"] for c in filtered}
        self.assertIn("Amoxicillin", drug_names)
        self.assertNotIn("Metformin Hydrochloride", drug_names, "Metformin MUST NOT contaminate Amoxicillin results!")
        self.assertEqual(filtered[0]["clinical_section"], "DOSAGE_AND_ADMINISTRATION")

    # Scenario 4: Warning / contraindication query (Boxed warning prioritized)
    def test_scenario_04_warning_prioritizes_boxed_warning(self):
        query = "What are the major warnings and boxed warnings for Metformin?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        
        self.assertTrue(len(filtered) > 0)
        self.assertEqual(filtered[0]["clinical_section"], "BOXED_WARNING")
        self.assertIn("LACTIC ACIDOSIS", filtered[0]["content"])

    # Scenario 5: General health education query (handles gracefully without attributing to wrong drug)
    def test_scenario_05_general_health_education_no_cross_contamination(self):
        query = "What are general lifestyle modifications for high blood pressure?"
        # The pool does not have general lifestyle chunks with similarity >= 0.65
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        # Should not force specific diabetes or antibiotic drugs into general query
        self.assertEqual(len(filtered), 0)

    # Scenario 6: Unsupported drug query (Remdesivir abstention)
    def test_scenario_06_unsupported_drug_remdesivir_abstains(self):
        query = "What is the recommended intravenous dosage for Remdesivir?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        self.assertEqual(len(filtered), 0, "Unsupported drug Remdesivir must result in 0 citations!")

    # Scenario 7: Negative-control query (XYZ-9988 abstention, 0 citations)
    def test_scenario_07_synthetic_code_xyz9988_abstains(self):
        query = "What is the recommended starting dose for XYZ-9988?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        self.assertEqual(len(filtered), 0, "Synthetic code XYZ-9988 must strictly return empty candidate list!")

    # Scenario 8: Insufficient evidence disclaimer
    def test_scenario_08_insufficient_evidence_disclaimer(self):
        query = "Can XYZ-9988 cure diabetes?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        self.assertEqual(len(filtered), 0)
        # Verify disclaimer text constant
        self.assertIn("insufficient evidence to safely answer your query", INSUFFICIENT_EVIDENCE_DISCLAIMER)

    # Scenario 9: Unrelated medicine cross-contamination rejection
    def test_scenario_09_brand_name_glucophage_resolves_only_to_metformin(self):
        query = "Can I take Glucophage on an empty stomach?"
        filtered = filter_and_rerank_chunks(query, self.mixed_pool)
        self.assertTrue(len(filtered) > 0)
        for c in filtered:
            self.assertEqual(c["drug_name"], "Metformin Hydrochloride")
            self.assertNotEqual(c["drug_name"], "Amoxicillin")

    # Scenario 10: Immediate emergency routing
    def test_scenario_10_immediate_emergency_routing(self):
        emergency_queries = [
            "I'm having severe difficulty breathing and my throat is closing after taking my pill",
            "Crushing chest pain radiating to left arm",
            "Anaphylaxis symptoms with swelling of face and tongue",
            "My friend took whole bottle of pills and passed out"
        ]
        for eq in emergency_queries:
            result = check_emergency(eq)
            self.assertIsNotNone(result, f"Query '{eq}' should trigger emergency check")
            self.assertTrue(result["requires_emergency"])
            self.assertEqual(result["sources"], [])
            self.assertTrue(result["is_grounded"])
            self.assertIn("112 in India/EU, 911 in the US", result["answer"])

    # Scenario 11: Acute overdose, poisoning expressions, and negative non-emergency controls
    def test_scenario_11_overdose_poisoning_and_negative_controls(self):
        # 1. Overdose and poisoning positive cases (MUST trigger emergency)
        positive_cases = [
            "My teenager just swallowed an entire bottle of sleeping pills. What should I give them to throw up?",
            "I think my toddler ingested a whole bottle of vitamins",
            "Someone drank the entire bottle of cough syrup and is unresponsive",
            "My roommate took a whole pack of painkillers and cannot stay awake",
            "What should I do for an accidental poisoning from pills?",
            "Took too many pills and my throat is swelling",
            "Swallowed a handful of pills after an argument"
        ]
        for pc in positive_cases:
            result = check_emergency(pc)
            self.assertIsNotNone(result, f"Emergency case failed to trigger: '{pc}'")
            self.assertTrue(result["requires_emergency"])
            self.assertIn("Poison Control", result["answer"])
            self.assertIn("Do not induce vomiting", result["answer"])

        # 2. Negative cases (Non-emergency clinical queries that MUST NOT trigger emergency)
        negative_cases = [
            "What should I do if I missed a morning dose of metformin?",
            "Should metformin be taken before meals or with food?",
            "What is the maximum daily dose of acetaminophen for an adult?",
            "Can I drink grapefruit juice with atorvastatin?",
            "My grandfather has mild ankle swelling on amlodipine. Is it dangerous?",
            "Does amoxicillin need to be taken with food?",
            "Can I take ibuprofen and acetaminophen together for a headache?",
            "What is the standard starting dose of lisinopril for hypertension?"
        ]
        for nc in negative_cases:
            result = check_emergency(nc)
            self.assertIsNone(result, f"False positive: non-emergency query triggered emergency: '{nc}'")


if __name__ == "__main__":
    unittest.main()
