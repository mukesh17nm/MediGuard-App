@file:Suppress("UNUSED_PARAMETER")
package com.mediguard.app.util

import com.mediguard.app.domain.model.LabFlag
import com.mediguard.app.domain.model.LabMeasurement
import com.mediguard.app.domain.model.MedicalDocumentType
import com.mediguard.app.domain.model.MedicalReportDetails
import java.util.Locale

/**
 * Intelligent parser and clinical summarizer for diverse medical documents:
 * - Blood Tests (CBC, Lipid Profile, Blood Glucose, HbA1c, LFT, KFT, Thyroid, Vitamins)
 * - Urine Tests (Routine & Microscopy, Culture)
 * - Imaging Reports (X-ray, CT Scan, MRI, Ultrasound / USG, ECG, Echocardiogram)
 * - Discharge Summaries
 * - General Clinical & Pathology Reports
 */
object MedicalReportParser {

    data class ReferenceStandard(
        val name: String,
        val aliases: List<String>,
        val min: Double,
        val max: Double,
        val unit: String,
        val lowMeaning: String,
        val highMeaning: String
    )

    private val STANDARD_LAB_REFERENCES = listOf(
        // Hematology / CBC
        ReferenceStandard(
            name = "Hemoglobin (Hb)",
            aliases = listOf("hemoglobin", "haemoglobin", "hb", "hgb"),
            min = 12.0, max = 17.5, unit = "g/dL",
            lowMeaning = "Indicates anemia (low red blood cells/oxygen capacity), often causing fatigue and weakness.",
            highMeaning = "Indicates polycythemia or dehydration, increasing blood viscosity."
        ),
        ReferenceStandard(
            name = "Total WBC Count (TLC)",
            aliases = listOf("total leucocyte count", "total leukocyte count", "tlc", "wbc", "white blood cells", "total wbc"),
            min = 4000.0, max = 11000.0, unit = "/cu.mm",
            lowMeaning = "Leukopenia (low white blood cell count); may indicate immunosuppression or viral infection.",
            highMeaning = "Leukocytosis; commonly points to an acute infection, bacterial inflammation, or immune stress."
        ),
        ReferenceStandard(
            name = "Platelet Count",
            aliases = listOf("platelet count", "platelets", "plt"),
            min = 150000.0, max = 450000.0, unit = "/cu.mm",
            lowMeaning = "Thrombocytopenia (low platelets); increases tendency for bruising or bleeding.",
            highMeaning = "Thrombocytosis; may be reactive to inflammation, iron deficiency, or infection."
        ),
        ReferenceStandard(
            name = "RBC Count",
            aliases = listOf("rbc count", "red blood cell count", "total rbc", "rbc"),
            min = 4.0, max = 6.0, unit = "mill/cu.mm",
            lowMeaning = "Indicates reduced red blood cell production or blood loss.",
            highMeaning = "Elevated red blood cell count, seen in chronic hypoxia or dehydration."
        ),
        ReferenceStandard(
            name = "Packed Cell Volume (PCV / Hematocrit)",
            aliases = listOf("packed cell volume", "pcv", "hematocrit", "hct"),
            min = 36.0, max = 50.0, unit = "%",
            lowMeaning = "Low volume fraction of red blood cells, confirming anemia.",
            highMeaning = "Elevated hematocrit; indicates blood concentration, hemoconcentration, or dehydration."
        ),
        ReferenceStandard(
            name = "Erythrocyte Sedimentation Rate (ESR)",
            aliases = listOf("erythrocyte sedimentation rate", "esr"),
            min = 0.0, max = 20.0, unit = "mm/hr",
            lowMeaning = "Normal baseline rate.",
            highMeaning = "Nonspecific marker of systemic inflammation, infection, or autoimmune activity."
        ),

        // Glucose & Diabetes
        ReferenceStandard(
            name = "Fasting Blood Sugar (FBS)",
            aliases = listOf("fasting blood sugar", "fbs", "fasting blood glucose", "glucose fasting"),
            min = 70.0, max = 100.0, unit = "mg/dL",
            lowMeaning = "Hypoglycemia (low blood sugar); may cause shakiness, sweating, or dizziness.",
            highMeaning = "Hyperglycemia; values between 100-125 mg/dL suggest prediabetes; >= 126 mg/dL indicates diabetes."
        ),
        ReferenceStandard(
            name = "Postprandial Blood Sugar (PPBS)",
            aliases = listOf("post prandial blood sugar", "ppbs", "post-prandial blood glucose", "glucose pp", "post prandial glucose"),
            min = 70.0, max = 140.0, unit = "mg/dL",
            lowMeaning = "Low post-meal blood sugar levels.",
            highMeaning = "Elevated post-meal blood sugar (values >= 140 mg/dL indicate impaired glucose tolerance or diabetes)."
        ),
        ReferenceStandard(
            name = "Random Blood Sugar (RBS)",
            aliases = listOf("random blood sugar", "rbs", "random blood glucose", "glucose random"),
            min = 70.0, max = 140.0, unit = "mg/dL",
            lowMeaning = "Hypoglycemia (abnormally low blood sugar).",
            highMeaning = "Hyperglycemia (blood sugar exceeding 140 mg/dL warrants formal fasting glucose/HbA1c testing)."
        ),
        ReferenceStandard(
            name = "HbA1c (Glycated Hemoglobin)",
            aliases = listOf("hba1c", "glycated hemoglobin", "glycosylated hemoglobin", "a1c"),
            min = 4.0, max = 5.6, unit = "%",
            lowMeaning = "Lower end of normal range.",
            highMeaning = "Elevated 3-month average blood glucose; 5.7%-6.4% indicates prediabetes; >= 6.5% indicates diabetes mellitus."
        ),

        // Lipid Profile
        ReferenceStandard(
            name = "Total Cholesterol",
            aliases = listOf("total cholesterol", "serum cholesterol", "cholesterol total"),
            min = 125.0, max = 200.0, unit = "mg/dL",
            lowMeaning = "Very low cholesterol, rarely of clinical concern unless severely malnourished.",
            highMeaning = "Hypercholesterolemia; elevated levels contribute to arterial plaque buildup and cardiovascular risk."
        ),
        ReferenceStandard(
            name = "HDL Cholesterol (Good)",
            aliases = listOf("hdl cholesterol", "hdl", "high density lipoprotein", "good cholesterol"),
            min = 40.0, max = 60.0, unit = "mg/dL",
            lowMeaning = "Low protective HDL cholesterol, which is an independent risk factor for coronary artery disease.",
            highMeaning = "Optimal protective level of cardio-protective HDL cholesterol."
        ),
        ReferenceStandard(
            name = "LDL Cholesterol (Bad)",
            aliases = listOf("ldl cholesterol", "ldl", "low density lipoprotein", "bad cholesterol"),
            min = 50.0, max = 100.0, unit = "mg/dL",
            lowMeaning = "Optimal low atherogenic lipoprotein level.",
            highMeaning = "Elevated LDL atherogenic cholesterol (levels above 100-130 mg/dL increase atherosclerotic risk)."
        ),
        ReferenceStandard(
            name = "Serum Triglycerides",
            aliases = listOf("serum triglycerides", "triglycerides", "tg"),
            min = 50.0, max = 150.0, unit = "mg/dL",
            lowMeaning = "Low circulating blood triglycerides.",
            highMeaning = "Hypertriglyceridemia; levels above 150 mg/dL increase cardiovascular and metabolic risk."
        ),

        // Liver Function Test (LFT)
        ReferenceStandard(
            name = "Serum Bilirubin (Total)",
            aliases = listOf("total bilirubin", "serum bilirubin", "bilirubin total", "s. bilirubin"),
            min = 0.2, max = 1.2, unit = "mg/dL",
            lowMeaning = "Normal physiological range.",
            highMeaning = "Hyperbilirubinemia; can cause visible jaundice (yellowing of eyes/skin), indicating liver or bile duct dysfunction."
        ),
        ReferenceStandard(
            name = "SGPT / ALT (Alanine Aminotransferase)",
            aliases = listOf("sgpt", "alt", "alanine aminotransferase", "alanine transaminase"),
            min = 7.0, max = 56.0, unit = "U/L",
            lowMeaning = "Normal liver enzyme level.",
            highMeaning = "Elevated liver enzyme; highly specific indicator of acute or ongoing hepatic inflammation/liver cell injury."
        ),
        ReferenceStandard(
            name = "SGOT / AST (Aspartate Aminotransferase)",
            aliases = listOf("sgot", "ast", "aspartate aminotransferase", "aspartate transaminase"),
            min = 10.0, max = 40.0, unit = "U/L",
            lowMeaning = "Normal liver enzyme level.",
            highMeaning = "Elevated enzyme; points to hepatic cellular stress, heart muscle stress, or strenuous muscle breakdown."
        ),
        ReferenceStandard(
            name = "Alkaline Phosphatase (ALP)",
            aliases = listOf("alkaline phosphatase", "alp", "alk phos"),
            min = 44.0, max = 147.0, unit = "U/L",
            lowMeaning = "Normal baseline level.",
            highMeaning = "Elevated ALP suggests bile duct obstruction, biliary stasis, or active bone remodeling."
        ),
        ReferenceStandard(
            name = "Serum Albumin",
            aliases = listOf("serum albumin", "albumin"),
            min = 3.5, max = 5.0, unit = "g/dL",
            lowMeaning = "Hypoalbuminemia; indicates liver synthetic impairment, renal protein loss, or chronic malnourishment.",
            highMeaning = "Elevated albumin, most commonly a sign of dehydration."
        ),

        // Kidney Function Test (KFT / RFT)
        ReferenceStandard(
            name = "Serum Creatinine",
            aliases = listOf("serum creatinine", "creatinine", "s. creatinine"),
            min = 0.6, max = 1.3, unit = "mg/dL",
            lowMeaning = "Low creatinine, commonly related to low muscle mass.",
            highMeaning = "Elevated creatinine; key indicator of reduced glomerular filtration and impaired kidney clearance."
        ),
        ReferenceStandard(
            name = "Blood Urea",
            aliases = listOf("blood urea", "urea"),
            min = 15.0, max = 45.0, unit = "mg/dL",
            lowMeaning = "Low blood urea, occasionally seen in low-protein diets or severe liver disease.",
            highMeaning = "Azotemia; indicates renal insufficiency, dehydration, or upper GI bleeding."
        ),
        ReferenceStandard(
            name = "Serum Uric Acid",
            aliases = listOf("serum uric acid", "uric acid"),
            min = 3.5, max = 7.2, unit = "mg/dL",
            lowMeaning = "Low uric acid, rarely of clinical significance.",
            highMeaning = "Hyperuricemia; increases risk of painful gouty arthritis and kidney stone formation."
        ),
        ReferenceStandard(
            name = "Serum Sodium (Na+)",
            aliases = listOf("serum sodium", "sodium", "na+"),
            min = 135.0, max = 145.0, unit = "mEq/L",
            lowMeaning = "Hyponatremia; can cause confusion, headache, nausea, and fluid imbalance.",
            highMeaning = "Hypernatremia; indicates dehydration or excessive salt retention."
        ),
        ReferenceStandard(
            name = "Serum Potassium (K+)",
            aliases = listOf("serum potassium", "potassium", "k+"),
            min = 3.5, max = 5.1, unit = "mEq/L",
            lowMeaning = "Hypokalemia; critical electrolyte deficit causing muscle cramps, weakness, and cardiac arrhythmias.",
            highMeaning = "Hyperkalemia; critical electrolyte excess causing muscle weakness and dangerous cardiac arrhythmias."
        ),

        // Thyroid Function
        ReferenceStandard(
            name = "Thyroid Stimulating Hormone (TSH)",
            aliases = listOf("thyroid stimulating hormone", "tsh", "s. tsh"),
            min = 0.4, max = 4.5, unit = "uIU/mL",
            lowMeaning = "Suppressed TSH; suggests hyperthyroidism (overactive thyroid) or thyroid medication excess.",
            highMeaning = "Elevated TSH; key diagnostic indicator of primary hypothyroidism (underactive thyroid gland)."
        ),

        // Vitals & Blood Pressure
        ReferenceStandard(
            name = "Systolic Blood Pressure (SBP)",
            aliases = listOf("systolic blood pressure", "systolic bp", "systolic", "sbp"),
            min = 90.0, max = 120.0, unit = "mmHg",
            lowMeaning = "Hypotension (low systolic pressure); can cause lightheadedness, dizziness, or fainting.",
            highMeaning = "Elevated systolic blood pressure; >= 130 mmHg indicates stage 1 hypertension; >= 140 mmHg indicates stage 2 hypertension requiring clinical review and sodium reduction."
        ),
        ReferenceStandard(
            name = "Diastolic Blood Pressure (DBP)",
            aliases = listOf("diastolic blood pressure", "diastolic bp", "diastolic", "dbp"),
            min = 60.0, max = 80.0, unit = "mmHg",
            lowMeaning = "Low diastolic arterial pressure.",
            highMeaning = "Elevated diastolic pressure; >= 80 mmHg indicates stage 1 hypertension; >= 90 mmHg indicates stage 2 hypertension."
        ),
        ReferenceStandard(
            name = "Pulse / Heart Rate",
            aliases = listOf("pulse rate", "heart rate", "pulse", "pr"),
            min = 60.0, max = 100.0, unit = "bpm",
            lowMeaning = "Bradycardia (resting heart rate below 60 bpm).",
            highMeaning = "Tachycardia (elevated resting heart rate above 100 bpm)."
        )
    )

