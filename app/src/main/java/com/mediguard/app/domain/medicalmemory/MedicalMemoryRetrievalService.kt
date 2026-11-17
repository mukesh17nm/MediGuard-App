package com.mediguard.app.domain.medicalmemory

import java.util.Locale

/**
 * Encapsulates the user's personal medical context retrieved for a specific AI turn.
 */
data class PersonalMedicalContext(
    val userId: String,
    val summaryMarkdown: String,
    val relevantAllergies: List<String> = emptyList(),
    val activeMedicines: List<String> = emptyList(),
    val hasActiveAllergies: Boolean = false,
    val isMemoryEnabled: Boolean = true
)

/**
 * Service that retrieves the relevant personal medical history for a user
 * whenever they ask a question in MediGuard Talk.
 */
class MedicalMemoryRetrievalService(
    private val memoryRepository: MedicalMemoryRepository
) {

    /**
     * Builds the personalized medical context for an incoming user query.
     */
    suspend fun retrievePersonalContext(
        userId: String,
        userQuery: String
    ): PersonalMedicalContext {
        if (userId.isBlank() || userId == "guest") {
            return PersonalMedicalContext(
                userId = "guest",
                summaryMarkdown = "> ℹ️ *Guest Session: No personalized medical history is available. Medical advice is based strictly on general clinical evidence.*",
                isMemoryEnabled = false
            )
        }

        // 1. Check if user has enabled medical memory
        val isEnabled = memoryRepository.isMemoryEnabled(userId)
        if (!isEnabled) {
            return PersonalMedicalContext(
                userId = userId,
                summaryMarkdown = "",
                isMemoryEnabled = false
            )
        }

        // 2. Fetch all active memories for this user
        val allMemories = memoryRepository.getActiveMemories(userId)
        val profileItem = memoryRepository.getProfileMemory(userId)

        // 3. Filter and prioritize relevant memories according to the query
        val relevantMemories = filterRelevantMemories(allMemories, userQuery)

        // 4. Generate structured Markdown summary
        val summaryMarkdown = MedicalMemoryProcessor.generateSummaryMarkdown(profileItem, relevantMemories)

        val allergies = allMemories
            .filter { it.category == MedicalMemoryCategory.ALLERGY || it.category == MedicalMemoryCategory.ADVERSE_REACTION }
            .mapNotNull { it.activeIngredient ?: it.medicineName }
            .distinct()

        val activeMeds = allMemories
            .filter { it.category == MedicalMemoryCategory.MEDICATION && it.isActive }
            .mapNotNull { it.medicineName }
            .distinct()

        return PersonalMedicalContext(
            userId = userId,
            summaryMarkdown = summaryMarkdown,
            relevantAllergies = allergies,
            activeMedicines = activeMeds,
            hasActiveAllergies = allergies.isNotEmpty(),
            isMemoryEnabled = true
        )
    }

    /**
     * Filters and sorts memories based on the specific clinical query to prevent
     * token bloat while ensuring critical safety facts are ALWAYS included.
     */
    private fun filterRelevantMemories(
        memories: List<MedicalMemoryItem>,
        query: String
    ): List<MedicalMemoryItem> {
        val qLower = query.lowercase(Locale.ROOT)
        val result = mutableListOf<MedicalMemoryItem>()

        // RULE 1: Allergies & Adverse Reactions are ALWAYS included regardless of query (Safety Priority 1)
        val allergies = memories.filter { it.category == MedicalMemoryCategory.ALLERGY || it.category == MedicalMemoryCategory.ADVERSE_REACTION }
        result.addAll(allergies)

        // RULE 2: Currently active medications are ALWAYS included
        val activeMeds = memories.filter { it.category == MedicalMemoryCategory.MEDICATION && it.isActive }
        result.addAll(activeMeds)

        // RULE 3: Query asks about past prescriptions or previous doctor visits
        val isPrescriptionQuery = qLower.contains("prescri") || qLower.contains("doctor") || qLower.contains("last month") || qLower.contains("hospital")
        if (isPrescriptionQuery) {
            val prescriptions = memories.filter { it.category == MedicalMemoryCategory.PRESCRIPTION }
            result.addAll(prescriptions)
        }

        // RULE 4: Conditions are included if active
        val conditions = memories.filter { it.category == MedicalMemoryCategory.MEDICAL_CONDITION && it.isActive }
        result.addAll(conditions)

        // RULE 5: Symptoms are included if recent or query mentions pain, fever, or symptoms
        val isSymptomQuery = qLower.contains("symptom") || qLower.contains("feel") || qLower.contains("pain") || qLower.contains("fever") || qLower.contains("headache") || qLower.contains("cough")
        val symptoms = memories.filter { it.category == MedicalMemoryCategory.SYMPTOM && it.isActive }
        if (isSymptomQuery) {
            result.addAll(symptoms)
        } else {
            result.addAll(symptoms.take(3)) // Bounded recent symptoms
        }

        return result.distinctBy { it.id }
    }
}
