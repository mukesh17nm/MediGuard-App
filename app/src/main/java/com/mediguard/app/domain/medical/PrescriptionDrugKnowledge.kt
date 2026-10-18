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
    val defaultRoute: String = "Oral"
) : Serializable

object PrescriptionDrugKnowledge {

    private val DRUG_DATABASE = listOf(
        DrugClinicalInfo(
            genericName = "Metformin",
            brandNames = listOf("Glucophage", "Fortamet", "Glumetza", "Glycomet", "Riomet"),
            uses = "Type 2 diabetes mellitus management, glycemic control, insulin sensitivity improvement.",
            warnings = "Take with meals to minimize GI distress. Boxed warning for lactic acidosis; avoid excessive alcohol. Monitor renal function.",
            defaultRoute = "Oral"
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
            brandNames = listOf("Protonix", "Pantocid", "Pan 40", "Pantodac"),
            uses = "Gastroesophageal reflux disease (GERD), acid peptic disorders, Zollinger-Ellison syndrome, erosive gastritis.",
            warnings = "Take 30 minutes before breakfast. Prolonged use requires monitoring for hypomagnesemia and fracture risk.",
            defaultRoute = "Oral"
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
            brandNames = listOf("Acetaminophen", "Tylenol", "Dolo", "Dolo 650", "Crocin", "Calpol", "Panadol"),
            uses = "Mild-to-moderate pain relief (headache, body ache, toothache) and antipyretic (fever reduction).",
            warnings = "Maximum 4000mg per 24 hours. Hepatotoxicity (severe liver injury) risk with excessive dose or chronic alcohol consumption.",
            defaultRoute = "Oral"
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
            brandNames = listOf("Ecosprin", "Bayer", "Disprin", "Bufferin"),
            uses = "Secondary prevention of cardiovascular events, ischemic stroke prophylaxis, antiplatelet therapy, analgesic.",
            warnings = "Risk of GI ulceration and bleeding. Contraindicated in children with viral infections due to Reye's syndrome risk.",
            defaultRoute = "Oral"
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
        )
    )

    /**
     * Find clinical drug information by matching name against generic or brand names.
     */
    fun findDrugInfo(rawName: String): DrugClinicalInfo? {
        val cleanName = rawName.trim().lowercase(Locale.ROOT)
        if (cleanName.length < 3) return null

        // 1. Direct or substring match on generic name
        for (drug in DRUG_DATABASE) {
            val genericLower = drug.genericName.lowercase(Locale.ROOT)
            if (cleanName.contains(genericLower) || genericLower.contains(cleanName)) {
                return drug
            }
        }

        // 2. Match on brand names
        for (drug in DRUG_DATABASE) {
            for (brand in drug.brandNames) {
                val brandLower = brand.lowercase(Locale.ROOT)
                if (cleanName.contains(brandLower) || brandLower.contains(cleanName)) {
                    return drug
                }
            }
        }

        return null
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
}