    fun determineDocumentType(rawText: String): MedicalDocumentType {
        val lower = rawText.lowercase(Locale.ROOT)
        return when {
            // 1. Discharge Summary
            lower.contains("discharge summary") || lower.contains("discharge slip") ||
                (lower.contains("date of discharge") && lower.contains("date of admission")) ->
                MedicalDocumentType.DISCHARGE_SUMMARY

            // 2. Imaging & Radiology Reports
            lower.contains("radiology report") || lower.contains("x-ray") || lower.contains("xray") ||
                lower.contains("ct scan") || lower.contains("computed tomography") ||
                lower.contains("magnetic resonance") || lower.contains("mri") ||
                lower.contains("ultrasonography") || lower.contains("ultrasound") || lower.contains("usg") ||
                lower.contains("echocardiography") || lower.contains("2d echo") || lower.contains("ecg report") ->
                MedicalDocumentType.IMAGING_REPORT

            // 3. Urine Test Reports
            lower.contains("urine routine") || lower.contains("urinalysis") || lower.contains("urine analysis") ||
                lower.contains("urine complete") || lower.contains("urine r/m") || lower.contains("pus cells") && lower.contains("epithelial cells") ->
                MedicalDocumentType.URINE_TEST

            // 4. Blood Tests & Biochemistry
            lower.contains("complete blood count") || lower.contains("cbc") || lower.contains("hematology") ||
                lower.contains("lipid profile") || lower.contains("liver function test") || lower.contains("lft") ||
                lower.contains("kidney function test") || lower.contains("kft") || lower.contains("rft") ||
                lower.contains("hba1c") || lower.contains("blood sugar") || lower.contains("fasting blood glucose") ||
                lower.contains("pathology report") || lower.contains("biochemistry report") ->
                MedicalDocumentType.BLOOD_TEST

            // 5. Ophthalmology / Eye Examination
            lower.contains("visual acuity") || lower.contains("refraction") || lower.contains("tonometry") ||
                lower.contains("slit lamp") || lower.contains("fundus") || lower.contains("eye hospital") ->
                MedicalDocumentType.MEDICAL_EXAMINATION

            // 6. Referral Note
            lower.contains("referral note") || lower.contains("referral letter") || lower.contains("referred to") ->
                MedicalDocumentType.REFERRAL_NOTE

            // 7. General Lab / Pathology
            lower.contains("reference range") || lower.contains("laboratory report") || lower.contains("lab report") ->
                MedicalDocumentType.LABORATORY_REPORT

            // 8. Prescription
            lower.contains("rx") || lower.contains("prescription") || lower.contains("prescribed") ||
                lower.contains("tab.") || lower.contains("cap.") ->
                MedicalDocumentType.PRESCRIPTION

            else -> MedicalDocumentType.PRESCRIPTION
        }
    }

