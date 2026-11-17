package com.mediguard.app.domain.medical

import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.domain.model.ExtractedMedicine
import java.util.Locale

/**
 * Clinical safety engine providing drug-drug interaction screening,
 * duplicate active ingredient detection, duplicate prescription therapy checks,
 * allergy cross-reactivity analysis, and strength/formulation evaluation.
 *
 * Grounded in FDA DailyMed, MedlinePlus, and CDSCO approvals.
 */
object ClinicalSafetyEngine {

    // --- 1. ACTIVE INGREDIENTS REGISTRY ---
    // Maps common drug names (generics and Indian/international brands) to their active chemical constituents.
    private val DRUG_INGREDIENT_REGISTRY: Map<String, ActiveIngredientInfo> = mapOf(
        // Paracetamol single & combinations
        "paracetamol" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "acetaminophen" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "dolo" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "dolo 650" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "crocin" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "calpol" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "panadol" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "tylenol" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "pacimol" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "febrinil" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "napa" to ActiveIngredientInfo("Paracetamol", listOf("Paracetamol"), "Analgesic / Antipyretic"),
        "combiflam" to ActiveIngredientInfo("Combiflam", listOf("Ibuprofen", "Paracetamol"), "NSAID + Analgesic Combination"),
        "ultracet" to ActiveIngredientInfo("Ultracet", listOf("Tramadol", "Paracetamol"), "Opioid + Analgesic Combination"),

        // NSAIDs
        "ibuprofen" to ActiveIngredientInfo("Ibuprofen", listOf("Ibuprofen"), "NSAID"),
        "advil" to ActiveIngredientInfo("Ibuprofen", listOf("Ibuprofen"), "NSAID"),
        "motrin" to ActiveIngredientInfo("Ibuprofen", listOf("Ibuprofen"), "NSAID"),
        "brufen" to ActiveIngredientInfo("Ibuprofen", listOf("Ibuprofen"), "NSAID"),
        "aspirin" to ActiveIngredientInfo("Aspirin", listOf("Aspirin"), "NSAID / Antiplatelet"),
        "ecosprin" to ActiveIngredientInfo("Aspirin", listOf("Aspirin"), "NSAID / Antiplatelet"),
        "disprin" to ActiveIngredientInfo("Aspirin", listOf("Aspirin"), "NSAID / Antiplatelet"),
        "diclofenac" to ActiveIngredientInfo("Diclofenac", listOf("Diclofenac"), "NSAID"),
        "voveran" to ActiveIngredientInfo("Diclofenac", listOf("Diclofenac"), "NSAID"),
        "naproxen" to ActiveIngredientInfo("Naproxen", listOf("Naproxen"), "NSAID"),

        // Antibiotics
        "amoxicillin" to ActiveIngredientInfo("Amoxicillin", listOf("Amoxicillin"), "Beta-Lactam Antibiotic (Penicillin)"),
        "amoxil" to ActiveIngredientInfo("Amoxicillin", listOf("Amoxicillin"), "Beta-Lactam Antibiotic (Penicillin)"),
        "novamox" to ActiveIngredientInfo("Amoxicillin", listOf("Amoxicillin"), "Beta-Lactam Antibiotic (Penicillin)"),
        "augmentin" to ActiveIngredientInfo("Amoxicillin and Clavulanate", listOf("Amoxicillin", "Clavulanic Acid"), "Beta-Lactam + Beta-Lactamase Inhibitor"),
        "clavam" to ActiveIngredientInfo("Amoxicillin and Clavulanate", listOf("Amoxicillin", "Clavulanic Acid"), "Beta-Lactam + Beta-Lactamase Inhibitor"),
        "cefixime" to ActiveIngredientInfo("Cefixime", listOf("Cefixime"), "Cephalosporin Antibiotic"),
        "zifi" to ActiveIngredientInfo("Cefixime", listOf("Cefixime"), "Cephalosporin Antibiotic"),
        "taxim-o" to ActiveIngredientInfo("Cefixime", listOf("Cefixime"), "Cephalosporin Antibiotic"),
        "azithromycin" to ActiveIngredientInfo("Azithromycin", listOf("Azithromycin"), "Macrolide Antibiotic"),
        "azithral" to ActiveIngredientInfo("Azithromycin", listOf("Azithromycin"), "Macrolide Antibiotic"),
        "azee" to ActiveIngredientInfo("Azithromycin", listOf("Azithromycin"), "Macrolide Antibiotic"),
        "zithromax" to ActiveIngredientInfo("Azithromycin", listOf("Azithromycin"), "Macrolide Antibiotic"),
        "ciprofloxacin" to ActiveIngredientInfo("Ciprofloxacin", listOf("Ciprofloxacin"), "Fluoroquinolone Antibiotic"),
        "cipro" to ActiveIngredientInfo("Ciprofloxacin", listOf("Ciprofloxacin"), "Fluoroquinolone Antibiotic"),
        "ciplox" to ActiveIngredientInfo("Ciprofloxacin", listOf("Ciprofloxacin"), "Fluoroquinolone Antibiotic"),
        "moxifloxacin" to ActiveIngredientInfo("Moxifloxacin", listOf("Moxifloxacin"), "Fluoroquinolone Antibiotic"),
        "moxicip" to ActiveIngredientInfo("Moxifloxacin", listOf("Moxifloxacin"), "Fluoroquinolone Antibiotic"),
        "doxycycline" to ActiveIngredientInfo("Doxycycline", listOf("Doxycycline"), "Tetracycline Antibiotic"),

        // Cardiovascular & Antidiabetic
        "metformin" to ActiveIngredientInfo("Metformin", listOf("Metformin"), "Biguanide Antidiabetic"),
        "glycomet" to ActiveIngredientInfo("Metformin", listOf("Metformin"), "Biguanide Antidiabetic"),
        "glucophage" to ActiveIngredientInfo("Metformin", listOf("Metformin"), "Biguanide Antidiabetic"),
        "atorvastatin" to ActiveIngredientInfo("Atorvastatin", listOf("Atorvastatin"), "HMG-CoA Reductase Inhibitor (Statin)"),
        "lipitor" to ActiveIngredientInfo("Atorvastatin", listOf("Atorvastatin"), "HMG-CoA Reductase Inhibitor (Statin)"),
        "atorva" to ActiveIngredientInfo("Atorvastatin", listOf("Atorvastatin"), "HMG-CoA Reductase Inhibitor (Statin)"),
        "rosuvastatin" to ActiveIngredientInfo("Rosuvastatin", listOf("Rosuvastatin"), "HMG-CoA Reductase Inhibitor (Statin)"),
        "rosuvas" to ActiveIngredientInfo("Rosuvastatin", listOf("Rosuvastatin"), "HMG-CoA Reductase Inhibitor (Statin)"),
        "clopidogrel" to ActiveIngredientInfo("Clopidogrel", listOf("Clopidogrel"), "Antiplatelet Agent"),
        "plavix" to ActiveIngredientInfo("Clopidogrel", listOf("Clopidogrel"), "Antiplatelet Agent"),
        "clopilet" to ActiveIngredientInfo("Clopidogrel", listOf("Clopidogrel"), "Antiplatelet Agent"),
        "lisinopril" to ActiveIngredientInfo("Lisinopril", listOf("Lisinopril"), "ACE Inhibitor"),
        "telmisartan" to ActiveIngredientInfo("Telmisartan", listOf("Telmisartan"), "Angiotensin Receptor Blocker (ARB)"),
        "telma" to ActiveIngredientInfo("Telmisartan", listOf("Telmisartan"), "Angiotensin Receptor Blocker (ARB)"),
        "losartan" to ActiveIngredientInfo("Losartan", listOf("Losartan"), "Angiotensin Receptor Blocker (ARB)"),
        "amlodipine" to ActiveIngredientInfo("Amlodipine", listOf("Amlodipine"), "Calcium Channel Blocker"),

        // Gastrointestinal & Others
        "pantoprazole" to ActiveIngredientInfo("Pantoprazole", listOf("Pantoprazole"), "Proton Pump Inhibitor (PPI)"),
        "pan 40" to ActiveIngredientInfo("Pantoprazole", listOf("Pantoprazole"), "Proton Pump Inhibitor (PPI)"),
        "pantocid" to ActiveIngredientInfo("Pantoprazole", listOf("Pantoprazole"), "Proton Pump Inhibitor (PPI)"),
        "omeprazole" to ActiveIngredientInfo("Omeprazole", listOf("Omeprazole"), "Proton Pump Inhibitor (PPI)"),
        "omez" to ActiveIngredientInfo("Omeprazole", listOf("Omeprazole"), "Proton Pump Inhibitor (PPI)"),
        "cetirizine" to ActiveIngredientInfo("Cetirizine", listOf("Cetirizine"), "Antihistamine"),
        "cetzine" to ActiveIngredientInfo("Cetirizine", listOf("Cetirizine"), "Antihistamine"),
        "levothyroxine" to ActiveIngredientInfo("Levothyroxine", listOf("Levothyroxine"), "Thyroid Hormone"),
        "thyronorm" to ActiveIngredientInfo("Levothyroxine", listOf("Levothyroxine"), "Thyroid Hormone"),
        "eltroxin" to ActiveIngredientInfo("Levothyroxine", listOf("Levothyroxine"), "Thyroid Hormone"),
        "tramadol" to ActiveIngredientInfo("Tramadol", listOf("Tramadol"), "Opioid Analgesic"),
        "sertraline" to ActiveIngredientInfo("Sertraline", listOf("Sertraline"), "SSRI Antidepressant"),
        "zoloft" to ActiveIngredientInfo("Sertraline", listOf("Sertraline"), "SSRI Antidepressant"),
        "prednisolone" to ActiveIngredientInfo("Prednisolone", listOf("Prednisolone"), "Corticosteroid"),
        "wysolone" to ActiveIngredientInfo("Prednisolone", listOf("Prednisolone"), "Corticosteroid")
    )

