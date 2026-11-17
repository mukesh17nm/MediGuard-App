package com.mediguard.app.domain.medical

import java.io.Serializable
import java.util.Locale

/**
 * Authoritative clinical drug knowledge repository for MediGuard.
 * Grounded in FDA DailyMed, MedlinePlus, and clinical pharmacopeia data
 * (aligned with data/medical_knowledge/authoritative_drug_reference.json).
 */
data class DrugClinicalInfo(
    val genericName: String,
    val brandNames: List<String>,
    val uses: String,
    val warnings: String,
    val defaultRoute: String = "Oral",
    val strengths: List<String> = emptyList(),
    val dosageForms: List<String> = emptyList(),
    val sideEffects: String = "",
    val contraindications: String = "",
    val interactions: String = "",
    val ageSafety: String = "",
    val sourceUrl: String = "",
    val verificationStatus: String = "VERIFIED",
    val ocrSpellingVariations: List<String> = emptyList()
) : Serializable

object PrescriptionDrugKnowledge {

    private val DRUG_DATABASE = listOf(
        DrugClinicalInfo(
            genericName = "Metformin",
            brandNames = listOf("Glucophage", "Fortamet", "Glumetza", "Glycomet", "Riomet"),
            uses = "Type 2 diabetes mellitus management, glycemic control, insulin sensitivity improvement.",
            warnings = "Take with meals to minimize GI distress. Boxed warning for lactic acidosis; avoid excessive alcohol. Monitor renal function.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("metformn", "metformi", "glycomet", "glucophage")
        ),
        DrugClinicalInfo(
            genericName = "Amoxicillin",
            brandNames = listOf("Amoxil", "Moxatag", "Trimox", "Augmentin", "Clavam", "Novamox"),
            uses = "Bacterial infections (respiratory tract, ear, nose, throat, skin, and urinary tract infections).",
            warnings = "Contraindicated in penicillin allergy. Complete entire prescribed course to prevent antimicrobial resistance.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Atorvastatin",
            brandNames = listOf("Lipitor", "Atorva", "Storvas", "Lipicure"),
            uses = "Hyperlipidemia (high cholesterol), prevention of cardiovascular disease, myocardial infarction, and stroke.",
            warnings = "Avoid excessive grapefruit juice (>1.2L daily). Report unexplained muscle pain, tenderness, or weakness (rhabdomyolysis risk).",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Lisinopril",
            brandNames = listOf("Prinivil", "Zestril", "Qbrelis", "Listril"),
            uses = "Hypertension (high blood pressure), heart failure management, acute myocardial infarction recovery.",
            warnings = "Boxed warning: Discontinue immediately if pregnancy detected. May cause persistent dry cough, hyperkalemia, or angioedema.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Omeprazole",
            brandNames = listOf("Prilosec", "Losec", "Omez", "Omee"),
            uses = "Gastroesophageal reflux disease (GERD), duodenal ulcers, gastric ulcers, erosive esophagitis.",
            warnings = "Take 30-60 minutes before meals. Long-term use may reduce magnesium, vitamin B12 absorption, and bone density.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Pantoprazole",
            brandNames = listOf("Protonix", "Pantocid", "Pan 40", "Pantodac", "Pantel", "Pantel 40", "Pantop"),
            uses = "Gastroesophageal reflux disease (GERD), acid peptic disorders, Zollinger-Ellison syndrome, erosive gastritis.",
            warnings = "Take 30 minutes before breakfast. Prolonged use requires monitoring for hypomagnesemia and fracture risk.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("pan 40", "pan-40", "pantel 40", "pantocid 40", "pantoprazole 40")
        ),
        DrugClinicalInfo(
            genericName = "Azithromycin",
            brandNames = listOf("Zithromax", "Z-Pak", "Azee", "Azithral"),
            uses = "Bacterial infections (community-acquired pneumonia, acute bacterial sinusitis, pharyngitis/tonsillitis, skin infections).",
            warnings = "Risk of QT interval prolongation and cardiac arrhythmias. Complete the entire prescribed duration.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Ciprofloxacin",
            brandNames = listOf("Cipro", "Ciplox", "Cifran"),
            uses = "Bacterial infections (complicated urinary tract infections, infectious diarrhea, bone and joint infections).",
            warnings = "Boxed warning: Tendinitis and tendon rupture risk. Do not take with dairy products or antacids containing calcium/iron.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Losartan",
            brandNames = listOf("Cozaar", "Losacar", "Covance"),
            uses = "Hypertension, diabetic nephropathy in type 2 diabetes, stroke risk reduction in patients with left ventricular hypertrophy.",
            warnings = "Boxed warning: Fetal toxicity in pregnancy. Monitor serum potassium; avoid potassium supplements unless instructed.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Amlodipine",
            brandNames = listOf("Norvasc", "Amlong", "Amlopres"),
            uses = "Hypertension, chronic stable angina, vasospastic angina (Prinzmetal's angina).",
            warnings = "May cause peripheral edema (ankle swelling), headache, and postural dizziness. Monitor blood pressure regularly.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Levothyroxine",
            brandNames = listOf("Synthroid", "Levoxyl", "Eltroxin", "Thyronorm"),
            uses = "Hypothyroidism (thyroid hormone replacement therapy), pituitary TSH suppression.",
            warnings = "Take on an empty stomach with water at least 30-60 minutes before breakfast. Avoid taking within 4 hours of calcium/iron.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Gabapentin",
            brandNames = listOf("Neurontin", "Gralise", "Gabapin"),
            uses = "Postherpetic neuralgia (shingles nerve pain), neuropathic pain, adjunctive therapy for partial onset seizures.",
            warnings = "May cause significant somnolence and dizziness. Avoid abrupt withdrawal to prevent rebound seizures or withdrawal symptoms.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Sertraline",
            brandNames = listOf("Zoloft", "Daxid", "Serta"),
            uses = "Major depressive disorder, obsessive-compulsive disorder (OCD), panic disorder, posttraumatic stress disorder (PTSD).",
            warnings = "Boxed warning: Increased risk of suicidal thoughts in children/young adults. Monitor for serotonin syndrome; do not stop abruptly.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Paracetamol",
            brandNames = listOf("Acetaminophen", "Tylenol", "Dolo", "Dolo 650", "Crocin", "Calpol", "Panadol", "Para", "Para 500", "P-500", "P 500", "Napa", "Pacimol", "Febrinil"),
            uses = "Mild-to-moderate pain relief (headache, post-surgical pain, body ache) and antipyretic (fever reduction).",
            warnings = "Maximum 4000mg per 24 hours. Hepatotoxicity (severe liver injury) risk with excessive dose or chronic alcohol consumption.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("paracctamol", "paracetam0l", "paracetemol", "paracitamol", "paractamol", "dolo 650", "crocin-650", "dol0", "napa 500")
        ),
        DrugClinicalInfo(
            genericName = "Ibuprofen",
            brandNames = listOf("Advil", "Motrin", "Brufen", "Ibugesic"),
            uses = "Mild-to-moderate pain, fever reduction, inflammatory disorders, dysmenorrhea, osteoarthritis, rheumatoid arthritis.",
            warnings = "Boxed warning: Cardiovascular thrombotic events and GI ulceration/bleeding. Take with food or milk. Caution in kidney disease.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Cetirizine",
            brandNames = listOf("Zyrtec", "Cetzine", "Alerid", "Okacet"),
            uses = "Allergic rhinitis (sneezing, runny nose, itchy watery eyes), chronic urticaria (hives).",
            warnings = "May cause drowsiness and fatigue. Avoid alcohol and operating heavy machinery if affected.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Montelukast",
            brandNames = listOf("Singulair", "Montair", "Telekast"),
            uses = "Prophylaxis and chronic treatment of asthma, relief of allergic rhinitis symptoms, exercise-induced bronchospasm.",
            warnings = "Boxed warning: Serious neuropsychiatric events (agitation, depression, sleep disturbances). Monitor mental status.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Doxycycline",
            brandNames = listOf("Vibramycin", "Doryx", "Doxypal", "Doxt"),
            uses = "Bacterial infections (respiratory, acne vulgaris, chlamydia, Lyme disease, malaria prophylaxis).",
            warnings = "Take with plenty of fluid in an upright position to avoid esophageal irritation. May cause photosensitivity (sunburn).",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Clopidogrel",
            brandNames = listOf("Plavix", "Clopilet", "Deplatt"),
            uses = "Atherothrombotic event reduction in patients with recent myocardial infarction, ischemic stroke, or peripheral artery disease.",
            warnings = "Boxed warning: Diminished antiplatelet effect in CYP2C19 poor metabolizers. Increased bleeding risk; report unusual bleeding.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Aspirin",
            brandNames = listOf("Ecosprin", "Bayer", "Disprin", "Bufferin", "Asprin"),
            uses = "Pain and fever relief, secondary prevention of cardiovascular events, ischemic stroke prophylaxis, antiplatelet blood thinner.",
            warnings = "Risk of GI ulceration and stomach bleeding. Take with food or milk. Contraindicated in children/teens with viral infections due to Reye's syndrome risk.",
            defaultRoute = "Oral",
            strengths = listOf("75 mg", "150 mg", "325 mg", "500 mg"),
            dosageForms = listOf("tablet", "dispersible tablet", "gastro-resistant tablet"),
            sideEffects = "Heartburn, nausea, abdominal discomfort, increased bleeding tendency, mild bruising.",
            ocrSpellingVariations = listOf("asprin", "asprin tablet", "aspirin 75", "aspirin 150", "ecosprin", "ecosprin 75", "ecosprin 150", "disprin")
        ),
        DrugClinicalInfo(
            genericName = "Tramadol",
            brandNames = listOf("Ultram", "Tramazac", "Ultracet"),
            uses = "Moderate-to-moderately severe acute or chronic pain in adults.",
            warnings = "Boxed warning: Addiction, misuse, and respiratory depression. Risk of serotonin syndrome when combined with SSRIs.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Prednisolone",
            brandNames = listOf("Prednisone", "Omnipred", "Wysolone", "Deltasone"),
            uses = "Severe inflammation, asthma exacerbations, allergic conditions, autoimmune diseases (rheumatoid arthritis, lupus).",
            warnings = "Take with food in the morning. Long-term use requires gradual tapering to avoid acute adrenal insufficiency.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Telmisartan",
            brandNames = listOf("Micardis", "Telma", "Telmikem"),
            uses = "Hypertension management and cardiovascular risk reduction in patients unable to take ACE inhibitors.",
            warnings = "Boxed warning: Fetal toxicity in pregnancy. Monitor blood pressure, renal function, and serum potassium.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Rosuvastatin",
            brandNames = listOf("Crestor", "Rosuvas", "Rozucor"),
            uses = "Hypercholesterolemia, dyslipidemia, prevention of major cardiovascular events.",
            warnings = "Report unexplained muscle pain or weakness promptly. Avoid concurrent antacids within 2 hours of dosing.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Famotidine",
            brandNames = listOf("Pepcid", "Famocid"),
            uses = "Treatment and prevention of heartburn, acid indigestion, peptic ulcer disease, GERD.",
            warnings = "Dosage adjustment required in moderate-to-severe renal impairment. Avoid triggers like tobacco and spicy foods.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Albuterol",
            brandNames = listOf("Salbutamol", "ProAir", "Ventolin", "Asthalin"),
            uses = "Relief and prevention of bronchospasm in asthma, chronic bronchitis, and COPD.",
            warnings = "May cause tremors, tachycardia, or palpitations. Use as a rescue inhaler; seek medical care if ineffective.",
            defaultRoute = "Inhalation"
        ),
        DrugClinicalInfo(
            genericName = "Insulin",
            brandNames = listOf("Lantus", "Novolog", "Humalog", "Mixtard", "Glargine"),
            uses = "Glycemic control in patients with diabetes mellitus (Type 1 and Type 2).",
            warnings = "High risk of hypoglycemia (low blood sugar). Rotate injection sites to prevent lipodystrophy. Never share injection pens.",
            defaultRoute = "Subcutaneous"
        ),
        DrugClinicalInfo(
            genericName = "Cefoperazone and Sulbactam",
            brandNames = listOf("Cefoperazone + Sulbactam", "Cefoperazone", "Sulbactam", "Sulbacef", "Magnex", "Cefactum"),
            uses = "Broad-spectrum cephalosporin antibiotic + beta-lactamase inhibitor for post-operative surgical prophylaxis, ENT infections, and serious bacterial coverage.",
            warnings = "Contraindicated in cephalosporin or penicillin allergy. Monitor for bleeding complications and liver/renal function.",
            defaultRoute = "Injectable (IV/IM)"
        ),
        DrugClinicalInfo(
            genericName = "Amikacin",
            brandNames = listOf("Amikin", "Mikacin", "Amitax"),
            uses = "Aminoglycoside antibiotic for severe gram-negative bacterial infections and post-surgical bacterial management.",
            warnings = "Boxed warning: Nephrotoxicity (kidney damage) and ototoxicity (hearing loss/tinnitus). Ensure adequate hydration and monitor renal function.",
            defaultRoute = "Injectable (IV/IM)"
        ),
        DrugClinicalInfo(
            genericName = "Trypsin and Chymotrypsin",
            brandNames = listOf("Chymoral", "Chymoral Forte", "Chymoheal", "Trypsin", "Chymotrypsin"),
            uses = "Proteolytic enzymes used to reduce post-operative inflammation, surgical swelling, and tissue edema, promoting faster recovery.",
            warnings = "Take on an empty stomach at least 30 minutes before meals. Contraindicated in severe liver/kidney damage and bleeding disorders.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Montelukast and Levocetirizine",
            brandNames = listOf("Montair LC", "Montek LC", "Monticope", "Telekast L", "Levocetirizine"),
            uses = "Dual-action leukotriene receptor antagonist and antihistamine for allergic rhinitis, upper respiratory inflammation, and post-nasal symptoms.",
            warnings = "May cause mild drowsiness or headache. Take preferably in the evening. Monitor for neuropsychiatric changes.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Cefixime",
            brandNames = listOf("Zifi", "Taxim-O", "Cefix", "Mahacef", "Suprax"),
            uses = "Third-generation cephalosporin antibiotic for respiratory infections, otitis media, pharyngitis, and uncomplicated UTIs.",
            warnings = "Contraindicated in cephalosporin allergy. Complete full treatment course. Take with or without food.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Amoxicillin and Clavulanate",
            brandNames = listOf("Augmentin", "Clavam", "Moxikind CV", "Amoxyclav", "Augmentin 625", "Clavam 625"),
            uses = "Broad-spectrum penicillin antibiotic with beta-lactamase inhibitor for bacterial infections (sinusitis, ear infections, respiratory, dental and skin infections).",
            warnings = "Contraindicated in penicillin allergy or prior amoxicillin/clavulanate liver injury. Complete full course. Take with meals.",
            defaultRoute = "Oral",
            strengths = listOf("625 mg", "375 mg", "1000 mg", "228 mg/5ml"),
            dosageForms = listOf("tablet", "syrup", "suspension"),
            sideEffects = "Diarrhea, nausea, vomiting, loose stools, skin rash, mild stomach cramps.",
            ocrSpellingVariations = listOf("augmentin 625", "clavam 625", "amoxyclav", "moxikind-cv", "augmentin", "auqmentin", "auqmentn", "augmentn", "auqmentn 625", "auqmentn 625my", "tab augmentin")
        ),
        DrugClinicalInfo(
            genericName = "Clonazepam",
            brandNames = listOf("Klonopin", "Rivotril", "Clonafit", "Zapiz", "Epitril"),
            uses = "Seizure disorders, panic disorder, and acute management of severe anxiety states.",
            warnings = "Boxed warning: Risks from concomitant use with opioids. Avoid alcohol. May cause significant somnolence and physical dependence; do not stop abruptly.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("rivotril", "rivotril 0.5", "rivotril 2", "clonafit")
        ),
        DrugClinicalInfo(
            genericName = "Escitalopram",
            brandNames = listOf("Lexapro", "Nexito", "Nexcital", "Cipralex", "Stalo"),
            uses = "Major depressive disorder and generalized anxiety disorder (GAD).",
            warnings = "Boxed warning: Increased risk of suicidal thoughts in children and young adults. Monitor for serotonin syndrome; do not discontinue abruptly.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("nexcital", "nexcital 10", "nexito", "nexito 10")
        ),
        DrugClinicalInfo(
            genericName = "Propranolol",
            brandNames = listOf("Inderal", "Indever", "Ciplar", "Betacap"),
            uses = "Hypertension, angina pectoris, cardiac arrhythmias, essential tremor, and migraine headache prophylaxis.",
            warnings = "Do not discontinue abruptly (rebound hypertension and angina risk). Contraindicated in bronchial asthma and severe sinus bradycardia.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("indever", "indever 10", "indever 40", "ciplar")
        ),
        DrugClinicalInfo(
            genericName = "Ceftriaxone",
            brandNames = listOf("Rocephin", "Monocef", "C-Tri", "Powercef", "Taxim"),
            uses = "Broad-spectrum third-generation cephalosporin for lower respiratory infections, meningitis, and surgical bacterial coverage.",
            warnings = "Contraindicated in patients with severe cephalosporin or penicillin hypersensitivity. Do not administer with calcium-containing IV solutions.",
            defaultRoute = "Injectable (IV/IM)",
            ocrSpellingVariations = listOf("ceftriaxone", "monocef", "c-tri")
        ),
        DrugClinicalInfo(
            genericName = "Ketorolac",
            brandNames = listOf("Toradol", "Rolac", "Ketorol", "Acular"),
            uses = "Short-term management (up to 5 days) of moderate-to-severe acute post-operative pain.",
            warnings = "Boxed warning: Risk of GI ulceration, bleeding, and renal injury. Maximum combined duration must not exceed 5 days.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("rolac", "rolac 10", "ketorol")
        ),
        DrugClinicalInfo(
            genericName = "Ondansetron",
            brandNames = listOf("Zofran", "Emeset", "Emistat", "Ondem", "Vomikind"),
            uses = "Prevention and treatment of nausea and vomiting associated with post-operative recovery, gastroenteritis, or chemotherapy.",
            warnings = "May cause mild headache or constipation. Caution in patients with congenital long QT syndrome.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("emistat", "emistat 4", "emeset", "ondem")
        ),
        DrugClinicalInfo(
            genericName = "Esomeprazole",
            brandNames = listOf("Nexium", "Nexum", "Nexpro", "Esomac"),
            uses = "Gastroesophageal reflux disease (GERD), healing and maintenance of erosive esophagitis, Zollinger-Ellison syndrome.",
            warnings = "Take at least 1 hour before eating. Prolonged use requires monitoring for hypomagnesemia and vitamin B12 malabsorption.",
            defaultRoute = "Oral",
            ocrSpellingVariations = listOf("nexum", "nexum 20", "nexum 40", "nexpro")
        ),
        DrugClinicalInfo(
            genericName = "Enzoflam",
            brandNames = listOf("Enzoflam", "Enzoflam-D", "Seradic-P", "Flanzen-P", "Zovera-D"),
            uses = "Triple-action anti-inflammatory, analgesic, and anti-edema tablet (Diclofenac + Paracetamol + Serratiopeptidase) for acute pain, tooth extraction/dental surgery, sports injuries, and severe swelling.",
            warnings = "Take strictly with or after meals with plenty of water. Contraindicated in active peptic ulcer, bleeding disorders, and severe kidney/liver disease. Avoid concurrent NSAIDs.",
            defaultRoute = "Oral",
            strengths = listOf("Tablet"),
            dosageForms = listOf("tablet"),
            sideEffects = "Nausea, heartburn, stomach discomfort, indigestion, mild dizziness.",
            ocrSpellingVariations = listOf("enzoflam", "tab enzoflam", "tab. enzoflam", "enzoflam tab", "enzoflam-d", "enzoflam 1-0-1")
        ),
        DrugClinicalInfo(
            genericName = "Pan-D",
            brandNames = listOf("Pan-D", "Pantocid-D", "Pantop-D", "Pan D", "Pantodac D", "Dompan"),
            uses = "Proton pump inhibitor + prokinetic combination (Pantoprazole + Domperidone) for GERD, acid reflux, gastritis, and preventing medication-induced nausea and gastric ulceration.",
            warnings = "Take 30-60 minutes before breakfast / morning meal on an empty stomach. Swallow whole; do not chew. Monitor magnesium on long-term use.",
            defaultRoute = "Oral",
            strengths = listOf("40 mg", "Pan-D 40"),
            dosageForms = listOf("capsule", "tablet"),
            sideEffects = "Headache, dry mouth, mild abdominal fullness, diarrhea, flatulence.",
            ocrSpellingVariations = listOf("pan-d", "pan d", "pand", "pantocid-d", "tab pan-d", "tab. pan-d", "cap pan-d", "pan-d 40", "pan d 40", "pan-d 40mg")
        ),
        DrugClinicalInfo(
            genericName = "Hexigel",
            brandNames = listOf("Hexigel", "Hexidine", "Clohex", "Rexidin", "Eludril", "Hexigel Gum Paint"),
            uses = "Broad-spectrum oral antiseptic and gum paint (Chlorhexidine Gluconate) for gingivitis, bleeding swollen gums, oral ulcers, and post-dental surgical gum healing.",
            warnings = "For topical application on gums only. Do not swallow. Avoid eating, drinking, or rinsing mouth for 15-30 minutes after application. Prolonged use may cause harmless, reversible tooth surface staining.",
            defaultRoute = "Topical (Oral Mucosa)",
            strengths = listOf("1% w/w"),
            dosageForms = listOf("gum paint", "gel", "mouthwash"),
            sideEffects = "Mild temporary tooth staining (removable by dental cleaning), bitter taste, mild transient gum tingling.",
            ocrSpellingVariations = listOf("hexigel", "hexigel gum paint", "hexigel massage", "hexidine", "adv hexigel", "adv: hexigel", "adv: hexigel gum paint massage")
        ),
        DrugClinicalInfo(
            genericName = "Ketorol-DT",
            brandNames = listOf("Ketorol", "Ketorol-DT", "Ketoflam"),
            uses = "Potent NSAID dispersible tablet for short-term relief of acute moderate to severe dental pain, toothache, and post-operative surgical pain.",
            warnings = "Dispersible tablet: dissolve in a tablespoon of water before swallowing. Maximum use 5 consecutive days. Contraindicated in GI bleeding, ulcer, and renal failure.",
            defaultRoute = "Oral",
            strengths = listOf("10 mg"),
            dosageForms = listOf("dispersible tablet"),
            sideEffects = "Nausea, dyspepsia, abdominal pain, headache, drowsiness.",
            ocrSpellingVariations = listOf("ketorol", "ketorol-dt", "ketorol dt", "tab ketorol")
        ),
        DrugClinicalInfo(
            genericName = "Clotrimazole",
            brandNames = listOf("Candid", "Candid Mouth Paint", "Canesten", "Surfaz"),
            uses = "Antifungal medication for oral candidiasis (oral thrush), angular stomatitis, and localized fungal infections.",
            warnings = "For topical oral application. Apply directly to lesions with clean cotton or applicator. Do not ingest large amounts.",
            defaultRoute = "Topical (Oral Mucosa)",
            strengths = listOf("1% w/v"),
            dosageForms = listOf("mouth paint", "cream", "lotion"),
            sideEffects = "Mild local irritation, stinging, or redness at application site.",
            ocrSpellingVariations = listOf("candid", "candid mouth paint", "clotrimazole mouth paint")
        ),
        DrugClinicalInfo(
            genericName = "Ondansetron",
            brandNames = listOf("Zofran", "Emeset", "Ondem", "Vomikind"),
            uses = "Prevention and management of nausea and vomiting induced by post-operative recovery, chemotherapy, or gastroenteritis.",
            warnings = "May cause headache, constipation, or QT interval prolongation. Caution in patients with underlying cardiac arrhythmias.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Aceclofenac",
            brandNames = listOf("Hifenac", "Zerodol", "Zerodol-P", "Zerodol-SP", "Aceclo"),
            uses = "NSAID analgesic and anti-inflammatory for acute pain, osteoarthritis, rheumatoid arthritis, and post-surgical pain.",
            warnings = "Take with or after food. Risk of gastrointestinal ulceration and renal impairment. Avoid in severe heart failure.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Diclofenac",
            brandNames = listOf("Voltaren", "Voveran", "Diclogesic", "Cataflam"),
            uses = "Potent NSAID for relief of acute pain, musculoskeletal disorders, migraine, and inflammatory conditions.",
            warnings = "Boxed warning: Increased risk of cardiovascular thrombotic events and GI bleeding. Take with food or milk.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Rabeprazole",
            brandNames = listOf("Aciphex", "Rablet", "Razo", "Happi", "Veloz"),
            uses = "Proton pump inhibitor for GERD, active duodenal ulcer, and eradication of H. pylori.",
            warnings = "Take 30 minutes before breakfast. Long-term use requires monitoring for hypomagnesemia and bone fracture risk.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Levofloxacin",
            brandNames = listOf("Levaquin", "L-Cin", "Levomac"),
            uses = "Fluoroquinolone antibiotic for severe community-acquired pneumonia, acute bacterial sinusitis, and complicated urinary tract infections.",
            warnings = "Boxed warning: Tendinitis, tendon rupture, and peripheral neuropathy risk. Do not take with antacids or iron supplements.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Metronidazole",
            brandNames = listOf("Flagyl", "Metrogyl"),
            uses = "Antibacterial and antiprotozoal agent for anaerobic bacterial infections, amoebiasis, giardiasis, and surgical prophylaxis.",
            warnings = "Strictly avoid alcohol during therapy and for 48 hours after (disulfiram-like reaction: severe nausea, vomiting, flushing).",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Glimepiride",
            brandNames = listOf("Amaryl", "Glimy", "Glimestar"),
            uses = "Sulfonylurea antidiabetic for type 2 diabetes mellitus to stimulate pancreatic insulin release.",
            warnings = "High risk of hypoglycemia (low blood sugar), especially if meals are skipped or delayed. Take with breakfast.",
            defaultRoute = "Oral"
        ),
        DrugClinicalInfo(
            genericName = "Moxifloxacin",
            brandNames = listOf("Vigamox", "Moxicip", "Milflox", "Mahaflox", "Avelox"),
            uses = "Bacterial conjunctivitis (eye infection), corneal ulcers, and respiratory bacterial infections.",
            warnings = "Ophthalmic: Do not wear contact lenses during infection; complete full 7-day course. Systemic: Boxed warning for tendinitis and CNS effects.",
            defaultRoute = "Ophthalmic/Otic Drops",
            strengths = listOf("0.5%", "400 mg"),
            dosageForms = listOf("eye drops", "tablet"),
            sideEffects = "Transient eye irritation, stinging, conjunctival redness, dry eyes.",
            contraindications = "Hypersensitivity to fluoroquinolones.",
            ocrSpellingVariations = listOf("moxifloxacin eye drops", "vigamox", "moxicip", "moxicip eye drops", "milflox", "moxifloxacn")
        ),
        DrugClinicalInfo(
            genericName = "Carboxymethylcellulose",
            brandNames = listOf("Refresh Tears", "Celluvisc", "Refresh Plus", "LubiTears", "EcoTears", "Tears Plus"),
            uses = "Ocular lubricant for the temporary relief of dry eyes, ocular burning, irritation, and discomfort from environmental exposure or digital strain.",
            warnings = "Do not touch dropper tip to eye or any surface to prevent bacterial contamination. Replace cap immediately.",
            defaultRoute = "Ophthalmic/Otic Drops",
            strengths = listOf("0.5%", "1.0%"),
            dosageForms = listOf("eye drops", "ophthalmic gel"),
            sideEffects = "Temporary mild blurring of vision immediately following instillation.",
            contraindications = "Hypersensitivity to carboxymethylcellulose sodium.",
            ocrSpellingVariations = listOf("refresh tears", "celluvisc", "lubitears", "carboxymethylcellulose eye drops", "cmc eye drops")
        ),
        DrugClinicalInfo(
            genericName = "Clonazepam",
            brandNames = listOf("Rivotril", "Klonopin", "Clonafit", "Zapiz"),
            uses = "Benzodiazepine for panic disorder, anxiety, and adjunctive treatment of seizure disorders.",
            warnings = "Boxed warning: Concomitant use with opioids may result in profound sedation, respiratory depression, coma, and death. High dependency risk.",
            defaultRoute = "Oral",
            strengths = listOf("0.25 mg", "0.5 mg", "1 mg", "2 mg"),
            dosageForms = listOf("tablet", "orally disintegrating tablet"),
            sideEffects = "Drowsiness, ataxia, fatigue, memory impairment, dizziness.",
            contraindications = "Significant hepatic impairment; acute narrow-angle glaucoma.",
            ocrSpellingVariations = listOf("rivotril", "klonopin", "clonafit", "clonazepam 0.5")
        ),
        DrugClinicalInfo(
            genericName = "Escitalopram",
            brandNames = listOf("Lexapro", "Cipralex", "Nexito", "Nexcital", "Stalopam"),
            uses = "Selective serotonin reuptake inhibitor (SSRI) for major depressive disorder and generalized anxiety disorder.",
            warnings = "Boxed warning: Increased risk of suicidal thoughts in pediatric and young adult patients. Risk of serotonin syndrome. Do not stop abruptly.",
            defaultRoute = "Oral",
            strengths = listOf("5 mg", "10 mg", "20 mg"),
            dosageForms = listOf("tablet", "oral solution"),
            sideEffects = "Nausea, insomnia, ejaculation disorder, fatigue, somnolence, increased sweating.",
            contraindications = "Concomitant use with MAO inhibitors or pimozide.",
            ocrSpellingVariations = listOf("nexcital", "nexito", "lexapro", "cipralex", "escitalopram 10")
        ),
        DrugClinicalInfo(
            genericName = "Propranolol",
            brandNames = listOf("Inderal", "Indever", "Ciplar", "Inderen"),
            uses = "Nonselective beta-blocker for hypertension, angina pectoris, cardiac arrhythmias, essential tremor, and migraine prophylaxis.",
            warnings = "Boxed warning: Abrupt cessation can exacerbate angina and cause myocardial infarction. Taper gradually. Caution in asthma/COPD.",
            defaultRoute = "Oral",
            strengths = listOf("10 mg", "20 mg", "40 mg", "80 mg"),
            dosageForms = listOf("tablet", "extended-release capsule"),
            sideEffects = "Bradycardia, fatigue, cold extremities, sleep disturbances, postural dizziness.",
            contraindications = "Cardiogenic shock, sinus bradycardia, second- or third-degree heart block, bronchial asthma.",
            ocrSpellingVariations = listOf("indever", "inderen", "inderal", "ciplar", "propranolol 40")
        )
    )

