package com.mediguard.app.domain.medicalmemory

import java.io.Serializable

/**
 * Standard categories of personalized medical memory.
 */
enum class MedicalMemoryCategory {
    PERSONAL_PROFILE,      // Age, DOB, blood group, height, weight, emergency contact
    MEDICAL_CONDITION,     // Diagnosed or chronic medical conditions
    SYMPTOM,               // User-reported symptoms (with duration/onset; never auto-promoted to disease)
    ALLERGY,               // Confirmed, user-reported, or suspected drug allergies
    ADVERSE_REACTION,      // Adverse drug events / side effects experienced
    MEDICATION,            // Currently active prescribed medications
    PRESCRIPTION,          // Documented prescriptions with dates, doctor info, OCR confidence
    MEDICATION_HISTORY,    // Discontinued, completed, or historical medications
    FAMILY_HISTORY,        // Familial health history (voluntarily disclosed)
    MEDICAL_EVENT,         // Past surgeries, hospitalizations
    OTHER
}

/**
 * Verification level for medical memory facts.
 * Strictest safety rule: User-reported symptoms or allergies are NEVER marked as CLINICALLY_VERIFIED
 * without documented clinical/doctor confirmation.
 */
enum class MedicalMemoryVerificationStatus {
    USER_REPORTED,         // Directly stated by user in chat or manual profile
    CLINICALLY_VERIFIED,   // Backed by formal medical discharge summary or physician note
    SUSPECTED,             // Possible adverse reaction or unverified suspicion
    PRESCRIBED,            // Derived from a prescription document (does not guarantee consumption)
    UNVERIFIED,            // Extracted but unconfirmed
    CONFLICTING            // Conflicting statements detected between past and present reports
}

/**
 * Source of the extracted medical memory.
 */
enum class MedicalMemorySourceType {
    CHAT_CONVERSATION,     // MediGuard Talk multi-turn conversation
    PRESCRIPTION_OCR,      // Scanned prescription document
    MANUAL_MEDICINE,       // Manually registered medication
    DOSE_HISTORY,          // Adherence tracking log (Taken/Missed/Skipped)
    USER_PROFILE,          // Profile settings
    DOCTOR_REPORT          // Formal clinical report
}

/**
 * Individual discrete medical memory unit.
 */
data class MedicalMemoryItem(
    val id: String = java.util.UUID.randomUUID().toString(),
    val userId: String,
    val category: MedicalMemoryCategory,
    val title: String,
    val content: Map<String, String> = emptyMap(),
    val sourceType: MedicalMemorySourceType,
    val sourceId: String? = null,
    val confidence: Float = 1.0f,
    val verificationStatus: MedicalMemoryVerificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
    val recordedAt: Long = System.currentTimeMillis(),
    val effectiveDate: String = java.time.LocalDate.now().toString(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isActive: Boolean = true,
    val deletedAt: Long? = null,
    val syncStatus: String = "PENDING_INSERT"
) : Serializable {

    val activeIngredient: String?
        get() = content["active_ingredient"] ?: content["generic_name"] ?: content["chemical_constituent"] ?: content["allergen"]

    val medicineName: String?
        get() = content["medicine_name"] ?: content["drug_name"] ?: content["substance"]

    val reaction: String?
        get() = content["reaction"] ?: content["reported_reaction"] ?: content["symptom"]

    val severity: String?
        get() = content["severity"]
}

/**
 * High-level summarized medical memory context prepared for AI grounding.
 * Convenience layer that synthesizes active facts without overwriting original source records.
 */
data class PatientMedicalMemorySummary(
    val id: String = java.util.UUID.randomUUID().toString(),
    val userId: String,
    val summaryMarkdown: String,
    val structuredContent: Map<String, String> = emptyMap(),
    val version: Int = 1,
    val generatedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: String = "PENDING_INSERT"
) : Serializable