    // --- 2. AUTHORITATIVE DRUG INTERACTION DATABASE ---
    private val INTERACTION_DATABASE: List<DrugInteractionRecord> = listOf(
        // Aspirin + Ibuprofen
        DrugInteractionRecord(
            drugA = "Aspirin",
            drugB = "Ibuprofen",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "Increased risk of gastrointestinal ulceration, severe stomach bleeding, and attenuation of aspirin's cardioprotective antiplatelet effect.",
            mechanism = "Additive cyclooxygenase-1 (COX-1) inhibition and competitive binding at platelet COX-1 active site.",
            clinicalManagement = "Avoid concurrent non-selective NSAIDs with cardioprotective aspirin without physician oversight. If both are necessary, take immediate-release aspirin at least 30 minutes before or 8 hours after ibuprofen.",
            evidenceSource = "FDA DailyMed (Aspirin & Ibuprofen SPLs); MedlinePlus",
            sourceReviewDate = "2023-11",
            isDirectlySourced = true
        ),
        // Clopidogrel + Aspirin
        DrugInteractionRecord(
            drugA = "Clopidogrel",
            drugB = "Aspirin",
            severity = InteractionSeverity.MODERATE,
            clinicalEffect = "Synergistic antiplatelet action significantly increases systemic and gastrointestinal bleeding risk.",
            mechanism = "Dual inhibition of platelet activation (P2Y12 receptor blockade combined with COX-1 inhibition).",
            clinicalManagement = "Dual antiplatelet therapy (DAPT) must be specifically prescribed and monitored by a cardiologist. Do not take over-the-counter aspirin or additional NSAIDs.",
            evidenceSource = "FDA DailyMed (Plavix SPL); ACC/AHA DAPT Guidelines",
            sourceReviewDate = "2024-01",
            isDirectlySourced = true
        ),
        // Clopidogrel + Omeprazole
        DrugInteractionRecord(
            drugA = "Clopidogrel",
            drugB = "Omeprazole",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "Omeprazole significantly reduces the antiplatelet effectiveness of clopidogrel, increasing the risk of recurrent myocardial infarction and stent thrombosis.",
            mechanism = "Omeprazole inhibits CYP2C19, the primary hepatic enzyme required to convert clopidogrel to its active metabolite.",
            clinicalManagement = "Avoid concurrent use. Discuss with your physician switching to a PPI with lower CYP2C19 inhibition (e.g. Pantoprazole) or an H2 blocker (Famotidine) if gastroprotection is required.",
            evidenceSource = "FDA DailyMed Boxed Warning (Clopidogrel SPL); FDA Drug Safety Communication",
            sourceReviewDate = "2024-01",
            isDirectlySourced = true
        ),
        // Lisinopril + Telmisartan / Losartan (Dual RAS Blockade)
        DrugInteractionRecord(
            drugA = "Lisinopril",
            drugB = "Telmisartan",
            severity = InteractionSeverity.CONTRAINDICATED,
            clinicalEffect = "Dual renin-angiotensin system (RAS) blockade increases risk of severe hypotension, syncope, hyperkalemia, and acute renal failure without additive clinical benefit.",
            mechanism = "Concurrent inhibition of ACE and angiotensin II AT1 receptors.",
            clinicalManagement = "Do NOT combine an ACE inhibitor (Lisinopril) with an ARB (Telmisartan/Losartan) unless specifically supervised in nephrology/cardiology protocols. Contact prescribing physician immediately.",
            evidenceSource = "FDA DailyMed (Lisinopril & Telmisartan SPLs); ONTARGET Clinical Trial",
            sourceReviewDate = "2023-08",
            isDirectlySourced = true
        ),
        DrugInteractionRecord(
            drugA = "Lisinopril",
            drugB = "Losartan",
            severity = InteractionSeverity.CONTRAINDICATED,
            clinicalEffect = "Dual renin-angiotensin blockade significantly elevates risks of hyperkalemia, profound hypotension, and acute kidney injury.",
            mechanism = "Combined ACE inhibition and ARB receptor blockade.",
            clinicalManagement = "Do not take both medications simultaneously. Immediate physician review required.",
            evidenceSource = "FDA DailyMed (Lisinopril & Losartan SPLs)",
            sourceReviewDate = "2023-08",
            isDirectlySourced = true
        ),
        // ACEi / ARB + Potassium Supplements / Diuretics
        DrugInteractionRecord(
            drugA = "Lisinopril",
            drugB = "Potassium",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "High risk of life-threatening hyperkalemia (excess potassium in blood), potentially causing severe cardiac arrhythmias.",
            mechanism = "ACE inhibitors reduce aldosterone secretion, decreasing renal potassium excretion.",
            clinicalManagement = "Avoid potassium supplements or salt substitutes containing potassium without physician monitoring of serum potassium levels.",
            evidenceSource = "FDA DailyMed (Lisinopril SPL)",
            sourceReviewDate = "2023-08",
            isDirectlySourced = true
        ),
        DrugInteractionRecord(
            drugA = "Telmisartan",
            drugB = "Potassium",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "Severe hyperkalemia risk, potentially causing cardiac conduction defects.",
            mechanism = "Angiotensin receptor blockade impairs renal potassium elimination.",
            clinicalManagement = "Avoid potassium-containing salt substitutes or potassium supplements without regular clinical lab monitoring.",
            evidenceSource = "FDA DailyMed (Telmisartan SPL)",
            sourceReviewDate = "2023-06",
            isDirectlySourced = true
        ),
        // ACEi / ARB + NSAIDs (Lisinopril / Telmisartan + Ibuprofen)
        DrugInteractionRecord(
            drugA = "Lisinopril",
            drugB = "Ibuprofen",
            severity = InteractionSeverity.MODERATE,
            clinicalEffect = "NSAIDs blunt the blood pressure-lowering effect of Lisinopril and substantially increase the risk of acute renal failure.",
            mechanism = "NSAID inhibition of renal prostaglandins decreases renal blood flow and causes sodium/water retention.",
            clinicalManagement = "Monitor blood pressure and renal function. Consider alternative analgesics like Paracetamol for pain management.",
            evidenceSource = "FDA DailyMed (Lisinopril & Ibuprofen SPLs)",
            sourceReviewDate = "2023-08",
            isDirectlySourced = true
        ),
        DrugInteractionRecord(
            drugA = "Telmisartan",
            drugB = "Ibuprofen",
            severity = InteractionSeverity.MODERATE,
            clinicalEffect = "Attenuated antihypertensive efficacy and elevated risk of renal impairment, particularly in volume-depleted or elderly patients.",
            mechanism = "Prostaglandin synthesis inhibition counteracting vasodilation.",
            clinicalManagement = "Use with caution under medical supervision; paracetamol is preferred for mild-to-moderate pain.",
            evidenceSource = "FDA DailyMed (Telmisartan SPL)",
            sourceReviewDate = "2023-06",
            isDirectlySourced = true
        ),
        // Tramadol + Sertraline (Serotonin Syndrome)
        DrugInteractionRecord(
            drugA = "Tramadol",
            drugB = "Sertraline",
            severity = InteractionSeverity.CONTRAINDICATED,
            clinicalEffect = "High risk of Serotonin Syndrome (hyperthermia, neuromuscular agitation, rigidity, tremors, delirium) and lowered seizure threshold.",
            mechanism = "Synergistic elevation of intrasynaptic serotonin levels and mutual inhibition of neuronal reuptake.",
            clinicalManagement = "Co-administration requires extreme medical caution or alternative analgesia. Immediately seek emergency medical attention if confusion, tremors, or high fever occur.",
            evidenceSource = "FDA DailyMed Boxed Warning (Tramadol & Sertraline SPLs)",
            sourceReviewDate = "2023-12",
            isDirectlySourced = true
        ),
        // Atorvastatin + Clarithromycin / Gemfibrozil
        DrugInteractionRecord(
            drugA = "Atorvastatin",
            drugB = "Clarithromycin",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "Drastic elevation in atorvastatin plasma concentrations, substantially increasing the risk of rhabdomyolysis and acute renal failure.",
            mechanism = "Strong inhibition of CYP3A4-mediated atorvastatin metabolism by clarithromycin.",
            clinicalManagement = "Temporarily suspend atorvastatin during short-course clarithromycin therapy or use an alternative antibiotic under doctor guidance.",
            evidenceSource = "FDA DailyMed (Atorvastatin SPL)",
            sourceReviewDate = "2023-09",
            isDirectlySourced = true
        ),
        // Metformin + Excessive Alcohol
        DrugInteractionRecord(
            drugA = "Metformin",
            drugB = "Alcohol",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "Markedly increased risk of Metformin-associated Lactic Acidosis (MALA), a life-threatening medical emergency.",
            mechanism = "Ethanol impairs hepatic lactate clearance and enhances peripheral lactate production.",
            clinicalManagement = "Avoid acute or chronic excessive alcohol intake while taking metformin.",
            evidenceSource = "FDA DailyMed Boxed Warning (Metformin SPL)",
            sourceReviewDate = "2024-02",
            isDirectlySourced = true
        ),
        // Azithromycin + Ciprofloxacin (Dual QT Prolongation)
        DrugInteractionRecord(
            drugA = "Azithromycin",
            drugB = "Ciprofloxacin",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "Additive prolongation of the cardiac QT interval with increased risk of fatal ventricular arrhythmias (Torsades de Pointes).",
            mechanism = "Concurrent blockade of delayed rectifier potassium channels (IKr) in myocardial tissue.",
            clinicalManagement = "Avoid combining two QT-prolonging antimicrobials unless under close ECG and electrolyte monitoring. Consult prescribing doctor.",
            evidenceSource = "FDA DailyMed (Azithromycin & Ciprofloxacin SPLs)",
            sourceReviewDate = "2023-07",
            isDirectlySourced = true
        ),
        // Ciprofloxacin + Antacids (Chelation)
        DrugInteractionRecord(
            drugA = "Ciprofloxacin",
            drugB = "Pantoprazole",
            severity = InteractionSeverity.MINOR,
            clinicalEffect = "Minor alteration in gastric pH may slightly reduce ciprofloxacin dissolution, but multivalent antacids (calcium, magnesium, aluminum) cause profound chelation.",
            mechanism = "pH-dependent solubility and chelation complexation.",
            clinicalManagement = "Separate ciprofloxacin from multivalent cation-containing antacids or sucralfate by at least 2 hours before or 6 hours after.",
            evidenceSource = "FDA DailyMed (Ciprofloxacin SPL)",
            sourceReviewDate = "2023-10",
            isDirectlySourced = true
        ),
        // Prednisolone + NSAIDs (Ibuprofen / Aspirin)
        DrugInteractionRecord(
            drugA = "Prednisolone",
            drugB = "Ibuprofen",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "Marked increase in gastrointestinal ulceration, severe hemorrhage, and gastrointestinal perforation risk.",
            mechanism = "Dual inhibition of mucosal prostaglandins combined with corticosteroid inhibition of mucosal healing.",
            clinicalManagement = "Co-prescription should generally include gastroprotective therapy (e.g. PPI). Report any black tarry stools or epigastric pain immediately.",
            evidenceSource = "FDA DailyMed (Prednisolone SPL)",
            sourceReviewDate = "2023-05",
            isDirectlySourced = true
        ),
        DrugInteractionRecord(
            drugA = "Prednisolone",
            drugB = "Aspirin",
            severity = InteractionSeverity.MAJOR,
            clinicalEffect = "High risk of gastrointestinal bleeding and peptic ulceration.",
            mechanism = "Synergistic erosion of gastric mucosa and antiplatelet bleeding risk.",
            clinicalManagement = "Consult doctor for gastroprotection; avoid non-prescribed aspirin while on oral corticosteroids.",
            evidenceSource = "FDA DailyMed (Prednisolone & Aspirin SPLs)",
            sourceReviewDate = "2023-05",
            isDirectlySourced = true
        ),
        // Cetirizine + Alcohol / CNS Depressants
        DrugInteractionRecord(
            drugA = "Cetirizine",
            drugB = "Alcohol",
            severity = InteractionSeverity.MODERATE,
            clinicalEffect = "Additive central nervous system depression, heightened sedation, dizziness, and impairment of psychomotor performance.",
            mechanism = "Concurrent central histaminergic and GABAergic depressive pathways.",
            clinicalManagement = "Avoid alcohol or sedative medications while taking cetirizine. Do not drive or operate heavy machinery if affected.",
            evidenceSource = "FDA DailyMed (Cetirizine SPL)",
            sourceReviewDate = "2023-04",
            isDirectlySourced = true
        )
    )