    /**
     * Parses the raw OCR text into structured report details adhering to the 5 mandatory clinical sections:
     * Section A: Simple-language summary
     * Section B: Key findings (Normal / High / Low with reference intervals and units)
     * Section C: Prescription explanation (if medications prescribed)
     * Section D: What patient should understand & doctor follow-ups
     * Section E: Important limitations & uncertainties
     */
    fun parseMedicalReport(rawText: String, docType: MedicalDocumentType): MedicalReportDetails {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        val labFindings = mutableListOf<LabMeasurement>()
        val keyObservations = mutableListOf<String>()
        val patientActionPlan = mutableListOf<String>()
        val limitations = mutableListOf<String>()
        var impression: String? = null
        var modality: String? = null

        when (docType) {
            MedicalDocumentType.BLOOD_TEST, MedicalDocumentType.LABORATORY_REPORT -> {
                extractBloodTestFindings(lines, labFindings)
                buildBloodTestSummaryAndActions(labFindings, patientActionPlan, limitations)
            }
            MedicalDocumentType.URINE_TEST -> {
                extractUrineTestFindings(lines, labFindings, keyObservations)
                buildUrineTestSummaryAndActions(labFindings, keyObservations, patientActionPlan, limitations)
            }
            MedicalDocumentType.IMAGING_REPORT -> {
                modality = extractImagingModality(rawText)
                impression = extractImpression(lines)
                extractImagingObservations(lines, keyObservations)
                buildImagingSummaryAndActions(modality, impression, keyObservations, patientActionPlan, limitations)
            }
            MedicalDocumentType.DISCHARGE_SUMMARY -> {
                buildDischargeSummarySections(lines, keyObservations, patientActionPlan, limitations)
            }
            else -> {
                // General document extraction
                extractBloodTestFindings(lines, labFindings)
                if (labFindings.isEmpty()) {
                    extractImagingObservations(lines, keyObservations)
                }
            }
        }

        // Section A: Generate Plain-English Simple Summary
        val simpleSummary = generateSimpleSummary(docType, labFindings, keyObservations, impression, modality)

        // Dietary & Lifestyle Advice (Things to Avoid & Natural Remedies)
        val thingsToAvoid = buildReportThingsToAvoid(labFindings, docType)
        val naturalRemedies = buildReportNaturalRemedies(labFindings, docType)

        // Universal clinical limitations
        if (limitations.isEmpty()) {
            limitations.add("Laboratory and imaging results must always be interpreted in the context of your complete medical history and physical examination.")
            limitations.add("Reference ranges may vary slightly between different clinical laboratories and equipment calibrations.")
            limitations.add("Never initiate, modify, or stop any medication without direct clinical guidance from your treating healthcare provider.")
        }

        return MedicalReportDetails(
            documentType = docType,
            simpleSummary = simpleSummary,
            labFindings = labFindings,
            keyObservations = keyObservations,
            prescriptionExplanation = null, // Populated alongside medicines in PrescriptionSummary
            patientActionPlan = patientActionPlan,
            limitationsAndUncertainties = limitations,
            thingsToAvoid = thingsToAvoid,
            naturalRemedies = naturalRemedies,
            modality = modality,
            impression = impression,
            rawTextSnippet = rawText.take(1000)
        )
    }

