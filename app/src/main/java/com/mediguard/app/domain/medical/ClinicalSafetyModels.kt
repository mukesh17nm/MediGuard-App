package com.mediguard.app.domain.medical

import java.io.Serializable

/**
 * Clinical interaction severity levels based on pharmacopeia standards.
 */
enum class InteractionSeverity {
    CONTRAINDICATED, // Absolute contraindication: Concomitant use poses life-threatening risk
    MAJOR,           // Severe clinical risk: Significant morbidity, bleeding, arrhythmia, organ damage
    MODERATE,        // Moderate clinical risk: Blunted efficacy, increased side effects, requires monitoring
    MINOR,           // Minor clinical risk: Minor discomfort or slight absorption alteration
    UNKNOWN          // No verified data in authoritative clinical catalog
}

/**
 * Category of medication safety alert.
 */
enum class SafetyAlertCategory {
    DRUG_INTERACTION,
    DUPLICATE_ACTIVE_INGREDIENT,
    DUPLICATE_ACTIVE_THERAPY,
    ALLERGY_WARNING,
    STRENGTH_FORMULATION_CAUTION,
    UNVERIFIED_MEDICATION
}

/**
 * An authoritative clinical drug-drug interaction entry.
 */
data class DrugInteractionRecord(
    val drugA: String,                  // Canonical generic name or drug class
    val drugB: String,                  // Canonical generic name or drug class
    val severity: InteractionSeverity,
    val clinicalEffect: String,         // Patient-understandable summary of adverse effect
    val mechanism: String? = null,      // Pharmacological mechanism (e.g. CYP inhibition, additive antiplatelet)
    val clinicalManagement: String,    // Safe practical guidance (always refer to physician)
    val evidenceSource: String,        // Source attribution (e.g. FDA DailyMed, MedlinePlus, CDSCO)
    val sourceUrl: String? = null,
    val sourceReviewDate: String? = null,  // Date of monograph review / SPL revision
    val isDirectlySourced: Boolean = false // True if directly extracted from official SPL monograph
) : Serializable

/**
 * Known allergen profile and its cross-reactive drug classes.
 */
data class DrugAllergenProfile(
    val allergenClass: String,         // e.g. PENICILLIN, SULFONAMIDE, NSAID
    val displayName: String,
    val memberDrugs: List<String>,      // Generics and brand equivalents in this class
    val crossReactiveClasses: List<String> = emptyList(), // e.g. Cephalosporins for Penicillin allergy
    val clinicalWarning: String
) : Serializable

/**
 * Active ingredients contained in a pharmaceutical product (handles single and fixed-dose combinations).
 */
data class ActiveIngredientInfo(
    val canonicalName: String,
    val activeIngredients: List<String>, // e.g. Combiflam -> ["Ibuprofen", "Paracetamol"]
    val drugClass: String,               // e.g. "NSAID", "Beta-Lactam Antibiotic"
    val defaultDosageForm: String = "tablet"
) : Serializable

/**
 * Detected drug-drug interaction between two specific medicines.
 */
data class DetectedDrugInteraction(
    val medicineA: String,
    val medicineB: String,
    val genericA: String,
    val genericB: String,
    val severity: InteractionSeverity,
    val clinicalEffect: String,
    val clinicalManagement: String,
    val evidenceSource: String,
    val sourceUrl: String? = null,
    val sourceReviewDate: String? = null,
    val isDirectlySourced: Boolean = false
) : Serializable

/**
 * Detected duplicate active ingredient across two products (e.g. Paracetamol in Dolo 650 + Crocin).
 */
data class DetectedDuplicateIngredient(
    val activeIngredient: String,
    val medicineA: String,
    val medicineB: String,
    val totalEstimatedStrength: String? = null,
    val clinicalRiskWarning: String
) : Serializable

/**
 * Detected duplicate active therapy against previously saved active medications.
 */
data class DetectedDuplicateMedicine(
    val newMedicineName: String,
    val activeMedicineName: String,
    val genericName: String,
    val activeMedicineStartDate: Long,
    val warningMessage: String
) : Serializable

/**
 * Detected drug allergy warning.
 */
data class DetectedAllergyAlert(
    val medicineName: String,
    val genericName: String,
    val matchedAllergy: String,
    val isDirectMatch: Boolean,         // True if exact class, false if cross-reactive class
    val severity: InteractionSeverity,
    val warningMessage: String
) : Serializable

/**
 * Detected strength or formulation caution.
 */
data class DetectedStrengthFormulationCaution(
    val medicineName: String,
    val genericName: String,
    val detectedStrength: String?,
    val detectedFormulation: String?,
    val cautionMessage: String
) : Serializable

/**
 * Comprehensive clinical safety evaluation report.
 */