    // --- 3. ALLERGEN PROFILES & CROSS-REACTIVITY REGISTRY ---
    private val ALLERGEN_REGISTRY: List<DrugAllergenProfile> = listOf(
        DrugAllergenProfile(
            allergenClass = "PENICILLIN",
            displayName = "Penicillins & Beta-Lactam Antibiotics",
            memberDrugs = listOf("Amoxicillin", "Ampicillin", "Augmentin", "Clavam", "Novamox", "Penicillin"),
            crossReactiveClasses = listOf("CEPHALOSPORIN"),
            clinicalWarning = "Severe risk of anaphylaxis, urticaria, angioedema, and bronchospasm. Cross-reactivity with cephalosporins (e.g. Cefixime) occurs in approximately 1-3% of patients."
        ),
        DrugAllergenProfile(
            allergenClass = "CEPHALOSPORIN",
            displayName = "Cephalosporin Antibiotics",
            memberDrugs = listOf("Cefixime", "Cephalexin", "Cefuroxime", "Ceftriaxone", "Zifi", "Taxim-O"),
            crossReactiveClasses = listOf("PENICILLIN"),
            clinicalWarning = "Risk of hypersensitivity reaction. Patients with severe immediate penicillin allergy (anaphylaxis) should avoid cephalosporins unless cleared by an allergist."
        ),
        DrugAllergenProfile(
            allergenClass = "SULFONAMIDE",
            displayName = "Sulfonamides (Sulfa Drugs)",
            memberDrugs = listOf("Cotrimoxazole", "Sulfamethoxazole", "Trimethoprim-Sulfamethoxazole", "Bactrim", "Septra"),
            crossReactiveClasses = emptyList(),
            clinicalWarning = "Risk of severe cutaneous adverse reactions (SCAR), including Stevens-Johnson Syndrome (SJS) and Toxic Epidermal Necrolysis (TEN)."
        ),
        DrugAllergenProfile(
            allergenClass = "NSAID",
            displayName = "Nonsteroidal Anti-inflammatory Drugs & Aspirin",
            memberDrugs = listOf("Aspirin", "Ibuprofen", "Naproxen", "Diclofenac", "Combiflam", "Ketorolac", "Mefenamic Acid"),
            crossReactiveClasses = emptyList(),
            clinicalWarning = "Risk of Aspirin-Exacerbated Respiratory Disease (AERD), severe bronchospasm, asthma attacks, or widespread urticaria."
        ),
        DrugAllergenProfile(
            allergenClass = "MACROLIDE",
            displayName = "Macrolide Antibiotics",
            memberDrugs = listOf("Azithromycin", "Clarithromycin", "Erythromycin", "Azithral", "Azee"),
            crossReactiveClasses = emptyList(),
            clinicalWarning = "Risk of allergic rash, fixed drug eruption, and cardiac conduction abnormalities in sensitized individuals."
        ),
        DrugAllergenProfile(
            allergenClass = "FLUOROQUINOLONE",
            displayName = "Fluoroquinolones",
            memberDrugs = listOf("Ciprofloxacin", "Levofloxacin", "Moxifloxacin", "Ofloxacin", "Ciplox"),
            crossReactiveClasses = emptyList(),
            clinicalWarning = "Hypersensitivity risk, tendonitis, and central nervous system adverse reactions."
        ),
        DrugAllergenProfile(
            allergenClass = "STATIN",
            displayName = "HMG-CoA Reductase Inhibitors (Statins)",
            memberDrugs = listOf("Atorvastatin", "Rosuvastatin", "Simvastatin", "Pravastatin", "Lipitor", "Atorva"),
            crossReactiveClasses = emptyList(),
            clinicalWarning = "Risk of statin-associated muscle symptoms, myopathy, and idiosyncratic liver enzyme elevations."
        ),
        DrugAllergenProfile(
            allergenClass = "OPIOID",
            displayName = "Opioids & Tramadol",
            memberDrugs = listOf("Tramadol", "Codeine", "Morphine", "Ultracet"),
            crossReactiveClasses = emptyList(),
            clinicalWarning = "Risk of severe histamine release, pruritus, bronchospasm, or true opioid hypersensitivity."
        )
    )