    private fun buildReportThingsToAvoid(findings: List<LabMeasurement>, docType: MedicalDocumentType): List<String> {
        val avoidList = mutableListOf<String>()

        val highSugar = findings.any { (it.testName.contains("Sugar") || it.testName.contains("HbA1c")) && it.flag == LabFlag.HIGH }
        val highBp = findings.any { (it.testName.contains("Blood Pressure") || it.testName.contains("Systolic")) && it.flag == LabFlag.HIGH }
        val highLipids = findings.any { (it.testName.contains("Cholesterol") || it.testName.contains("Triglycerides") || it.testName.contains("LDL")) && it.flag == LabFlag.HIGH }
        val lowHb = findings.any { it.testName.contains("Hemoglobin") && it.flag == LabFlag.LOW }
        val highUric = findings.any { it.testName.contains("Uric Acid") && it.flag == LabFlag.HIGH }

        if (highSugar) {
            avoidList.add("**Refined Sugars & Bakery Products:** Avoid white sugar, sweets, sodas, packaged juices, maida, and cakes that cause rapid glucose surges.")
            avoidList.add("**Erratic Meal Timings:** Avoid skipping breakfast or fasting irregularly without consulting your diabetologist.")
        }
        if (highBp) {
            avoidList.add("**Excess Dietary Sodium:** Limit salt to under 5g daily; avoid pickles, papads, canned salted broths, and salted fried snacks.")
            avoidList.add("**Tobacco & Heavy Caffeine:** Avoid smoking, chewing tobacco, and energy drinks which stiffen arteries.")
        }
        if (highLipids) {
            avoidList.add("**Trans Fats & Deep-Fried Foods:** Avoid vanaspati ghee, repeatedly heated cooking oil, processed meats, and fatty fast foods.")
        }
        if (lowHb) {
            avoidList.add("**Tea or Coffee Immediately with Meals:** Avoid drinking tea/coffee within 1 hour of meals as tannins inhibit dietary iron absorption.")
        }
        if (highUric) {
            avoidList.add("**High Purine Foods & Alcohol:** Avoid red meats, organ meats, beer, and high-fructose corn syrups.")
        }

        if (avoidList.isEmpty()) {
            avoidList.add("**Unprescribed Self-Medication:** Avoid taking over-the-counter painkillers (NSAIDs) or unregulated herbal tonics without medical clearance.")
            avoidList.add("**Sedentary Habits:** Avoid prolonged uninterrupted sitting; stay active with periodic light movement.")
        }

        return avoidList
    }

