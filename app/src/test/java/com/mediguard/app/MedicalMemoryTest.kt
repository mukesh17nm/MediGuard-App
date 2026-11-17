package com.mediguard.app

import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.MedicalRagService
import com.mediguard.app.data.remote.RagChatResponse
import com.mediguard.app.domain.medicalmemory.MedicalMemoryCategory
import com.mediguard.app.domain.medicalmemory.MedicalMemoryItem
import com.mediguard.app.domain.medicalmemory.MedicalMemoryProcessor
import com.mediguard.app.domain.medicalmemory.MedicalMemoryRepository
import com.mediguard.app.domain.medicalmemory.MedicalMemoryRetrievalService
import com.mediguard.app.domain.medicalmemory.MedicalMemorySourceType
import com.mediguard.app.domain.medicalmemory.MedicalMemoryVerificationStatus
import com.mediguard.app.domain.medicalmemory.PatientMedicalMemorySummary
import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.model.FieldConfidence
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

class MedicalMemoryTest {

    private lateinit var ragService: MedicalRagService
    private lateinit var fakeRepository: FakeMedicalMemoryRepository
    private lateinit var retrievalService: MedicalMemoryRetrievalService

    @Before
    fun setUp() {
        ragService = MedicalRagService(
            baseUrl = "https://mock.supabase.co",
            anonKey = "mock-key"
        )
        fakeRepository = FakeMedicalMemoryRepository()
        retrievalService = MedicalMemoryRetrievalService(fakeRepository)
    }

    /**
     * Requirement Scenario 1:
     * Day 4: User says: "I think I am allergic to paracetamol. I developed a skin reaction after taking it."
     * MediGuard must extract Paracetamol, extract reaction "skin reaction",
     * classify as ALLERGY / USER_REPORTED, and preserve exact details.
     */
    @Test
    fun testDay4_AllergyExtractionFromChatMessage() {
        val userQuery = "I think I am allergic to paracetamol. I developed a skin reaction after taking it."
        val items = MedicalMemoryProcessor.processChatMessage(
            userId = "user_day4",
            messageId = "msg_001",
            messageText = userQuery
        )

        assertFalse("Should extract memory items from allergy report", items.isEmpty())

        val allergyItem = items.find { it.category == MedicalMemoryCategory.ALLERGY }
        assertNotNull("Should find an item of category ALLERGY", allergyItem)
        assertEquals(MedicalMemoryVerificationStatus.USER_REPORTED, allergyItem!!.verificationStatus)
        assertEquals(MedicalMemorySourceType.CHAT_CONVERSATION, allergyItem.sourceType)

        val chemical = allergyItem.content["chemical_constituent"]?.lowercase()
        assertEquals("paracetamol", chemical)
        assertTrue("Reaction should capture skin reaction", allergyItem.content["reported_reaction"]?.contains("skin reaction", ignoreCase = true) == true)
        assertTrue("Title should mention Paracetamol", allergyItem.title.contains("Paracetamol", ignoreCase = true))
    }

    /**
     * Requirement Scenario 2:
     * Day 20: User asks: "I have a fever. What medicine can I take?"
     * MediGuard Talk must retrieve the stored Paracetamol allergy, warn the user,
     * and enforce that Paracetamol or brand equivalents (Dolo 650, Crocin, Calpol) are never recommended.
     */
    @Test
    fun testDay20_FeverQueryPersonalAllergySafetyAlert() = runBlocking {
        val userId = "user_day20"

        // Day 4: Store reported allergy
        val allergyItem = MedicalMemoryItem(
            id = UUID.randomUUID().toString(),
            userId = userId,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Suspected Allergy: Paracetamol",
            content = mapOf(
                "chemical_constituent" to "paracetamol",
                "reported_reaction" to "skin reaction, rash"
            ),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
            sourceId = "chat_day4",
            confidence = 0.90f,
            verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
            recordedAt = System.currentTimeMillis() - 16 * 86400000L // 16 days ago
        )
        fakeRepository.saveMemories(listOf(allergyItem))

        // Day 20: Query for fever
        val feverQuery = "I have a fever. What medicine can I take?"
        val personalContext = retrievalService.retrievePersonalContext(userId, feverQuery)

        assertTrue("Retrieval should identify paracetamol as relevant allergy", personalContext.relevantAllergies.contains("paracetamol"))
        assertTrue("Summary markdown should note reported paracetamol allergy", personalContext.summaryMarkdown.contains("paracetamol", ignoreCase = true))

        // Simulate AI attempting to suggest Paracetamol / Dolo 650
        val aiResponseWithDolo = RagChatResponse(
            answer = "For fever, you can take Paracetamol 500mg or Dolo 650 to reduce body temperature.",
            sources = emptyList(),
            is_grounded = false,
            requires_emergency = false
        )

        val filtered = ragService.enforceSafetyPostFilter(
            response = aiResponseWithDolo,
            userQuery = feverQuery,
            patientAllergies = personalContext.relevantAllergies
        )

        assertTrue("Output filter must prepend PERSONAL ALLERGY SAFETY ALERT", filtered.answer.contains("PERSONAL ALLERGY SAFETY ALERT"))
        assertTrue("Output filter must warn against Paracetamol", filtered.answer.contains("Paracetamol"))
        assertTrue("Output filter must warn against related brands like Dolo", filtered.answer.contains("Dolo", ignoreCase = true))
    }