    // Common conversational, institutional, and examination tokens that MUST NEVER be matched as medicines
    private val NON_DRUG_COMMON_WORDS = setOf(
        "happiness", "happy", "wishing", "welcome", "compliments", "regards", "thank", "thanks",
        "serving", "service", "care", "eye", "eyes", "vision", "acuity", "refraction", "tonometry",
        "pressure", "slit", "lamp", "fundus", "cornea", "lens", "retina", "macula", "pupil",
        "normal", "abnormal", "distance", "near", "reading", "glasses", "spectacles", "chart",
        "examination", "report", "hospital", "clinic", "healthcare", "center", "centre", "meenakshi",
        "patient", "doctor", "history", "advice", "review", "findings", "investigation", "tests",
        "morning", "afternoon", "night", "food", "meals", "water", "daily", "days", "weeks", "months"
    )

    fun getAllCatalogueDrugs(): List<DrugClinicalInfo> = DRUG_DATABASE

    /**
     * Find clinical drug information by matching name against generic or brand names.
     * Uses strict whole-word boundary matching and explicit negative filtering.
     * Unsafe substring matching is strictly prohibited to prevent false positives like
     * "With Happiness" matching "Happi" (Rabeprazole).
     */
    fun findDrugInfo(rawName: String): DrugClinicalInfo? {
        val cleanName = rawName.trim().lowercase(Locale.ROOT)
        if (cleanName.length < 3) return null

        val stopWords = setOf("tab", "cap", "syr", "inj", "the", "and", "for", "age", "sex", "day", "date", "dr", "pt", "null", "with")
        if (stopWords.contains(cleanName)) return null

        // Check if input is a known non-drug word or institutional phrase
        if (NON_DRUG_COMMON_WORDS.contains(cleanName)) return null
        val tokens = cleanName.split(Regex("""[^a-zA-Z0-9]+""")).filter { it.isNotBlank() }
        if (tokens.isNotEmpty() && tokens.all { NON_DRUG_COMMON_WORDS.contains(it) || stopWords.contains(it) }) {
            return null
        }

        // 1. Exact match on generic or brand names
        for (drug in DRUG_DATABASE) {
            if (cleanName == drug.genericName.lowercase(Locale.ROOT)) return drug
            for (brand in drug.brandNames) {
                if (cleanName == brand.lowercase(Locale.ROOT)) return drug
            }
        }

        // 2. Strict whole-word token boundary matching (e.g. "Tab Augmentin 625" -> matches "augmentin")
        // NEVER matches a substring inside another word (e.g. "happi" inside "happiness" is strictly prevented)
        for (drug in DRUG_DATABASE) {
            val genLower = drug.genericName.lowercase(Locale.ROOT)
            if (matchesWholeWord(cleanName, genLower)) return drug
            for (brand in drug.brandNames) {
                val bLower = brand.lowercase(Locale.ROOT)
                if (matchesWholeWord(cleanName, bLower)) return drug
            }
        }

        // 3. Exact word match on individual clean tokens (min 4 characters, excluding non-drug words)
        for (token in tokens) {
            if (token.length < 4 || NON_DRUG_COMMON_WORDS.contains(token) || stopWords.contains(token)) continue
            for (drug in DRUG_DATABASE) {
                val genLower = drug.genericName.lowercase(Locale.ROOT)
                if (token == genLower || genLower.split(" ").any { it == token }) {
                    return drug
                }
                for (brand in drug.brandNames) {
                    val bLower = brand.lowercase(Locale.ROOT)
                    if (token == bLower || bLower.split(" ").any { it == token }) {
                        return drug
                    }
                }
            }
        }

        // 4. Strict match against known OCR spelling variations
        for (drug in DRUG_DATABASE) {
            for (variation in drug.ocrSpellingVariations) {
                val varLower = variation.lowercase(Locale.ROOT)
                if (cleanName == varLower || matchesWholeWord(cleanName, varLower)) {
                    return drug
                }
            }
        }

        return null
    }