data class ClinicalSafetyReport(
    val interactions: List<DetectedDrugInteraction> = emptyList(),
    val duplicateIngredients: List<DetectedDuplicateIngredient> = emptyList(),
    val duplicateTherapies: List<DetectedDuplicateMedicine> = emptyList(),
    val allergyAlerts: List<DetectedAllergyAlert> = emptyList(),
    val strengthFormulationCautions: List<DetectedStrengthFormulationCaution> = emptyList(),
    val unverifiedMedicines: List<String> = emptyList(),
    val unverifiedCombinations: List<Pair<String, String>> = emptyList(),
    val isAllergyProfileRecorded: Boolean = true
) : Serializable {

    val hasContraindications: Boolean
        get() = interactions.any { it.severity == InteractionSeverity.CONTRAINDICATED } ||
                allergyAlerts.any { it.severity == InteractionSeverity.CONTRAINDICATED }

    val hasMajorWarnings: Boolean
        get() = hasContraindications ||
                interactions.any { it.severity == InteractionSeverity.MAJOR } ||
                duplicateIngredients.isNotEmpty() ||
                allergyAlerts.any { it.severity == InteractionSeverity.MAJOR }

    val hasAnyAlerts: Boolean
        get() = interactions.isNotEmpty() ||
                duplicateIngredients.isNotEmpty() ||
                duplicateTherapies.isNotEmpty() ||
                allergyAlerts.isNotEmpty() ||
                strengthFormulationCautions.isNotEmpty() ||
                unverifiedMedicines.isNotEmpty() ||
                !isAllergyProfileRecorded

    /**
     * Generates a patient-friendly Markdown safety summary.
     */
    fun toMarkdown(): String {
        val sb = StringBuilder()
        sb.append("### 🛡️ Clinical Medication Safety Screening\n\n")

        if (!isAllergyProfileRecorded) {
            sb.append("> ⚠️ **Allergy Profile Unrecorded:** Your allergy profile is currently empty or unknown. An empty profile does not guarantee drug safety. Disclose any past allergies or adverse drug reactions to your healthcare provider.\n\n")
        }

        if (hasContraindications) {
            sb.append("> 🚨 **CRITICAL SAFETY ALERT:** One or more potential contraindications detected. Do not start or alter prescribed medications without urgent physician review.\n\n")
        }

        // 1. Drug-Drug Interactions
        if (interactions.isNotEmpty()) {
            sb.append("#### ⚡ Drug-Drug Interactions Detected:\n")
            interactions.forEach { inter ->
                val badge = when (inter.severity) {
                    InteractionSeverity.CONTRAINDICATED -> "🚨 CONTRAINDICATED"
                    InteractionSeverity.MAJOR -> "⚠️ MAJOR"
                    InteractionSeverity.MODERATE -> "⚡ MODERATE"
                    InteractionSeverity.MINOR -> "ℹ️ MINOR"
                    InteractionSeverity.UNKNOWN -> "❓ UNVERIFIED"
                }
                sb.append("• **${inter.medicineA}** + **${inter.medicineB}** [$badge]\n")
                sb.append("  - **Clinical Effect:** ${inter.clinicalEffect}\n")
                sb.append("  - **Guidance:** ${inter.clinicalManagement}\n")
                sb.append("  - *Source: ${inter.evidenceSource}*\n\n")
            }
        }

        // 2. Duplicate Active Ingredients
        if (duplicateIngredients.isNotEmpty()) {
            sb.append("#### ⚠️ Duplicate Active Ingredient Warning:\n")
            duplicateIngredients.forEach { dup ->
                sb.append("• **Shared Ingredient:** **${dup.activeIngredient}** in both *${dup.medicineA}* and *${dup.medicineB}*\n")
                sb.append("  - ${dup.clinicalRiskWarning}\n\n")
            }
        }

        // 3. Duplicate Therapies Across Prescriptions
        if (duplicateTherapies.isNotEmpty()) {
            sb.append("#### 📋 Duplicate Active Prescription Alert:\n")
            duplicateTherapies.forEach { dup ->
                sb.append("• ${dup.warningMessage}\n\n")
            }
        }

        // 4. Allergy Alerts
        if (allergyAlerts.isNotEmpty()) {
            sb.append("#### 🚫 Allergy & Hypersensitivity Alerts:\n")
            allergyAlerts.forEach { alert ->
                sb.append("• **${alert.medicineName}**: ${alert.warningMessage}\n\n")
            }
        }

        // 5. Strength & Formulation Cautions
        if (strengthFormulationCautions.isNotEmpty()) {
            sb.append("#### ⚖️ Strength & Formulation Considerations:\n")
            strengthFormulationCautions.forEach { caution ->
                sb.append("• **${caution.medicineName}**: ${caution.cautionMessage}\n\n")
            }
        }

        // 6. Unverified Medications & Combinations
        if (unverifiedMedicines.isNotEmpty() || unverifiedCombinations.isNotEmpty()) {
            sb.append("#### ℹ️ Clinical Data Limitations:\n")
            if (unverifiedMedicines.isNotEmpty()) {
                sb.append("• **Uncataloged Medications:** ${unverifiedMedicines.joinToString(", ")} could not be matched in MediGuard's verified clinical interaction database.\n")
            }
            if (unverifiedCombinations.isNotEmpty()) {
                val comboStr = unverifiedCombinations.joinToString("; ") { "${it.first} + ${it.second}" }
                sb.append("• **Unverified Combinations:** No documented interaction record found for: $comboStr.\n")
            }
            sb.append("  *Important: Absence of a documented interaction in MediGuard does NOT imply clinical compatibility. Always consult your prescribing doctor or pharmacist.*\n\n")
        }

        if (!hasAnyAlerts) {
            sb.append("✅ No known drug-drug interactions or duplicate active ingredients detected in MediGuard's verified database for these medications.\n\n")
            sb.append("*Clinical Notice: Never modify, stop, or start prescribed medicines without explicit instructions from your healthcare provider.*")
        }

        return sb.toString().trim()
    }
}