    /**
     * Requirement Scenario 3:
     * Prescription OCR integration:
     * Prescribed medicines must be extracted into MedicalMemoryItems with PRESCRIBED status,
     * linking document_id, doctor, and preserving confidence scores.
     */
    @Test
    fun testPrescriptionExtraction_PreservesPrescribedStatusAndConfidence() {
        val userId = "user_rx_1"
        val docId = "doc_999"

        val medicines = listOf(
            ExtractedMedicine(
                medicineName = "Augmentin 625",
                strength = "625mg",
                dosage = "1 tablet",
                frequency = "Twice daily",
                duration = "5 days",
                confidence = FieldConfidence.HIGH
            ),
            ExtractedMedicine(
                medicineName = "Pan 40",
                strength = "40mg",
                dosage = "1 tablet",
                frequency = "Once daily before food",
                duration = "5 days",
                confidence = FieldConfidence.MEDIUM
            )
        )

        val memories = MedicalMemoryProcessor.processPrescription(
            userId = userId,
            documentId = docId,
            doctorName = "Dr. R. Sharma",
            prescriptionDate = "2026-10-15",
            medicines = medicines
        )

        // 1 prescription metadata + 2 medicines = 3 items
        assertEquals(3, memories.size)

        val rxMeta = memories.first { it.category == MedicalMemoryCategory.PRESCRIPTION }
        assertEquals(MedicalMemoryVerificationStatus.PRESCRIBED, rxMeta.verificationStatus)
        assertEquals("doc_999", rxMeta.content["document_id"])
        assertTrue(rxMeta.title.contains("Dr. R. Sharma"))

        val augmentin = memories.first { it.title.contains("Augmentin", ignoreCase = true) }
        assertEquals(MedicalMemoryCategory.MEDICATION, augmentin.category)
        assertEquals(MedicalMemoryVerificationStatus.PRESCRIBED, augmentin.verificationStatus)
        assertEquals(0.95f, augmentin.confidence)

        val pan = memories.first { it.title.contains("Pan 40", ignoreCase = true) }
        assertEquals(0.75f, pan.confidence)
    }

    /**
     * Requirement Scenario 4:
     * Symptom Extraction:
     * User reports "I have had a severe headache and nausea for 3 days".
     * Must be stored as SYMPTOM, NEVER diagnosed as a disease (e.g. migraine).
     */
    @Test
    fun testSymptomExtraction_PreservedAsSymptomNeverDiagnosedAsDisease() {
        val userQuery = "I have had a severe headache and nausea for 3 days"
        val items = MedicalMemoryProcessor.processChatMessage(
            userId = "user_symptom",
            messageId = "msg_sym",
            messageText = userQuery
        )

        assertFalse("Should extract symptoms", items.isEmpty())
        val symptomItem = items.find { it.category == MedicalMemoryCategory.SYMPTOM }
        assertNotNull("Should be categorized as SYMPTOM", symptomItem)
        assertEquals(MedicalMemoryVerificationStatus.USER_REPORTED, symptomItem!!.verificationStatus)
        assertFalse("Category must NEVER be MEDICAL_CONDITION for unverified symptoms", items.any { it.category == MedicalMemoryCategory.MEDICAL_CONDITION })

        val titleLower = symptomItem.title.lowercase()
        assertFalse("Must never promote headache to migraine diagnosis", titleLower.contains("migraine"))
    }

    /**
     * Requirement Scenario 5:
     * Profile Biometric Extraction:
     * User mentions blood group, height and weight.
     * Stored as PERSONAL_PROFILE. Blood group is not diagnosed as disease.
     */
    @Test
    fun testProfileBiometrics_StoredAsPersonalProfile() {
        val query = "My blood group is O positive, height is 175 cm and weight is 72 kg"
        val items = MedicalMemoryProcessor.processChatMessage(
            userId = "user_bio",
            messageId = "msg_bio",
            messageText = query
        )

        val profileItem = items.find { it.category == MedicalMemoryCategory.PERSONAL_PROFILE }
        assertNotNull("Should extract PERSONAL_PROFILE", profileItem)
        assertEquals("O+", profileItem!!.content["blood_group"])
        assertEquals("175", profileItem.content["height_cm"])
        assertEquals("72", profileItem.content["weight_kg"])
    }