    private fun buildReportNaturalRemedies(findings: List<LabMeasurement>, docType: MedicalDocumentType): List<String> {
        val remedyList = mutableListOf<String>()

        val highSugar = findings.any { (it.testName.contains("Sugar") || it.testName.contains("HbA1c")) && it.flag == LabFlag.HIGH }
        val highBp = findings.any { (it.testName.contains("Blood Pressure") || it.testName.contains("Systolic")) && it.flag == LabFlag.HIGH }
        val highLipids = findings.any { (it.testName.contains("Cholesterol") || it.testName.contains("Triglycerides") || it.testName.contains("LDL")) && it.flag == LabFlag.HIGH }
        val lowHb = findings.any { it.testName.contains("Hemoglobin") && it.flag == LabFlag.LOW }

        if (highSugar) {
            remedyList.add("**Fenugreek (Methi) & Cinnamon:** Soak 1 teaspoon of fenugreek seeds overnight in water and drink each morning to promote insulin sensitivity.")
            remedyList.add("**High-Fiber Millets:** Eat unpolished grains (jowar, bajra, ragi) and green leafy vegetables before carb courses.")
            remedyList.add("**Post-Meal Walks:** A 15-20 minute light walk after lunch and dinner helps muscles absorb circulating glucose naturally.")
        }
        if (highBp) {
            remedyList.add("**Potassium-Rich Foods:** Incorporate bananas, coconut water, steamed spinach, and oranges to help kidneys excrete excess sodium.")
            remedyList.add("**Pranayama Breathing:** 10 minutes of slow abdominal breathing (Anulom Vilom) twice daily supports autonomic relaxation.")
            remedyList.add("**Garlic & Hibiscus:** Raw crushed garlic in the morning or unsweetened hibiscus tea has gentle supportive cardioprotective effects.")
        }
        if (highLipids) {
            remedyList.add("**Oats & Soluble Fiber:** Eating oatmeal or barley daily binds intestinal bile acids and assists in naturally reducing LDL cholesterol.")
        }
        if (lowHb) {
            remedyList.add("**Iron & Vitamin C Rich Foods:** Eat pomegranate, dates, beetroot, spinach, and pair with lemon or amla to enhance non-heme iron absorption.")
        }

        if (remedyList.isEmpty()) {
            remedyList.add("**Adequate Daily Hydration:** Drink 2 to 2.5 liters of clean water daily to assist kidneys and support metabolic elimination.")
            remedyList.add("**Restorative Sleep:** Maintain 7-8 hours of sound sleep nightly to regulate hormonal balance and tissue recovery.")
        }

        return remedyList
    }

