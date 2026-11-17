package com.mediguard.app.domain.model

import java.io.Serializable

enum class FieldConfidence {
    HIGH,
    MEDIUM,
    LOW
}

data class FieldLevelConfidence(
    val medicineName: FieldConfidence = FieldConfidence.HIGH,
    val genericName: FieldConfidence = FieldConfidence.HIGH,
    val brandName: FieldConfidence = FieldConfidence.HIGH,
    val strength: FieldConfidence = FieldConfidence.HIGH,
    val dosage: FieldConfidence = FieldConfidence.HIGH,
    val frequency: FieldConfidence = FieldConfidence.HIGH,
    val duration: FieldConfidence = FieldConfidence.HIGH,
    val quantity: FieldConfidence = FieldConfidence.HIGH,
    val route: FieldConfidence = FieldConfidence.HIGH,
    val specialInstructions: FieldConfidence = FieldConfidence.HIGH
) : Serializable

enum class MedicalDocumentType {
    PRESCRIPTION,
    DISCHARGE_SUMMARY,
    BLOOD_TEST,
    URINE_TEST,
    IMAGING_REPORT,
    MEDICAL_EXAMINATION,
    LABORATORY_REPORT,
    REFERRAL_NOTE,
    UNKNOWN
}

enum class LabFlag {
    NORMAL,
    HIGH,
    LOW,
    ABNORMAL
}

data class LabMeasurement(
    val testName: String,
    val observedValue: String,
    val numericValue: Double? = null,
    val unit: String? = null,
    val referenceRange: String? = null,
    val flag: LabFlag = LabFlag.NORMAL,
    val clinicalMeaning: String? = null
) : Serializable