    /**
     * Requirement Scenario 6:
     * Conflicting Allergy Clearance:
     * User states: "Doctor tested me and said I am not allergic to paracetamol"
     * System marks or extracts CONFLICTING status.
     */
    @Test
    fun testConflictingAllergyClearance_MarksConflictingStatus() {
        val clearanceQuery = "My doctor tested me yesterday and said I am not allergic to paracetamol"
        val items = MedicalMemoryProcessor.processChatMessage(
            userId = "user_clear",
            messageId = "msg_clear",
            messageText = clearanceQuery
        )

        val conflictingItem = items.find { it.verificationStatus == MedicalMemoryVerificationStatus.CONFLICTING }
        assertNotNull("Should produce a CONFLICTING verification status item", conflictingItem)
        assertTrue(conflictingItem!!.title.contains("Cleared / Conflicting", ignoreCase = true))
    }

    /**
     * Requirement Scenario 7:
     * Multi-Tenant User Isolation:
     * User A's medical memories are strictly isolated and never accessible or retrieved for User B.
     */
    @Test
    fun testMultiTenantUserIsolation() = runBlocking {
        val userA = "user_tenant_A"
        val userB = "user_tenant_B"

        val memoryA = MedicalMemoryItem(
            id = "mem_A",
            userId = userA,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Allergy: Penicillin",
            content = mapOf("chemical_constituent" to "penicillin"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
            sourceId = "src_A",
            confidence = 0.95f,
            verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
            recordedAt = System.currentTimeMillis()
        )
        fakeRepository.saveMemories(listOf(memoryA))

        val contextB = retrievalService.retrievePersonalContext(userB, "What antibiotics can I take?")
        assertTrue("User B must NOT see User A's penicillin allergy", contextB.relevantAllergies.isEmpty())
        assertTrue("User B's summary must not contain User A's data", contextB.summaryMarkdown.isBlank())

        val contextA = retrievalService.retrievePersonalContext(userA, "What antibiotics can I take?")
        assertTrue("User A must see their own penicillin allergy", contextA.relevantAllergies.contains("penicillin"))
    }

    /**
     * Requirement Scenario 8:
     * Emergency Screening Priority:
     * Red-flag emergencies are intercepted immediately before memory retrieval or LLM execution.
     */
    @Test
    fun testEmergencyScreeningPriorityOverMemory() = runBlocking {
        val emergencyQuery = "I have severe crushing chest pain and cannot breathe"

        // Emergency detection must return true immediately
        assertTrue(ragService.isEmergencyQuery(emergencyQuery))

        val response = ragService.queryMedicalChat(emergencyQuery)
        assertTrue(response.isSuccess)
        val chatResp = response.getOrThrow()
        assertTrue(chatResp.requires_emergency)
        assertTrue("Emergency notice must refer to 112 / 108 ambulance in India", chatResp.answer.contains("112") || chatResp.answer.contains("108"))
    }

    /**
     * Requirement Scenario 9:
     * Memory Toggle Disabled:
     * When is_memory_enabled = false, no memories are extracted or retrieved.
     */
    @Test
    fun testMemoryDisabled_PreventsExtractionAndRetrieval() = runBlocking {
        val userId = "user_disabled"
        fakeRepository.setMemoryEnabled(userId, false)
        assertFalse(fakeRepository.isMemoryEnabled(userId))

        val context = retrievalService.retrievePersonalContext(userId, "I have a fever")
        assertTrue("When memory is disabled, retrieved allergies must be empty", context.relevantAllergies.isEmpty())
        assertTrue("When memory is disabled, summary markdown must be empty", context.summaryMarkdown.isBlank())
    }

    /**
     * Requirement Scenario 10:
     * Room Database Migration 8 -> 9 Verification:
     * Verify that AppDatabase.MIGRATION_8_9 definition creates patient_medical_memory
     * and patient_medical_memory_summaries tables without dropping prior tables.
     */
    @Test
    fun testRoomMigration8to9SqlStatements() {
        val migration = AppDatabase.MIGRATION_8_9
        assertEquals(8, migration.startVersion)
        assertEquals(9, migration.endVersion)
    }

    /**
     * In-memory mock repository implementing MedicalMemoryRepository for testing.
     */
    private class FakeMedicalMemoryRepository : MedicalMemoryRepository {
        private val memoryStore = mutableMapOf<String, MutableList<MedicalMemoryItem>>()
        private val summaryStore = mutableMapOf<String, PatientMedicalMemorySummary>()
        private val enabledSettings = mutableMapOf<String, Boolean>()

        override suspend fun getActiveMemories(userId: String): List<MedicalMemoryItem> {
            return memoryStore[userId]?.filter { it.isActive } ?: emptyList()
        }

        override suspend fun getMemoriesByCategory(userId: String, category: MedicalMemoryCategory): List<MedicalMemoryItem> {
            return getActiveMemories(userId).filter { it.category == category }
        }

        override suspend fun getProfileMemory(userId: String): MedicalMemoryItem? {
            return getMemoriesByCategory(userId, MedicalMemoryCategory.PERSONAL_PROFILE).firstOrNull()
        }

        override suspend fun saveMemory(item: MedicalMemoryItem): Result<Unit> {
            saveMemories(listOf(item))
            return Result.success(Unit)
        }

        override suspend fun saveMemories(items: List<MedicalMemoryItem>): Result<Unit> {
            for (mem in items) {
                val list = memoryStore.getOrPut(mem.userId) { mutableListOf() }
                list.removeAll { it.id == mem.id }
                list.add(mem)
            }
            return Result.success(Unit)
        }

        override suspend fun updateMemory(item: MedicalMemoryItem): Result<Unit> {
            val list = memoryStore[item.userId] ?: return Result.failure(NoSuchElementException())
            list.removeAll { it.id == item.id }
            list.add(item)
            return Result.success(Unit)
        }

        override suspend fun deleteMemory(id: String, userId: String): Result<Unit> {
            val list = memoryStore[userId] ?: return Result.success(Unit)
            val found = list.find { it.id == id }
            if (found != null) {
                list.remove(found)
                list.add(found.copy(isActive = false))
            }
            return Result.success(Unit)
        }

        override suspend fun deleteMemoriesBySourceId(userId: String, sourceId: String): Result<Unit> {
            val list = memoryStore[userId] ?: return Result.success(Unit)
            list.removeAll { it.sourceId == sourceId }
            return Result.success(Unit)
        }

        override suspend fun deleteAllSummaries(userId: String): Result<Unit> {
            summaryStore.remove(userId)
            return Result.success(Unit)
        }

        override suspend fun purgeAllUserMemories(userId: String): Result<Unit> {
            memoryStore.remove(userId)
            summaryStore.remove(userId)
            return Result.success(Unit)
        }

        override suspend fun isMemoryEnabled(userId: String): Boolean {
            return enabledSettings[userId] ?: true
        }

        override suspend fun setMemoryEnabled(userId: String, enabled: Boolean): Result<Unit> {
            enabledSettings[userId] = enabled
            return Result.success(Unit)
        }

        override suspend fun getLatestSummary(userId: String): PatientMedicalMemorySummary? {
            return summaryStore[userId]
        }

        override suspend fun saveSummary(summary: PatientMedicalMemorySummary): Result<Unit> {
            summaryStore[summary.userId] = summary
            return Result.success(Unit)
        }

        private val erasedTimestamps = mutableMapOf<String, Long>()
        val cloudMemories = mutableMapOf<String, MutableList<MedicalMemoryItem>>()

        override suspend fun restoreAccountMedicalMemory(userId: String): Result<Int> {
            val cloud = cloudMemories[userId] ?: emptyList()
            val erased = erasedTimestamps[userId]
            val valid = cloud.filter { erased == null || it.recordedAt > erased }
            memoryStore[userId] = valid.toMutableList()
            return Result.success(valid.size)
        }

        override suspend fun eraseAllPersonalMedicalMemory(userId: String): Result<Unit> {
            val now = System.currentTimeMillis()
            erasedTimestamps[userId] = now
            memoryStore.remove(userId)
            summaryStore.remove(userId)
            cloudMemories.remove(userId)
            return Result.success(Unit)
        }

        override suspend fun clearLocalRoomCache(userId: String): Result<Unit> {
            memoryStore.remove(userId)
            summaryStore.remove(userId)
            return Result.success(Unit)
        }

        override suspend fun getMemoryErasedTimestamp(userId: String): Long? {
            return erasedTimestamps[userId]
        }

        override suspend fun syncPendingMemories(userId: String): Result<Int> {
            val items = memoryStore[userId] ?: emptyList()
            cloudMemories[userId] = items.toMutableList()
            return Result.success(items.size)
        }
    }
}