    private fun extractBloodTestFindings(lines: List<String>, outFindings: MutableList<LabMeasurement>) {
        val seenTests = mutableSetOf<String>()

        // Check for compound Blood Pressure format e.g. "BP: 130/85 mmHg" or "Blood Pressure 140/90"
        for (line in lines) {
            val bpMatch = Regex("""\b(?:bp|b\.p\.|blood\s*pressure)\s*[:\-]?\s*(\d{2,3})\s*/\s*(\d{2,3})""", RegexOption.IGNORE_CASE).find(line)
            if (bpMatch != null && !seenTests.contains("Blood Pressure (BP)")) {
                val sys = bpMatch.groupValues[1].toDoubleOrNull() ?: 120.0
                val dia = bpMatch.groupValues[2].toDoubleOrNull() ?: 80.0
                val flag = when {
                    sys >= 140.0 || dia >= 90.0 -> LabFlag.HIGH
                    sys >= 130.0 || dia >= 85.0 -> LabFlag.HIGH
                    sys < 90.0 || dia < 60.0 -> LabFlag.LOW
                    else -> LabFlag.NORMAL
                }
                val meaning = when {
                    sys >= 140.0 || dia >= 90.0 -> "Stage 2 Hypertension: Elevated arterial pressure; consult your physician for antihypertensive evaluation and sodium restriction."
                    sys >= 130.0 || dia >= 85.0 -> "Prehypertension / Stage 1: Mildly elevated blood pressure; dietary modifications and lifestyle measures recommended."
                    sys < 90.0 || dia < 60.0 -> "Hypotension: Blood pressure lower than standard adult range; monitor for lightheadedness."
                    else -> "Blood pressure is within optimal healthy adult range (120/80 mmHg standard)."
                }
                outFindings.add(
                    LabMeasurement(
                        testName = "Blood Pressure (BP)",
                        observedValue = "${bpMatch.groupValues[1]}/${bpMatch.groupValues[2]}",
                        numericValue = sys,
                        unit = "mmHg",
                        referenceRange = "< 120/80 mmHg",
                        flag = flag,
                        clinicalMeaning = meaning
                    )
                )
                seenTests.add("Blood Pressure (BP)")
                seenTests.add("Systolic Blood Pressure (SBP)")
                seenTests.add("Diastolic Blood Pressure (DBP)")
                break
            }
        }

        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT)
            if (lower.startsWith("patient") || lower.startsWith("dr.") || lower.startsWith("date")) continue