data class MedicalReportDetails(
    val documentType: MedicalDocumentType,
    val simpleSummary: String = "",
    val labFindings: List<LabMeasurement> = emptyList(),
    val keyObservations: List<String> = emptyList(),
    val prescriptionExplanation: String? = null,
    val patientActionPlan: List<String> = emptyList(),
    val limitationsAndUncertainties: List<String> = emptyList(),
    val thingsToAvoid: List<String> = emptyList(),
    val naturalRemedies: List<String> = emptyList(),
    val modality: String? = null,
    val impression: String? = null,
    val rawTextSnippet: String = ""
) : Serializable {

    fun hasFindings(): Boolean {
        return simpleSummary.isNotBlank() ||
                labFindings.isNotEmpty() ||
                keyObservations.isNotEmpty() ||
                !impression.isNullOrBlank() ||
                patientActionPlan.isNotEmpty()
    }

    /**
     * Generates a comprehensive structured medical report across 5 key sections:
     * Section A: Simple-language summary
     * Section B: Important findings with units & reference ranges (Normal / High / Low)
     * Section C: Prescription explanation (if medications present)
     * Section D: What should patient understand & doctor follow-ups
     * Section E: Important limitations & uncertainties
     */
    fun generateMarkdownReport(): String {
        val sb = StringBuilder()

        // Section A: Simple-Language Summary
        if (simpleSummary.isNotBlank()) {
            sb.append("### 📝 Section A: Overview & Simple-Language Summary\n")
            sb.append(simpleSummary).append("\n\n")
        }

        // Section B: Important Findings (Normal / Abnormal with Units & Reference Ranges)
        if (labFindings.isNotEmpty()) {
            sb.append("### 🔬 Section B: Key Laboratory & Diagnostic Findings\n\n")
            sb.append("| Parameter / Test | Result | Reference Interval | Status |\n")
            sb.append("| :--- | :--- | :--- | :--- |\n")
            for (lab in labFindings) {
                val valWithUnit = if (!lab.unit.isNullOrBlank()) "${lab.observedValue} ${lab.unit}" else lab.observedValue
                val refStr = lab.referenceRange ?: "Standard adult"
                val statusStr = when (lab.flag) {
                    LabFlag.HIGH -> "⚠️ High 🔺"
                    LabFlag.LOW -> "⚠️ Low 🔻"
                    LabFlag.ABNORMAL -> "⚠️ Abnormal"
                    LabFlag.NORMAL -> "✅ Normal"
                }
                sb.append("| ${lab.testName} | $valWithUnit | $refStr | $statusStr |\n")
            }
            sb.append("\n")

            // Highlight any abnormal parameters
            val abnormalItems = labFindings.filter { it.flag != LabFlag.NORMAL }
            if (abnormalItems.isNotEmpty()) {
                sb.append("#### ⚠️ Noteworthy Abnormal Results:\n")
                for (item in abnormalItems) {
                    val meaning = item.clinicalMeaning ?: "Value outside normal reference limits."
                    val flagIcon = if (item.flag == LabFlag.HIGH) "🔺" else "🔻"
                    sb.append("• **${item.testName} (${item.observedValue} ${item.unit ?: ""}) $flagIcon:** $meaning\n")
                }
                sb.append("\n")
            }
        } else if (keyObservations.isNotEmpty()) {
            sb.append("### 🔍 Section B: Key Diagnostic Observations\n")
            for (finding in keyObservations) {
                sb.append("• ").append(finding).append("\n")
            }
            sb.append("\n")
        }

        if (!impression.isNullOrBlank()) {
            sb.append("#### 📋 Diagnostic Impression / Conclusion:\n")
            sb.append("**Conclusion:** ").append(impression).append("\n\n")
        }

        // Section C: Prescription Explanation
        if (!prescriptionExplanation.isNullOrBlank()) {
            sb.append("### 💊 Section C: Prescribed Medications Explanation\n")
            sb.append(prescriptionExplanation).append("\n\n")
        }

        // Section D: What Should Patient Understand & Questions for Doctor
        if (patientActionPlan.isNotEmpty()) {
            sb.append("### 🩺 Section D: What You Should Understand & Ask Your Doctor\n")
            for (action in patientActionPlan) {
                sb.append("• ").append(action).append("\n")
            }
            sb.append("\n")
        }

        // Section E: Important Limitations & Uncertainties
        if (limitationsAndUncertainties.isNotEmpty()) {
            sb.append("### ⚠️ Section E: Important Limitations & Uncertainties\n")
            for (limit in limitationsAndUncertainties) {
                sb.append("• ").append(limit).append("\n")
            }
            sb.append("\n")
        }

        // Section F: Things to Avoid (Dietary & Lifestyle Precautions)
        if (thingsToAvoid.isNotEmpty()) {
            sb.append("### 🚫 Section F: Things to Avoid (Dietary & Lifestyle Precautions)\n")
            for (item in thingsToAvoid) {
                sb.append("• ").append(item).append("\n")
            }
            sb.append("\n")
        }

        // Section G: Natural Remedies & Supportive Home Care
        if (naturalRemedies.isNotEmpty()) {
            sb.append("### 🌿 Section G: Natural Remedies & Supportive Home Care\n")
            for (remedy in naturalRemedies) {
                sb.append("• ").append(remedy).append("\n")
            }
            sb.append("\n")
        }

        return sb.toString().trim()
    }
}

data class ExtractedMedicine(
    val id: String = java.util.UUID.randomUUID().toString(),
    var medicineName: String,
    var genericName: String? = null,
    var brandName: String? = null,
    var strength: String? = null,
    var dosage: String? = null,
    var dosageUnit: String? = null,
    var route: String? = null,
    var frequency: String? = null,
    var duration: String? = null,
    var quantity: String? = null,
    var startDate: Long? = null,
    var endDate: Long? = null,
    var mealInstructions: String? = null,
    var specialInstructions: String? = null,
    var uses: String? = null,
    var warnings: String? = null,
    var sideEffects: String? = null,
    var reminderTimes: MutableList<String> = mutableListOf(),
    var confidence: FieldConfidence = FieldConfidence.HIGH,
    var fieldConfidence: FieldLevelConfidence = FieldLevelConfidence(),
    var sourceText: String = "",
    var needsConfirmation: Boolean = false,
    var isSelectedForReminder: Boolean = true,
    var needsManualReview: Boolean = false,
    var isUncertain: Boolean = false,
    var uncertainFields: List<String> = emptyList(),
    var uncertaintyFlags: List<String> = emptyList(),
    var missingFields: List<String> = emptyList()
) : Serializable