    /**
     * Normalizes a raw OCR extracted medicine name into canonical form.
     * If matched in verified clinical database, returns the standard generic name.
     */
    fun normalizeMedicineName(rawName: String): String {
        val info = findDrugInfo(rawName)
        return info?.genericName ?: rawName.trim().replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    fun matchesWholeWord(text: String, target: String): Boolean {
        if (target.isBlank() || text.isBlank()) return false
        // Word boundary regex ensures target is surrounded by word boundaries, preventing inside-word matches
        val pattern = Regex("""\b${Regex.escape(target)}\b""", RegexOption.IGNORE_CASE)
        return pattern.containsMatchIn(text)
    }

    /**
     * Checks if a candidate token or name matches any known medication.
     */
    fun isKnownMedicine(name: String): Boolean {
        return findDrugInfo(name) != null
    }

    /**
     * Returns fallback clinical uses when drug is not in local knowledge base.
     */
    fun getFallbackUses(): String =
        "Prescription medication (Consult physician or pharmacist for clinical indication)"

    /**
     * Returns fallback clinical warnings when drug is not in local knowledge base.
     */
    fun getFallbackWarnings(): String =
        "Take strictly as prescribed. Check for allergies, adverse effects, or interactions with other medications."

    /**
     * Translates medical diagnoses and surgical procedures into clear, patient-friendly explanations.
     */
    fun getDiagnosisExplanation(diagnosis: String?, surgery: String?): String? {
        val parts = mutableListOf<String>()
        val diagLower = diagnosis?.lowercase(Locale.ROOT).orEmpty()
        val surgLower = surgery?.lowercase(Locale.ROOT).orEmpty()

        if (diagLower.contains("otitis") || diagLower.contains("csom") || diagLower.contains("ear")) {
            parts.add("Chronic Otitis Media: Long-standing inflammation or infection of the middle ear and mastoid bone, often associated with eardrum perforation and ear discharge.")
        } else if (diagLower.contains("tonsil")) {
            parts.add("Tonsillitis: Inflammation of the pharyngeal tonsils, commonly presenting with sore throat, difficulty swallowing, and fever.")
        } else if (diagLower.contains("diabetes")) {
            parts.add("Type 2 Diabetes: A chronic metabolic condition where the body does not use insulin effectively, requiring medication and lifestyle modifications.")
        } else if (diagLower.contains("hypertension") || diagLower.contains("bp")) {
            parts.add("Hypertension: Elevated arterial blood pressure that requires steady medication adherence to prevent cardiovascular complications.")
        } else if (diagLower.contains("bronchitis")) {
            parts.add("Bronchitis: Inflammation of the bronchial airways causing cough, mucus production, and chest discomfort.")
        }

        if (surgLower.contains("mastoidectomy") || surgLower.contains("tympanoplasty")) {
            parts.add("Cortical Mastoidectomy + Tympanoplasty: Surgical clearing of infected mastoid air cells behind the ear combined with reconstruction and repair of the eardrum to restore hearing and prevent recurrent infection.")
        } else if (surgLower.contains("tonsillectomy")) {
            parts.add("Tonsillectomy: Surgical removal of infected or hypertrophied tonsils.")
        } else if (surgLower.contains("appendectomy")) {
            parts.add("Appendectomy: Surgical removal of an inflamed or infected appendix.")
        }

        return if (parts.isNotEmpty()) parts.joinToString("\n\n") else null
    }
}