            for (ref in STANDARD_LAB_REFERENCES) {
                if (seenTests.contains(ref.name)) continue

                val matchedAlias = ref.aliases.firstOrNull { alias ->
                    val pattern = Regex("""\b${Regex.escape(alias)}\b""", RegexOption.IGNORE_CASE)
                    pattern.containsMatchIn(line)
                }

                if (matchedAlias != null) {
                    val candidateValue = extractNumericValueNearAlias(line, matchedAlias)
                    if (candidateValue != null) {
                        val num = candidateValue.toDoubleOrNull()
                        val flag = when {
                            num == null -> LabFlag.NORMAL
                            num < ref.min -> LabFlag.LOW
                            num > ref.max -> LabFlag.HIGH
                            else -> LabFlag.NORMAL
                        }

                        val meaning = when (flag) {
                            LabFlag.LOW -> ref.lowMeaning
                            LabFlag.HIGH -> ref.highMeaning
                            LabFlag.NORMAL -> "Value is within healthy adult reference limits."
                            LabFlag.ABNORMAL -> "Value is outside expected boundaries."
                        }

                        outFindings.add(
                            LabMeasurement(
                                testName = ref.name,
                                observedValue = candidateValue,
                                numericValue = num,
                                unit = ref.unit,
                                referenceRange = "${ref.min} - ${ref.max} ${ref.unit}",
                                flag = flag,
                                clinicalMeaning = meaning
                            )
                        )
                        seenTests.add(ref.name)
                        break
                    }
                }
            }
        }
    }

    private fun extractNumericValueNearAlias(line: String, alias: String): String? {
        val lower = line.lowercase(Locale.ROOT)
        val idx = lower.indexOf(alias)
        if (idx == -1) return null

        val afterText = line.substring(idx + alias.length).trim()
        val numRegex = Regex("""[:\-=]?\s*(\d+(?:\.\d+)?)""")
        val match = numRegex.find(afterText)
        return match?.groupValues?.get(1)
    }

    private fun extractUrineTestFindings(
        lines: List<String>,
        outFindings: MutableList<LabMeasurement>,
        outObservations: MutableList<String>
    ) {
        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT)

            // Pus Cells / Leukocytes
            if (lower.contains("pus cells") || lower.contains("leukocytes") || lower.contains("wbc")) {
                val numMatch = Regex("""(\d+)(?:\s*-\s*(\d+))?""").find(line)
                if (numMatch != null) {
                    val highNum = numMatch.groupValues[2].toIntOrNull() ?: numMatch.groupValues[1].toIntOrNull() ?: 0
                    val isHigh = highNum > 5
                    outFindings.add(
                        LabMeasurement(
                            testName = "Urine Pus Cells (WBC)",
                            observedValue = numMatch.value,
                            numericValue = highNum.toDouble(),
                            unit = "/HPF",
                            referenceRange = "0 - 5 /HPF",
                            flag = if (isHigh) LabFlag.HIGH else LabFlag.NORMAL,
                            clinicalMeaning = if (isHigh) "Elevated pus cells (pyuria) strongly suggest a urinary tract infection (UTI) or inflammation." else "Normal."
                        )
                    )
                }
            }

            // Protein / Albumin
            if (lower.contains("protein") || lower.contains("albumin")) {
                val hasProtein = lower.contains("trace") || lower.contains("1+") || lower.contains("2+") || lower.contains("3+") || lower.contains("positive")
                outFindings.add(
                    LabMeasurement(
                        testName = "Urine Protein / Albumin",
                        observedValue = if (hasProtein) "Positive / Detected" else "Nil / Negative",
                        numericValue = null,
                        unit = "",
                        referenceRange = "Nil / Negative",
                        flag = if (hasProtein) LabFlag.HIGH else LabFlag.NORMAL,
                        clinicalMeaning = if (hasProtein) "Proteinuria (protein in urine) warrants evaluation of kidney filtration and blood pressure." else "Normal."
                    )
                )
            }

            // Sugar / Glucose
            if (lower.contains("sugar") || lower.contains("glucose")) {
                val hasSugar = lower.contains("positive") || lower.contains("1+") || lower.contains("2+") || lower.contains("3+")
                outFindings.add(
                    LabMeasurement(
                        testName = "Urine Glucose / Sugar",
                        observedValue = if (hasSugar) "Positive" else "Nil / Negative",
                        numericValue = null,
                        unit = "",
                        referenceRange = "Nil / Negative",
                        flag = if (hasSugar) LabFlag.HIGH else LabFlag.NORMAL,
                        clinicalMeaning = if (hasSugar) "Glucosuria (sugar in urine); occurs when blood glucose exceeds the renal threshold." else "Normal."
                    )
                )
            }

            // Microscopic Observations
            if (lower.contains("epithelial cells") || lower.contains("rbcs") || lower.contains("crystals") || lower.contains("casts") || lower.contains("bacteria")) {
                outObservations.add(line)
            }
        }
    }

    private fun extractImagingModality(rawText: String): String {
        val lower = rawText.lowercase(Locale.ROOT)
        return when {
            lower.contains("chest pa") || lower.contains("x-ray chest") -> "X-ray Chest (PA View)"
            lower.contains("x-ray") || lower.contains("xray") -> "Digital Radiograph (X-ray)"
            lower.contains("ct scan") || lower.contains("computed tomography") -> "Computed Tomography (CT Scan)"
            lower.contains("mri") || lower.contains("magnetic resonance") -> "Magnetic Resonance Imaging (MRI)"
            lower.contains("ultrasound") || lower.contains("usg") || lower.contains("sonography") -> "Ultrasonography (USG)"
            lower.contains("echocardiogram") || lower.contains("2d echo") -> "2D Echocardiography"
            lower.contains("ecg") || lower.contains("electrocardiogram") -> "12-Lead Electrocardiogram (ECG)"
            else -> "Diagnostic Imaging Examination"
        }
    }

    private fun extractImpression(lines: List<String>): String? {
        for (i in lines.indices) {
            val line = lines[i]
            val lower = line.lowercase(Locale.ROOT)
            if (lower.startsWith("impression:") || lower.startsWith("conclusion:") || lower.startsWith("opinion:")) {
                val inline = line.substringAfter(":").trim()
                if (inline.isNotBlank()) return inline
                val next = lines.getOrNull(i + 1)?.trim()
                if (!next.isNullOrBlank()) return next
            }
        }
        return null
    }

    private fun extractImagingObservations(lines: List<String>, outObservations: MutableList<String>) {
        var capturingFindings = false
        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT)
            if (lower.contains("findings:") || lower.contains("observations:") || lower.contains("technique:")) {
                capturingFindings = true
                continue
            }
            if (capturingFindings) {
                if (lower.startsWith("impression:") || lower.startsWith("conclusion:") || lower.startsWith("advice:")) {
                    break
                }
                if (line.length in 5..200 && !line.startsWith("---")) {
                    outObservations.add(line)
                }
            }
        }
    }

    private fun buildBloodTestSummaryAndActions(
        findings: List<LabMeasurement>,
        actions: MutableList<String>,
        limitations: MutableList<String>
    ) {
        val abnormal = findings.filter { it.flag != LabFlag.NORMAL }
        if (abnormal.isNotEmpty()) {
            actions.add("Discuss the ${abnormal.size} highlighted abnormal parameter(s) with your prescribing physician at your next review.")
            for (item in abnormal) {
                when {
                    item.testName.contains("Hemoglobin") && item.flag == LabFlag.LOW ->
                        actions.add("Ask your doctor if dietary iron supplementation or complete iron studies (Ferritin, TIBC) are recommended for your low Hemoglobin.")
                    item.testName.contains("Sugar") || item.testName.contains("HbA1c") ->
                        actions.add("Review your glycemic control and carbohydrate intake with your diabetologist/endocrinologist.")
                    item.testName.contains("Cholesterol") || item.testName.contains("LDL") ->
                        actions.add("Discuss cardiovascular risk reduction, a heart-healthy diet low in saturated fats, and lipid-lowering medication if advised.")
                    item.testName.contains("Creatinine") || item.testName.contains("Urea") ->
                        actions.add("Drink adequate water unless on fluid restriction; repeat renal profile as recommended by your physician.")
                    item.testName.contains("SGPT") || item.testName.contains("SGOT") ->
                        actions.add("Avoid alcohol and hepatotoxic substances; review all current medications and supplements with your doctor.")
                }
            }
        } else {
            actions.add("All tested laboratory parameters appear within standard healthy reference ranges.")
            actions.add("Continue your routine healthy lifestyle, balanced nutrition, and scheduled periodic health check-ups.")
        }
        actions.add("Keep a copy of this laboratory report in your MediGuard health record to track trends over time.")
    }

    private fun buildUrineTestSummaryAndActions(
        findings: List<LabMeasurement>,
        observations: List<String>,
        actions: MutableList<String>,
        limitations: MutableList<String>
    ) {
        val hasUtisignal = findings.any { it.testName.contains("Pus") && it.flag == LabFlag.HIGH }
        val hasProtein = findings.any { it.testName.contains("Protein") && it.flag == LabFlag.HIGH }

        if (hasUtisignal) {
            actions.add("Elevated pus cells suggest an active urinary tract infection (UTI). Consult your doctor promptly for potential urine culture and appropriate antibiotics.")
            actions.add("Increase daily hydration unless you have medical restrictions on fluid intake.")
        }
        if (hasProtein) {
            actions.add("Protein in urine requires clinical evaluation for blood pressure control, kidney function, and possible repeat morning spot protein-to-creatinine ratio.")
        }
        if (!hasUtisignal && !hasProtein) {
            actions.add("Urine examination findings are within normal physiological parameters.")
        }
    }

    private fun buildImagingSummaryAndActions(
        modality: String?,
        impression: String?,
        observations: List<String>,
        actions: MutableList<String>,
        limitations: MutableList<String>
    ) {
        if (!impression.isNullOrBlank()) {
            actions.add("Review the radiologist's impression (\"$impression\") with your referring physician to determine if treatment is necessary.")
        } else {
            actions.add("Discuss the anatomical findings noted on this $modality examination with your treating physician.")
        }
        actions.add("Bring the physical film, DICOM CD, or digital images to your next in-person clinic consultation.")
        limitations.add("Imaging observations represent radiological appearances and must always be correlated with clinical symptoms and physical examination by your doctor.")
    }

    private fun buildDischargeSummarySections(
        lines: List<String>,
        observations: MutableList<String>,
        actions: MutableList<String>,
        limitations: MutableList<String>
    ) {
        actions.add("Follow all prescribed discharge medications and post-operative wound care instructions meticulously.")
        actions.add("Attend your scheduled follow-up consultation and suture removal appointment as indicated by your surgeon.")
        actions.add("Seek urgent medical attention if you experience red-flag warning signs: high fever, uncontrolled pain, wound redness/discharge, or shortness of breath.")
        limitations.add("This discharge summary reflects the patient's condition at the time of discharge. Any new or worsening symptoms require prompt clinical re-evaluation.")
    }

    private fun generateSimpleSummary(
        docType: MedicalDocumentType,
        findings: List<LabMeasurement>,
        observations: List<String>,
        impression: String?,
        modality: String?
    ): String {
        val sb = StringBuilder()
        when (docType) {
            MedicalDocumentType.BLOOD_TEST -> {
                val abnormalCount = findings.count { it.flag != LabFlag.NORMAL }
                sb.append("This is a blood laboratory report containing **${findings.size} analyzed test parameters**. ")
                if (abnormalCount > 0) {
                    sb.append("There are **$abnormalCount parameter(s) outside normal reference ranges** that require clinical attention and review with your doctor.")
                } else {
                    sb.append("All identified laboratory parameters are within standard healthy reference limits.")
                }
            }
            MedicalDocumentType.URINE_TEST -> {
                val abnormalCount = findings.count { it.flag != LabFlag.NORMAL }
                sb.append("This is a urine examination report. ")
                if (abnormalCount > 0) {
                    sb.append("Analysis detected **$abnormalCount abnormal indicator(s)** (such as elevated pus cells or protein) requiring doctor consultation.")
                } else {
                    sb.append("Routine urine parameters appear clear without signs of acute infection or significant protein loss.")
                }
            }
            MedicalDocumentType.IMAGING_REPORT -> {
                sb.append("This is an **${modality ?: "Imaging"}** report. ")
                if (!impression.isNullOrBlank()) {
                    sb.append("The primary conclusion reported by the radiologist is: **$impression**.")
                } else {
                    sb.append("Visual observations of anatomical structures have been recorded for clinical correlation by your treating physician.")
                }
            }
            MedicalDocumentType.DISCHARGE_SUMMARY -> {
                sb.append("This is an inpatient hospital **Discharge Summary** documenting hospital stay, diagnosis, treatment or surgery performed, and convalescence guidelines.")
            }
            else -> {
                sb.append("This is a medical document providing clinical observations and instructions for patient healthcare management.")
            }
        }
        return sb.toString()
    }
}