data class PrescriptionSummary(
    val doctorOrClinic: String? = null,
    val patientName: String? = null,
    val prescriptionDate: String? = null,
    val prescriptionDateMs: Long? = null,
    val diagnosis: String? = null,
    val rawOcrText: String = "",
    val medicines: List<ExtractedMedicine> = emptyList(),
    val warnings: List<String> = emptyList(),
    val ipNo: String? = null,
    val department: String? = null,
    val sex: String? = null,
    val age: String? = null,
    val surgeryOrProcedure: String? = null,
    val admissionDate: String? = null,
    val dischargeDate: String? = null,
    val followUp: String? = null,
    val diagnosisMeaning: String? = null,
    val documentType: MedicalDocumentType = MedicalDocumentType.PRESCRIPTION,
    val eyeReport: EyeReportDetails? = null,
    val medicalReport: MedicalReportDetails? = null,
    val clinicalSafetyReport: com.mediguard.app.domain.medical.ClinicalSafetyReport? = null
) : Serializable {

    /**
     * Generates a comprehensive clinical summary report in Markdown format,
     * matching the layout of ArogyaAI / ChatGPT healthcare reports.
     */
    fun generateMarkdownReport(): String {
        val sb = StringBuilder()

        val headerTitle = when (documentType) {
            MedicalDocumentType.DISCHARGE_SUMMARY -> "Discharge Summary Report"
            MedicalDocumentType.BLOOD_TEST -> "Blood Test / Hematology Report"
            MedicalDocumentType.URINE_TEST -> "Urine Examination Report"
            MedicalDocumentType.IMAGING_REPORT -> "Diagnostic Imaging & Radiology Report"
            MedicalDocumentType.MEDICAL_EXAMINATION -> "Medical Examination Report"
            MedicalDocumentType.LABORATORY_REPORT -> "Laboratory Diagnostic Report"
            MedicalDocumentType.REFERRAL_NOTE -> "Medical Referral Note"
            MedicalDocumentType.UNKNOWN -> "Clinical Document Summary"
            MedicalDocumentType.PRESCRIPTION -> if (!surgeryOrProcedure.isNullOrBlank() || !ipNo.isNullOrBlank() || !dischargeDate.isNullOrBlank()) "Discharge Summary Report" else "Prescription Summary Report"
        }
        sb.append("## 📋 ").append(headerTitle).append("\n\n")

        if (!doctorOrClinic.isNullOrBlank()) {
            sb.append("**Hospital / Doctor:** ").append(doctorOrClinic).append("\n")
        }
        if (!department.isNullOrBlank()) {
            sb.append("**Department:** ").append(department).append("\n")
        }
        if (!patientName.isNullOrBlank()) {
            val ageSex = listOfNotNull(sex, age?.let { if (it.contains("yr", true)) it else "$it yrs" }).joinToString(" • ")
            sb.append("**Patient:** ").append(patientName)
            if (ageSex.isNotBlank()) sb.append(" (").append(ageSex).append(")")
            sb.append("\n")
        }
        if (!ipNo.isNullOrBlank()) {
            sb.append("**IP No:** ").append(ipNo).append("\n")
        }

        val dateDisplay = when {
            !admissionDate.isNullOrBlank() && !dischargeDate.isNullOrBlank() -> "Admission: $admissionDate • Discharge: $dischargeDate"
            !dischargeDate.isNullOrBlank() -> "Discharge Date: $dischargeDate"
            !prescriptionDate.isNullOrBlank() -> "Date: $prescriptionDate"
            else -> null
        }
        if (dateDisplay != null) {
            sb.append("**Date:** ").append(dateDisplay).append("\n")
        }
        if (!diagnosis.isNullOrBlank()) {
            sb.append("**Diagnosis:** ").append(diagnosis).append("\n")
        }
        if (!surgeryOrProcedure.isNullOrBlank()) {
            sb.append("**Treatment / Procedure:** ").append(surgeryOrProcedure).append("\n")
        }
        if (!diagnosisMeaning.isNullOrBlank()) {
            sb.append("\n*Clinical Context:* ").append(diagnosisMeaning).append("\n")
        }

        // Structured Multi-Document Medical Report (Blood tests, Urine tests, Imaging, etc.)
        if (medicalReport != null && medicalReport.hasFindings()) {
            sb.append("\n").append(medicalReport.generateMarkdownReport()).append("\n")
        }

        // Ophthalmology / Eye Examination Section
        if (eyeReport != null && eyeReport.hasFindings()) {
            sb.append("\n").append(eyeReport.generateMarkdownReport()).append("\n")
        }

        // Medicines Section
        if (medicines.isNotEmpty()) {
            sb.append("\n## 💊 Prescribed Medications (").append(medicines.size).append(")\n")
            medicines.forEachIndexed { index, med ->
                val strengthPart = if (!med.strength.isNullOrBlank()) " (${med.strength})" else ""
                sb.append("\n### ").append(index + 1).append(". ").append(med.medicineName).append(strengthPart).append("\n")

                val doseStr = med.dosage ?: (med.strength ?: "1 dose")
                val routeStr = med.route ?: "Oral"
                sb.append("• **Dose & Route:** ").append(doseStr).append(" • ").append(routeStr).append("\n")

                if (!med.frequency.isNullOrBlank()) {
                    sb.append("• **When to Take:** ").append(med.frequency).append("\n")
                }
                if (!med.mealInstructions.isNullOrBlank()) {
                    sb.append("• **Food Timing:** ").append(med.mealInstructions).append("\n")
                }
                if (!med.duration.isNullOrBlank()) {
                    sb.append("• **Duration:** ").append(med.duration).append("\n")
                }
                if (!med.uses.isNullOrBlank()) {
                    sb.append("• **Purpose:** ").append(med.uses).append("\n")
                }
                if (!med.sideEffects.isNullOrBlank()) {
                    sb.append("• **Common Side Effects:** ").append(med.sideEffects).append("\n")
                }
                if (!med.warnings.isNullOrBlank()) {
                    sb.append("• **Important:** ⚠️ ").append(med.warnings).append("\n")
                }
            }

            // Daily Schedule Table
            sb.append("\n## ⏰ Daily Medication Schedule\n")
            sb.append("| Time | Medicine | Dose | Food Timing |\n")
            sb.append("| :--- | :--- | :--- | :--- |\n")

            val slots = buildScheduleRows(medicines)
            if (slots.isNotEmpty()) {
                for (slot in slots) {
                    sb.append("| ").append(slot.first).append(" | ")
                        .append(slot.second).append(" | ")
                        .append(slot.third).append(" | ")
                        .append(slot.fourth).append(" |\n")
                }
            } else {
                sb.append("| As directed | All medicines | Take as directed | Follow prescription label |\n")
            }
        } else {
            sb.append("\n## 💊 Prescribed Medications\n")
            sb.append("*No clearly identifiable prescribed medicines found. Please review the document or add a medicine manually if one was prescribed.*\n")
        }

        // Precautions & Warnings
        val combinedWarnings = mutableListOf<String>()
        for (m in medicines) {
            if (!m.warnings.isNullOrBlank()) {
                combinedWarnings.add("**${m.medicineName}:** ${m.warnings}")
            }
        }
        if (combinedWarnings.isNotEmpty()) {
            sb.append("\n## ⚠️ Precautions & Warnings\n")
            combinedWarnings.take(5).forEach { w ->
                sb.append("• ").append(w).append("\n")
            }
        }

        // Special Instructions & Follow-up
        if (!followUp.isNullOrBlank()) {
            sb.append("\n## 📝 Special Advice & Follow-up\n")
            sb.append("• **Follow-up:** ").append(followUp).append("\n")
        }

        // Things to Avoid (Dietary & Lifestyle Precautions)
        val avoidItems = generateThingsToAvoid()
        if (avoidItems.isNotEmpty()) {
            sb.append("\n## 🚫 Things to Avoid (Dietary & Lifestyle Precautions)\n")
            avoidItems.forEach { item ->
                sb.append("• ").append(item).append("\n")
            }
        }

        // Natural Remedies & Supportive Home Care
        val remedyItems = generateNaturalRemedies()
        if (remedyItems.isNotEmpty()) {
            sb.append("\n## 🌿 Natural Remedies & Supportive Home Care\n")
            remedyItems.forEach { remedy ->
                sb.append("• ").append(remedy).append("\n")
            }
        }

        // Clinical Safety & Interaction Screening Section
        if (medicines.isNotEmpty()) {
            val safety = clinicalSafetyReport ?: com.mediguard.app.domain.medical.ClinicalSafetyEngine.evaluatePrescriptionSafety(medicines)
            if (safety.hasAnyAlerts) {
                sb.append("\n").append(safety.toMarkdown()).append("\n")
            }
        }

        sb.append("\n---\n")
        sb.append("*This report is an AI-assisted clinical summary. Always follow your doctor's instructions and verify medications with your pharmacist.*")

        return sb.toString()
    }

    fun generateThingsToAvoid(): List<String> {
        val avoidList = mutableListOf<String>()
        val allMedNames = medicines.map { it.medicineName.lowercase(java.util.Locale.ROOT) }
        val diagLower = (diagnosis ?: "").lowercase(java.util.Locale.ROOT)
        val textLower = rawOcrText.lowercase(java.util.Locale.ROOT)

        // Diabetes / Blood Sugar
        if (diagLower.contains("diabet") || diagLower.contains("sugar") || textLower.contains("glucose") || textLower.contains("hba1c") || allMedNames.any { it.contains("metformin") || it.contains("glimepiride") || it.contains("insulin") }) {
            avoidList.add("**Sweets & Refined Sugars:** Strictly avoid added refined sugars, sweets, bakery items, white bread/maida, sweetened carbonated sodas, and fruit juices with added sugar.")
            avoidList.add("**Prolonged Fasting or Skipping Meals:** Avoid skipping meals or erratic meal timings, which can trigger sudden hypoglycemia or severe glycemic spikes.")
        }

        // Hypertension / High Blood Pressure
        if (diagLower.contains("hypertens") || diagLower.contains("bp") || textLower.contains("blood pressure") || allMedNames.any { it.contains("lisinopril") || it.contains("amlodipine") || it.contains("telmisartan") || it.contains("losartan") }) {
            avoidList.add("**High Sodium & Salt:** Limit total table salt to under 5g (1 level teaspoon) per day; avoid salted pickles, papads, chips, processed canned soups, and instant noodles.")
            avoidList.add("**Smoking, Tobacco & Excessive Caffeine:** Avoid tobacco products, cigarette smoking, and heavy caffeinated energy drinks that constrict arteries and elevate systolic blood pressure.")
        }

        // Dental / Tooth Extraction / Gum Care
        if (diagLower.contains("dental") || diagLower.contains("tooth") || diagLower.contains("extraction") || diagLower.contains("gingiv") || allMedNames.any { it.contains("hexigel") || it.contains("enzoflam") || it.contains("ketorol") }) {
            avoidList.add("**Hard, Crunchy & Spicy Foods:** Avoid hard nuts, crunchy snacks, very hot beverages, and fiery spicy meals that can irritate sensitive gums or post-surgical tooth sites.")
            avoidList.add("**Vigorous Spitting & Drinking Straws:** Avoid using drinking straws, smoking, or spitting forcefully for the first 24-48 hours to prevent dislodging healthy healing blood clots.")
        }

        // Antibiotics
        if (allMedNames.any { it.contains("amoxicillin") || it.contains("augmentin") || it.contains("clavam") || it.contains("azithromycin") || it.contains("cefixime") || it.contains("ciprofloxacin") || it.contains("metronidazole") }) {
            avoidList.add("**Stopping Treatment Prematurely:** Never stop or skip prescribed antibiotic doses when feeling better; finish the full prescribed course to eradicate infection and prevent bacterial resistance.")
            avoidList.add("**Alcohol Intake:** Avoid alcohol during antibacterial therapy, especially critical with Metronidazole/Tinidazole where alcohol causes severe disulfiram-like nausea and palpitations.")
        }

        // NSAID Pain Relievers (Diclofenac, Enzoflam, Ibuprofen, Aceclofenac, Aspirin)
        if (allMedNames.any { it.contains("enzoflam") || it.contains("diclofenac") || it.contains("ibuprofen") || it.contains("aceclofenac") || it.contains("aspirin") }) {
            avoidList.add("**Taking on Empty Stomach:** Never take anti-inflammatory pain relief tablets on an empty stomach; always ingest them with or immediately after a meal with a full glass of water.")
        }

        // Eye Care / Ophthalmology
        if (eyeReport != null || allMedNames.any { it.contains("moxifloxacin") || it.contains("tears") || it.contains("refresh") || it.contains("eye") }) {
            avoidList.add("**Rubbing Eyes:** Never rub irritated or infected eyes with unwashed fingers; avoid touching dropper bottle tips to eyelashes or cornea.")
            avoidList.add("**Contact Lenses During Infection:** Avoid wearing contact lenses until corneal or conjunctival infection is completely resolved.")
        }

        if (avoidList.isEmpty()) {
            avoidList.add("**Unsupervised Self-Medication:** Avoid taking unverified over-the-counter painkillers, antacids, or supplements without consulting your doctor or pharmacist.")
            avoidList.add("**Excessive Alcohol & Tobacco:** Avoid tobacco products and heavy alcohol intake, which delay tissue healing and interfere with medication metabolism.")
        }

        return avoidList
    }

    fun generateNaturalRemedies(): List<String> {
        val remedyList = mutableListOf<String>()
        val allMedNames = medicines.map { it.medicineName.lowercase(java.util.Locale.ROOT) }
        val diagLower = (diagnosis ?: "").lowercase(java.util.Locale.ROOT)
        val textLower = rawOcrText.lowercase(java.util.Locale.ROOT)

        // Diabetes / Glycemic Control
        if (diagLower.contains("diabet") || diagLower.contains("sugar") || textLower.contains("glucose") || textLower.contains("hba1c") || allMedNames.any { it.contains("metformin") || it.contains("glimepiride") || it.contains("insulin") }) {
            remedyList.add("**Fenugreek (Methi) & Cinnamon Water:** Soaked fenugreek seeds in warm water morning-time or light cinnamon tea helps improve natural peripheral insulin sensitivity.")
            remedyList.add("**High-Soluble Fiber Millets & Salads:** Incorporate traditional whole grains (ragi, jowar, foxtail millets, oats) and fresh green salads before meals to smooth post-meal glucose absorption.")
            remedyList.add("**Post-Meal Brisk Walks:** 15-20 minutes of light-to-moderate walking after major meals facilitates skeletal muscle glucose uptake without insulin spikes.")
        }

        // Hypertension / Heart Health
        if (diagLower.contains("hypertens") || diagLower.contains("bp") || textLower.contains("blood pressure") || allMedNames.any { it.contains("lisinopril") || it.contains("amlodipine") || it.contains("telmisartan") || it.contains("losartan") }) {
            remedyList.add("**Potassium-Rich Natural Diet:** Eat potassium-rich fresh fruits and vegetables (bananas, tender coconut water, steamed spinach, tomatoes) to counterbalance dietary sodium.")
            remedyList.add("**Pranayama & Diaphragmatic Breathing:** 10 minutes of slow rhythmic deep breathing (Anulom Vilom) twice daily activates calming vagal tone and lowers arterial tension.")
            remedyList.add("**Adequate Hydration:** Maintain 2 to 2.5 liters of clean water daily (unless fluid restricted by your cardiologist/nephrologist) to support smooth vascular flow.")
        }

        // Dental & Gum Healing
        if (diagLower.contains("dental") || diagLower.contains("tooth") || diagLower.contains("extraction") || diagLower.contains("gingiv") || allMedNames.any { it.contains("hexigel") || it.contains("enzoflam") || it.contains("ketorol") }) {
            remedyList.add("**Lukewarm Saline Mouth Rinses:** Gently rinse mouth with lukewarm water mixed with 1/2 teaspoon salt 3-4 times daily (after 24 hours post-procedure) to soothe gums and naturally cleanse bacteria.")
            remedyList.add("**Cold Cheek Compresses:** Place an ice pack wrapped in a clean soft towel against the outside cheek for 10-15 minute intervals to calm inflammation and tissue swelling.")
            remedyList.add("**Soft Cooling Nutrition:** Consume smooth, lukewarm nourishing foods (khichdi, curd rice, mashed dal, lukewarm vegetable soups) to promote comfortable oral recovery.")
        }

        // Gastrointestinal / Acid Reflux (Pan-D, Pantoprazole, Omeprazole)
        if (allMedNames.any { it.contains("pan-d") || it.contains("pantoprazole") || it.contains("omeprazole") || it.contains("rabeprazole") }) {
            remedyList.add("**Head-End Bed Elevation:** Elevate the head end of your bed by 4-6 inches and avoid lying down flat for at least 2 hours following meals.")
            remedyList.add("**Natural Stomach Soothers:** A small glass of cold skimmed milk, tender coconut water, or soaked basil (sabja) seeds provides gentle soothing relief to the gastric lining.")
        }

        // Eye Health & Comfort
        if (eyeReport != null || allMedNames.any { it.contains("moxifloxacin") || it.contains("tears") || it.contains("refresh") || it.contains("eye") }) {
            remedyList.add("**20-20-20 Rule:** During computer or mobile usage, pause every 20 minutes to gaze at an object 20 feet away for 20 seconds to prevent ocular fatigue.")
            remedyList.add("**Gentle Warm Eye Compresses:** Apply a clean, warm moist cloth gently over closed eyelids for 5 minutes before bedtime to soothe irritated dry eyes.")
        }

        if (remedyList.isEmpty()) {
            remedyList.add("**Restful Sleep:** Prioritize 7-8 hours of uninterrupted sleep to support natural immune repair and cellular convalescence.")
            remedyList.add("**Optimal Hydration:** Drink plenty of fluids throughout the day to support cellular metabolism and assist kidneys in clearing medication byproducts.")
        }

        return remedyList
    }

    private data class ScheduleRow(val first: String, val second: String, val third: String, val fourth: String)

    private fun buildScheduleRows(meds: List<ExtractedMedicine>): List<ScheduleRow> {
        val rows = mutableListOf<ScheduleRow>()
        for (med in meds) {
            val doseStr = med.dosage ?: (med.strength ?: "1 dose")
            val food = med.mealInstructions ?: "With water"
            val times = if (med.reminderTimes.isNotEmpty()) {
                med.reminderTimes
            } else {
                suggestTimesForFrequency(med.frequency)
            }

            for (t in times) {
                rows.add(ScheduleRow(t, med.medicineName, doseStr, food))
            }
        }

        // Sort by time
        rows.sortWith { a, b ->
            val minA = timeStringToMinutes(a.first)
            val minB = timeStringToMinutes(b.first)
            minA.compareTo(minB)
        }
        return rows
    }

    private fun timeStringToMinutes(timeStr: String): Int {
        val upper = timeStr.uppercase().trim()
        val match = Regex("""(\d{1,2}):(\d{2})\s*(AM|PM)?""").find(upper) ?: return 999
        var h = match.groupValues[1].toIntOrNull() ?: 8
        val m = match.groupValues[2].toIntOrNull() ?: 0
        val amPm = match.groupValues[3]
        if (amPm == "PM" && h < 12) h += 12
        if (amPm == "AM" && h == 12) h = 0
        return h * 60 + m
    }

    companion object {
        fun suggestTimesForFrequency(freq: String?): List<String> {
            val f = (freq ?: "").uppercase()
            return when {
                f.contains("QID") || f.contains("QDS") -> listOf("07:00 AM", "12:00 PM", "05:00 PM", "09:00 PM")
                f.contains("TID") || f.contains("TDS") || f.contains("1-1-1") || f.contains("THREE") -> listOf("08:00 AM", "02:00 PM", "08:00 PM")
                f.contains("BD") || f.contains("BID") || f.contains("1-0-1") || f.contains("TWICE") -> listOf("08:00 AM", "08:00 PM")
                f.contains("HS") || f.contains("NIGHT") || f.contains("BED") -> listOf("09:00 PM")
                f.contains("SOS") || f.contains("PRN") -> listOf("As needed (SOS)")
                f.contains("OD") || f.contains("ONCE") || f.contains("1-0-0") || f.contains("DAILY") -> listOf("08:00 AM")
                else -> emptyList() // Safety-first: Never invent reminder times for unknown or missing frequencies!
            }
        }
    }
}