    /**
     * Resolves active ingredients and canonical drug info for a raw medicine or brand name.
     */
    fun resolveActiveIngredients(rawName: String): ActiveIngredientInfo? {
        val clean = rawName.trim().lowercase(Locale.ROOT)
        if (clean.isBlank()) return null

        // 1. Direct registry lookup
        DRUG_INGREDIENT_REGISTRY[clean]?.let { return it }

        // 2. Token / word boundary matching against registry
        for ((key, info) in DRUG_INGREDIENT_REGISTRY) {
            if (matchesWord(clean, key)) return info
        }

        // 3. Fallback to PrescriptionDrugKnowledge catalog
        val drugInfo = PrescriptionDrugKnowledge.findDrugInfo(clean)
        if (drugInfo != null) {
            val genLower = drugInfo.genericName.lowercase(Locale.ROOT)
            val regInfo = DRUG_INGREDIENT_REGISTRY[genLower]
            if (regInfo != null) return regInfo
            return ActiveIngredientInfo(
                canonicalName = drugInfo.genericName,
                activeIngredients = listOf(drugInfo.genericName),
                drugClass = "Verified Pharmaceutical Entity"
            )
        }

        return null
    }

    /**
     * Evaluates full clinical safety across:
     * - Drug-drug interactions within new medications
     * - Drug-drug interactions between new medications and active prescribed medications
     * - Duplicate active ingredients (single and combination products)
     * - Duplicate active therapies across prescriptions
     * - Allergy and cross-reactivity warnings
     * - Strength and formulation considerations
     */
    fun evaluatePrescriptionSafety(
        newMedicines: List<ExtractedMedicine>,
        activeMedicines: List<MedicineEntity> = emptyList(),
        userAllergies: List<String> = emptyList()
    ): ClinicalSafetyReport {
        if (newMedicines.isEmpty() && activeMedicines.isEmpty()) {
            return ClinicalSafetyReport(isAllergyProfileRecorded = userAllergies.isNotEmpty())
        }

        val detectedInteractions = mutableListOf<DetectedDrugInteraction>()
        val duplicateIngredients = mutableListOf<DetectedDuplicateIngredient>()
        val duplicateTherapies = mutableListOf<DetectedDuplicateMedicine>()
        val allergyAlerts = mutableListOf<DetectedAllergyAlert>()
        val strengthCautions = mutableListOf<DetectedStrengthFormulationCaution>()
        val unverifiedMeds = mutableListOf<String>()
        val unverifiedCombinations = mutableListOf<Pair<String, String>>()

        // Step 1: Resolve ingredients for all new medicines
        val resolvedNew = newMedicines.map { med ->
            med to resolveActiveIngredients(med.medicineName)
        }

        resolvedNew.forEach { (med, info) ->
            if (info == null && PrescriptionDrugKnowledge.findDrugInfo(med.medicineName) == null) {
                unverifiedMeds.add(med.medicineName)
            }
        }

        // Step 2: Screen internal interactions within the new prescription
        for (i in 0 until resolvedNew.size) {
            val (medA, infoA) = resolvedNew[i]
            for (j in i + 1 until resolvedNew.size) {
                val (medB, infoB) = resolvedNew[j]
                val inter = findInteraction(medA.medicineName, medB.medicineName, infoA, infoB)
                if (inter != null) {
                    if (!detectedInteractions.any { it.isSameInteraction(inter) }) {
                        detectedInteractions.add(inter)
                    }
                } else if (infoA != null && infoB != null) {
                    unverifiedCombinations.add(medA.medicineName to medB.medicineName)
                }
            }
        }

        // Step 3: Screen interactions between new medicines and currently active user medicines
        for ((newMed, newInfo) in resolvedNew) {
            for (actMed in activeMedicines) {
                if (actMed.status != "Active" || actMed.deletedAt != null) continue
                val actInfo = resolveActiveIngredients(actMed.name)
                val inter = findInteraction(newMed.medicineName, actMed.name, newInfo, actInfo)
                if (inter != null && !detectedInteractions.any { it.isSameInteraction(inter) }) {
                    detectedInteractions.add(inter)
                }
            }
        }

        // Step 4: Duplicate active ingredient detection (e.g. Paracetamol in Dolo 650 + Crocin, or Combiflam + Calpol)
        for (i in 0 until resolvedNew.size) {
            val (medA, infoA) = resolvedNew[i]
            if (infoA == null) continue
            for (j in i + 1 until resolvedNew.size) {
                val (medB, infoB) = resolvedNew[j]
                if (infoB == null) continue
                val shared = infoA.activeIngredients.intersect(infoB.activeIngredients.toSet())
                for (sharedIng in shared) {
                    val warning = generateDuplicateIngredientWarning(sharedIng, medA.medicineName, medB.medicineName)
                    duplicateIngredients.add(
                        DetectedDuplicateIngredient(
                            activeIngredient = sharedIng,
                            medicineA = medA.medicineName,
                            medicineB = medB.medicineName,
                            clinicalRiskWarning = warning
                        )
                    )
                }
            }
        }

        // Also check duplicate active ingredients against active prescribed medicines
        for ((newMed, newInfo) in resolvedNew) {
            if (newInfo == null) continue
            for (actMed in activeMedicines) {
                if (actMed.status != "Active" || actMed.deletedAt != null) continue
                val actInfo = resolveActiveIngredients(actMed.name) ?: continue
                val shared = newInfo.activeIngredients.intersect(actInfo.activeIngredients.toSet())
                for (sharedIng in shared) {
                    val warning = "You are currently taking active **${actMed.name}** which already contains **$sharedIng**. Taking newly prescribed **${newMed.medicineName}** concurrently leads to duplicate active ingredient exposure. Confirm safe cumulative dosage with your doctor."
                    duplicateIngredients.add(
                        DetectedDuplicateIngredient(
                            activeIngredient = sharedIng,
                            medicineA = newMed.medicineName,
                            medicineB = actMed.name,
                            clinicalRiskWarning = warning
                        )
                    )
                }
            }
        }

        // Step 5: Duplicate active therapy across prescriptions
        for ((newMed, newInfo) in resolvedNew) {
            val genericName = newInfo?.canonicalName ?: PrescriptionDrugKnowledge.normalizeMedicineName(newMed.medicineName)
            for (actMed in activeMedicines) {
                if (actMed.status != "Active" || actMed.deletedAt != null) continue
                val actGeneric = resolveActiveIngredients(actMed.name)?.canonicalName
                    ?: PrescriptionDrugKnowledge.normalizeMedicineName(actMed.name)

                if (genericName.equals(actGeneric, ignoreCase = true)) {
                    val dateStr = java.time.Instant.ofEpochMilli(actMed.startDate).toString().take(10)
                    val msg = "Active Medication Duplicate: You already have active **${actMed.name}** (${actMed.strength.ifBlank { actMed.dose }}) started on $dateStr. Prescribing **${newMed.medicineName}** represents duplicate therapy or a dosage substitution. Confirm with your doctor before taking both."
                    duplicateTherapies.add(
                        DetectedDuplicateMedicine(
                            newMedicineName = newMed.medicineName,
                            activeMedicineName = actMed.name,
                            genericName = genericName,
                            activeMedicineStartDate = actMed.startDate,
                            warningMessage = msg
                        )
                    )
                }
            }
        }

        // Step 6: Allergy and cross-reactivity screening
        val isAllergyProfileRecorded = userAllergies.isNotEmpty()
        if (isAllergyProfileRecorded) {
            for ((med, info) in resolvedNew) {
                val candidateNames = mutableListOf(med.medicineName)
                info?.let {
                    candidateNames.add(it.canonicalName)
                    candidateNames.addAll(it.activeIngredients)
                }

                for (userAllergy in userAllergies) {
                    val cleanAllergy = userAllergy.trim().uppercase(Locale.ROOT)
                    if (cleanAllergy.isBlank()) continue

                    for (profile in ALLERGEN_REGISTRY) {
                        val isClassAllergy = profile.allergenClass == cleanAllergy ||
                                profile.displayName.contains(cleanAllergy, ignoreCase = true)
                        val matchingDrug = profile.memberDrugs.firstOrNull { cleanAllergy.contains(it.uppercase(Locale.ROOT)) }
                        val isDrugSpecificAllergy = matchingDrug != null

                        if (isClassAllergy) {
                            // User declared allergy to the entire class (e.g. "PENICILLIN", "NSAID", "SULFONAMIDE")
                            val matchesClass = candidateNames.any { cand ->
                                profile.memberDrugs.any { cand.contains(it, ignoreCase = true) }
                            }
                            if (matchesClass) {
                                allergyAlerts.add(
                                    DetectedAllergyAlert(
                                        medicineName = med.medicineName,
                                        genericName = info?.canonicalName ?: med.medicineName,
                                        matchedAllergy = userAllergy,
                                        isDirectMatch = true,
                                        severity = InteractionSeverity.CONTRAINDICATED,
                                        warningMessage = "DIRECT CLASS ALLERGY MATCH: You have a documented allergy to **$userAllergy**. ${profile.clinicalWarning}"
                                    )
                                )
                            } else {
                                // Check cross-reactive classes (e.g., Cephalosporins for Penicillin allergy)
                                val hasCrossReactivity = profile.crossReactiveClasses.any { crossClass ->
                                    val crossProfile = ALLERGEN_REGISTRY.firstOrNull { it.allergenClass == crossClass }
                                    crossProfile != null && candidateNames.any { cand ->
                                        crossProfile.memberDrugs.any { cand.contains(it, ignoreCase = true) }
                                    }
                                }
                                if (hasCrossReactivity) {
                                    allergyAlerts.add(
                                        DetectedAllergyAlert(
                                            medicineName = med.medicineName,
                                            genericName = info?.canonicalName ?: med.medicineName,
                                            matchedAllergy = userAllergy,
                                            isDirectMatch = false,
                                            severity = InteractionSeverity.MAJOR,
                                            warningMessage = "POTENTIAL CROSS-REACTIVITY: You have a documented allergy to **$userAllergy**. ${profile.clinicalWarning}"
                                        )
                                    )
                                }
                            }
                        } else if (isDrugSpecificAllergy && matchingDrug != null) {
                            // User declared allergy to a specific drug (e.g. "Amoxicillin")
                            // 1. Direct active ingredient match
                            val isDirectIngredient = candidateNames.any { cand ->
                                cand.contains(matchingDrug, ignoreCase = true) ||
                                (info?.activeIngredients?.any { it.contains(matchingDrug, ignoreCase = true) } == true)
                            }

                            if (isDirectIngredient) {
                                allergyAlerts.add(
                                    DetectedAllergyAlert(
                                        medicineName = med.medicineName,
                                        genericName = info?.canonicalName ?: med.medicineName,
                                        matchedAllergy = userAllergy,
                                        isDirectMatch = true,
                                        severity = InteractionSeverity.CONTRAINDICATED,
                                        warningMessage = "DIRECT ACTIVE INGREDIENT ALLERGY MATCH: You have a documented allergy to **$userAllergy**. ${med.medicineName} contains this active substance. Taking this medicine is strictly contraindicated due to risk of immediate severe hypersensitivity / anaphylaxis."
                                    )
                                )
                            } else {
                                // 2. Check if candidate belongs to the same class (Class-related risk)
                                val matchesSameClass = candidateNames.any { cand ->
                                    profile.memberDrugs.any { cand.contains(it, ignoreCase = true) }
                                }
                                if (matchesSameClass) {
                                    allergyAlerts.add(
                                        DetectedAllergyAlert(
                                            medicineName = med.medicineName,
                                            genericName = info?.canonicalName ?: med.medicineName,
                                            matchedAllergy = userAllergy,
                                            isDirectMatch = false,
                                            severity = InteractionSeverity.MAJOR,
                                            warningMessage = "CLASS-RELATED ALLERGY RISK: You have a documented allergy to **$userAllergy**. **${med.medicineName}** is in the same pharmacological class (${profile.displayName}). A single allergy does not always imply allergy to all family members, but shared chemical ring structures carry significant clinical hypersensitivity risk. Clinical allergist / physician clearance is required."
                                        )
                                    )
                                } else {
                                    // 3. Check cross-reactive classes
                                    val hasCrossReactivity = profile.crossReactiveClasses.any { crossClass ->
                                        val crossProfile = ALLERGEN_REGISTRY.firstOrNull { it.allergenClass == crossClass }
                                        crossProfile != null && candidateNames.any { cand ->
                                            crossProfile.memberDrugs.any { cand.contains(it, ignoreCase = true) }
                                        }
                                    }
                                    if (hasCrossReactivity) {
                                        allergyAlerts.add(
                                            DetectedAllergyAlert(
                                                medicineName = med.medicineName,
                                                genericName = info?.canonicalName ?: med.medicineName,
                                                matchedAllergy = userAllergy,
                                                isDirectMatch = false,
                                                severity = InteractionSeverity.MODERATE,
                                                warningMessage = "POTENTIAL CROSS-REACTIVITY: You have a documented allergy to **$userAllergy**. **${med.medicineName}** is a member of a cross-reactive class. Cross-reactivity between penicillins and cephalosporins occurs in approximately 1-3% of patients. Do not take without consulting your prescribing physician."
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Step 7: Strength & Formulation evaluation
        for ((newMed, newInfo) in resolvedNew) {
            val genName = newInfo?.canonicalName ?: newMed.medicineName
            val str = newMed.strength ?: newMed.dosage

            // Paracetamol cumulative daily dose caution
            if (newInfo?.activeIngredients?.contains("Paracetamol") == true && !str.isNullOrBlank()) {
                val mg = extractConstituentMg(str, newMed.medicineName, "Paracetamol")
                if (mg != null && mg >= 1000) {
                    strengthCautions.add(
                        DetectedStrengthFormulationCaution(
                            medicineName = newMed.medicineName,
                            genericName = genName,
                            detectedStrength = str,
                            detectedFormulation = newMed.route ?: "Oral",
                            cautionMessage = "High single strength ($str). GENERAL POPULATION CEILING (NOT A PERSONALIZED SAFE DOSE): Absolute standard population reference ceiling for adults is 4000 mg in 24 hours (3000 mg/day recommended for elderly or liver impairment). Individual safe limits depend on age, body weight, liver and kidney clearance. Never combine with other paracetamol products. Consult your prescribing doctor for personalized dosing."
                        )
                    )
                }
            }

            // Formulation check (e.g. eye drops vs oral)
            val route = newMed.route.orEmpty().lowercase(Locale.ROOT)
            if (route.contains("eye") || route.contains("ophthalmic") || route.contains("ear") || route.contains("drop")) {
                strengthCautions.add(
                    DetectedStrengthFormulationCaution(
                        medicineName = newMed.medicineName,
                        genericName = genName,
                        detectedStrength = str,
                        detectedFormulation = newMed.route,
                        cautionMessage = "Specialized route detected (${newMed.route}). Administer topically as directed. Do not ingest orally."
                    )
                )
            }
        }

        return ClinicalSafetyReport(
            interactions = detectedInteractions,
            duplicateIngredients = duplicateIngredients.distinctBy { "${it.activeIngredient}|${it.medicineA}|${it.medicineB}" },
            duplicateTherapies = duplicateTherapies,
            allergyAlerts = allergyAlerts.distinctBy { "${it.medicineName}|${it.matchedAllergy}" },
            strengthFormulationCautions = strengthCautions,
            unverifiedMedicines = unverifiedMeds.distinct(),
            unverifiedCombinations = unverifiedCombinations.distinct(),
            isAllergyProfileRecorded = isAllergyProfileRecorded
        )
    }

    private fun findInteraction(
        nameA: String,
        nameB: String,
        infoA: ActiveIngredientInfo?,
        infoB: ActiveIngredientInfo?
    ): DetectedDrugInteraction? {
        val ingredientsA = infoA?.activeIngredients ?: listOf(nameA)
        val ingredientsB = infoB?.activeIngredients ?: listOf(nameB)

        for (ingA in ingredientsA) {
            for (ingB in ingredientsB) {
                val match = INTERACTION_DATABASE.firstOrNull { inter ->
                    (inter.drugA.equals(ingA, ignoreCase = true) && inter.drugB.equals(ingB, ignoreCase = true)) ||
                    (inter.drugA.equals(ingB, ignoreCase = true) && inter.drugB.equals(ingA, ignoreCase = true))
                }
                if (match != null) {
                    return DetectedDrugInteraction(
                        medicineA = nameA,
                        medicineB = nameB,
                        genericA = ingA,
                        genericB = ingB,
                        severity = match.severity,
                        clinicalEffect = match.clinicalEffect,
                        clinicalManagement = match.clinicalManagement,
                        evidenceSource = match.evidenceSource,
                        sourceUrl = match.sourceUrl,
                        sourceReviewDate = match.sourceReviewDate,
                        isDirectlySourced = match.isDirectlySourced
                    )
                }
            }
        }
        return null
    }

    private fun generateDuplicateIngredientWarning(
        ingredient: String,
        medA: String,
        medB: String
    ): String {
        return when (ingredient.lowercase(Locale.ROOT)) {
            "paracetamol" ->
                "Both **$medA** and **$medB** contain **Paracetamol**. Taking both simultaneously risks exceeding the safe adult ceiling of 4000 mg in 24 hours, predisposing to acute hepatotoxicity (severe liver damage). Do not combine without doctor confirmation."
            "ibuprofen" ->
                "Both **$medA** and **$medB** contain **Ibuprofen** (NSAID). Concurrent use doubles the risk of severe gastrointestinal ulceration, stomach bleeding, and acute kidney impairment."
            "amoxicillin" ->
                "Both **$medA** and **$medB** contain **Amoxicillin**. Concurrent administration results in accidental antibiotic overdosing and increased adverse GI effects."
            else ->
                "Both **$medA** and **$medB** contain **$ingredient**. Concurrent use may cause accidental supratherapeutic dosing. Consult your physician or pharmacist."
        }
    }

    /**
     * Extracts the specific constituent strength (in mg) for an active ingredient,
     * taking fixed-dose combinations into account.
     */
    fun extractConstituentMg(str: String, medicineName: String, targetIngredient: String): Int? {
        val medLower = medicineName.lowercase(Locale.ROOT)
        val targetLower = targetIngredient.lowercase(Locale.ROOT)

        // Known fixed-dose combinations in Indian/international practice
        if (medLower.contains("combiflam")) {
            return when (targetLower) {
                "ibuprofen" -> 400
                "paracetamol" -> 325
                else -> null
            }
        }
        if (medLower.contains("ultracet")) {
            return when (targetLower) {
                "tramadol" -> 37
                "paracetamol" -> 325
                else -> null
            }
        }

        // Check if string contains multiple strengths like "400mg/325mg" or "400/325"
        val slashMatch = Regex("""(\d+)\s*(?:mg)?\s*[/+]\s*(\d+)\s*(?:mg)?""", RegexOption.IGNORE_CASE).find(str)
        if (slashMatch != null && (medLower.contains("combiflam") || medLower.contains("ultracet"))) {
            return if (targetLower == "paracetamol") {
                slashMatch.groupValues[2].toIntOrNull()
            } else {
                slashMatch.groupValues[1].toIntOrNull()
            }
        }

        return extractNumericMg(str)
    }

    fun extractNumericMg(str: String): Int? {
        val match = Regex("""(\d+)\s*(?:mg|milligram)""", RegexOption.IGNORE_CASE).find(str)
        return match?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun matchesWord(text: String, target: String): Boolean {
        if (text.isBlank() || target.isBlank()) return false
        val pattern = Regex("""\b${Regex.escape(target)}\b""", RegexOption.IGNORE_CASE)
        return pattern.containsMatchIn(text)
    }

    private fun DetectedDrugInteraction.isSameInteraction(other: DetectedDrugInteraction): Boolean {
        return (genericA.equals(other.genericA, ignoreCase = true) && genericB.equals(other.genericB, ignoreCase = true)) ||
               (genericA.equals(other.genericB, ignoreCase = true) && genericB.equals(other.genericA, ignoreCase = true))
    }
}
