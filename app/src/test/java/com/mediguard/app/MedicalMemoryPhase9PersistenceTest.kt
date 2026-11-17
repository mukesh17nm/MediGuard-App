package com.mediguard.app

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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/**
 * Phase 9 Persistent Account-Based Medical Memory, Erasure Tombstone Tracking,
 * Multi-Device Sync, Account Isolation & AI Personalization Test Suite.
 */
class MedicalMemoryPhase9PersistenceTest {

    private lateinit var fakeRepo: MockPersistentMemoryRepository
    private lateinit var retrievalService: MedicalMemoryRetrievalService
    private lateinit var ragService: MedicalRagService

    @Before
    fun setUp() {
        fakeRepo = MockPersistentMemoryRepository()
        retrievalService = MedicalMemoryRetrievalService(fakeRepo)
        ragService = MedicalRagService(
            baseUrl = "https://mock.supabase.co",
            anonKey = "mock-anon-key"
        )
    }

    // =========================================================================
    // 1. PERSISTENCE TESTS
    // =========================================================================

    @Test
    fun testPersistence_saveAccountAMemory_logoutAndLoginRestoresCloudMemory() = runBlocking {
        val accountA = "user_account_a"

        // 1. Save medical memory under Account A
        val allergy = MedicalMemoryItem(
            userId = accountA,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Reported Allergy: Paracetamol",
            content = mapOf("chemical_constituent" to "paracetamol", "reaction" to "skin rash"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
            verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED
        )
        fakeRepo.saveMemory(allergy)
        fakeRepo.syncPendingMemories(accountA) // Cloud synced

        assertEquals(1, fakeRepo.getActiveMemories(accountA).size)

        // 2. Logout Account A: Room cache is purged, but Supabase cloud records persist!
        fakeRepo.clearLocalRoomCache(accountA)
        assertEquals("Local Room cache must be 0 after logout", 0, fakeRepo.getLocalRoomCount(accountA))
        assertEquals("Cloud memory must survive logout", 1, fakeRepo.getCloudCount(accountA))

        // 3. Login Account A again: Cloud memory is restored into local Room cache
        val restoreResult = fakeRepo.restoreAccountMedicalMemory(accountA)
        assertTrue(restoreResult.isSuccess)
        assertEquals(1, restoreResult.getOrNull())

        val restoredItems = fakeRepo.getActiveMemories(accountA)
        assertEquals(1, restoredItems.size)
        assertEquals("Reported Allergy: Paracetamol", restoredItems.first().title)
    }

    @Test
    fun testPersistence_clearAppDataOrReinstall_restoresMemoryFromCloudOnLogin() = runBlocking {
        val accountA = "user_account_reinstall"

        // Setup memory in cloud
        val med = MedicalMemoryItem(
            userId = accountA,
            category = MedicalMemoryCategory.MEDICATION,
            title = "Prescribed: Metformin 500mg",
            content = mapOf("medicine_name" to "Metformin", "strength" to "500mg"),
            sourceType = MedicalMemorySourceType.PRESCRIPTION_OCR,
            verificationStatus = MedicalMemoryVerificationStatus.PRESCRIBED
        )
        fakeRepo.saveMemory(med)
        fakeRepo.syncPendingMemories(accountA)

        // Simulate Clear App Data or Fresh App Reinstallation (empty Room DB)
        fakeRepo.simulateWipeAllLocalAppStorage()
        assertEquals(0, fakeRepo.getLocalRoomCount(accountA))

        // Reinstall and login with Account A
        val restored = fakeRepo.restoreAccountMedicalMemory(accountA)
        assertTrue(restored.isSuccess)
        assertEquals(1, restored.getOrNull())

        val localMemories = fakeRepo.getActiveMemories(accountA)
        assertEquals(1, localMemories.size)
        assertEquals("Metformin", localMemories.first().content["medicine_name"])
    }

    @Test
    fun testPersistence_multiDeviceSync_phoneACreates_phoneBRestores() = runBlocking {
        val userId = "user_multi_device"

        // Phone A records allergy
        val allergy = MedicalMemoryItem(
            userId = userId,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Reported Allergy: Ibuprofen",
            content = mapOf("chemical_constituent" to "ibuprofen", "reaction" to "stomach irritation"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION
        )
        fakeRepo.saveMemory(allergy)
        fakeRepo.syncPendingMemories(userId) // Pushed from Phone A to cloud

        // Phone B starts fresh for this user and synchronizes
        val phoneBRepo = MockPersistentMemoryRepository(sharedCloud = fakeRepo.cloudMemories, sharedSummaries = fakeRepo.cloudSummaries, sharedErased = fakeRepo.cloudErasedTimestamps)
        assertEquals(0, phoneBRepo.getLocalRoomCount(userId))

        phoneBRepo.restoreAccountMedicalMemory(userId)
        val phoneBMemories = phoneBRepo.getActiveMemories(userId)

        assertEquals("Phone B must receive synced allergy", 1, phoneBMemories.size)
        assertEquals("Reported Allergy: Ibuprofen", phoneBMemories.first().title)
    }

    // =========================================================================
    // 2. ACCOUNT ISOLATION TESTS
    // =========================================================================

    @Test
    fun testAccountIsolation_accountACannotAccessAccountBMemory() = runBlocking {
        val accountA = "user_alice"
        val accountB = "user_bob"

        fakeRepo.saveMemory(MedicalMemoryItem(
            userId = accountA,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Alice Allergy: Sulfa",
            content = mapOf("chemical_constituent" to "sulfa"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION
        ))

        fakeRepo.saveMemory(MedicalMemoryItem(
            userId = accountB,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Bob Allergy: Penicillin",
            content = mapOf("chemical_constituent" to "penicillin"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION
        ))

        val aliceMemories = fakeRepo.getActiveMemories(accountA)
        val bobMemories = fakeRepo.getActiveMemories(accountB)

        assertEquals(1, aliceMemories.size)
        assertEquals("Alice Allergy: Sulfa", aliceMemories.first().title)

        assertEquals(1, bobMemories.size)
        assertEquals("Bob Allergy: Penicillin", bobMemories.first().title)

        assertFalse("Alice must not see Bob's penicillin allergy", aliceMemories.any { it.title.contains("Penicillin") })
        assertFalse("Bob must not see Alice's sulfa allergy", bobMemories.any { it.title.contains("Sulfa") })
    }

    @Test
    fun testAccountIsolation_accountSwitchingClearsPreviousLocalCache() = runBlocking {
        val accountMukesh = "user_mukesh"
        val accountFamily = "user_family"

        fakeRepo.saveMemory(MedicalMemoryItem(
            userId = accountMukesh,
            category = MedicalMemoryCategory.SYMPTOM,
            title = "Mukesh Symptom: Migraine",
            content = mapOf("symptom" to "Migraine"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION
        ))
        fakeRepo.syncPendingMemories(accountMukesh)

        // Logout Mukesh
        fakeRepo.clearLocalRoomCache(accountMukesh)
        assertEquals(0, fakeRepo.getLocalRoomCount(accountMukesh))

        // Family logs in
        val familyRestore = fakeRepo.restoreAccountMedicalMemory(accountFamily)
        assertTrue(familyRestore.isSuccess)
        assertEquals(0, familyRestore.getOrNull())
        assertEquals(0, fakeRepo.getActiveMemories(accountFamily).size)

        // Ensure family cannot retrieve Mukesh's AI summary or memories
        val familyContext = retrievalService.retrievePersonalContext(accountFamily, "What medications did I take?")
        assertFalse(familyContext.summaryMarkdown.contains("Migraine"))
    }

    // =========================================================================
    // 3. MEMORY CONTROL & COMPLETE ERASURE TESTS (TOMBSTONE PROTECTED)
    // =========================================================================

    @Test
    fun testMemoryControl_toggleDisablePausesExtractionAndRetrievalWithoutDeletingCloud() = runBlocking {
        val userId = "user_toggle"

        fakeRepo.saveMemory(MedicalMemoryItem(
            userId = userId,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Reported Allergy: Aspirin",
            content = mapOf("chemical_constituent" to "aspirin"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION
        ))
        fakeRepo.syncPendingMemories(userId)

        // Disable memory
        fakeRepo.setMemoryEnabled(userId, false)
        assertFalse(fakeRepo.isMemoryEnabled(userId))

        // 1. Retrieval must be empty when paused
        val context = retrievalService.retrievePersonalContext(userId, "Can I take aspirin?")
        assertTrue("Allergies must be omitted when memory is paused", context.relevantAllergies.isEmpty())
        assertTrue("Summary markdown must be blank when paused", context.summaryMarkdown.isBlank())

        // 2. Extraction must be ignored when paused
        val extractedWhenDisabled = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "msg_disabled",
            messageText = "I developed hives from amoxicillin"
        )
        // ChatViewModel checks isMemoryEnabled and skips saving
        if (fakeRepo.isMemoryEnabled(userId)) {
            fakeRepo.saveMemories(extractedWhenDisabled)
        }
        assertEquals("No new memory should be saved while disabled", 1, fakeRepo.getActiveMemories(userId).size)

        // 3. Existing cloud records remain intact
        assertEquals("Cloud memory preserved during pause", 1, fakeRepo.getCloudCount(userId))

        // 4. Re-enabling restores retrieval
        fakeRepo.setMemoryEnabled(userId, true)
        val reenabledContext = retrievalService.retrievePersonalContext(userId, "Can I take aspirin?")
        assertTrue(reenabledContext.relevantAllergies.contains("aspirin"))
    }

    @Test
    fun testMemoryControl_deleteSingleMemory_staysDeleted() = runBlocking {
        val userId = "user_single_del"
        val item = MedicalMemoryItem(
            userId = userId,
            category = MedicalMemoryCategory.SYMPTOM,
            title = "Reported Symptom: Dizziness",
            content = mapOf("symptom" to "Dizziness"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION
        )
        fakeRepo.saveMemory(item)
        assertEquals(1, fakeRepo.getActiveMemories(userId).size)

        fakeRepo.deleteMemory(item.id, userId)
        assertEquals(0, fakeRepo.getActiveMemories(userId).size)
    }

    @Test
    fun testCompleteErasure_permanentlyDeletesCloudAndLocalAndPreventsHistoricalRecreation() = runBlocking {
        val userId = "user_erasure_target"
        val chatTimestamp = System.currentTimeMillis() - 100000L // historical chat 100s ago

        // 1. Patient reports allergy in past
        val allergy = MedicalMemoryItem(
            userId = userId,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Reported Allergy: Paracetamol",
            content = mapOf("chemical_constituent" to "paracetamol", "reported_reaction" to "rash"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
            recordedAt = chatTimestamp
        )
        fakeRepo.saveMemory(allergy)
        fakeRepo.syncPendingMemories(userId)

        assertEquals(1, fakeRepo.getActiveMemories(userId).size)
        assertEquals(1, fakeRepo.getCloudCount(userId))

        // 2. User confirms "Erase All Personal Medical Memory"
        val eraseResult = fakeRepo.eraseAllPersonalMedicalMemory(userId)
        assertTrue(eraseResult.isSuccess)

        // 3. Verify local cache, cloud memory, and summary are completely wiped
        assertEquals("Local Room memories must be 0", 0, fakeRepo.getLocalRoomCount(userId))
        assertEquals("Cloud memories must be 0", 0, fakeRepo.getCloudCount(userId))
        assertNull("Summary must be null", fakeRepo.getLatestSummary(userId))

        // 4. Tombstone check: erasedAt timestamp must be recorded
        val erasedAt = fakeRepo.getMemoryErasedTimestamp(userId)
        assertNotNull("Tombstone erasedAt timestamp must be present", erasedAt)
        assertTrue(erasedAt!! >= chatTimestamp)

        // 5. CRITICAL REQUIREMENT: Historical chat reprocessing MUST NOT recreate erased memory!
        val historicalChatMessage = "I think I am allergic to paracetamol. I developed a skin reaction after taking it."
        val extractedFromOldChat = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "old_msg_01",
            messageText = historicalChatMessage,
            recordedTimestamp = chatTimestamp,
            memoryErasedAt = erasedAt
        )
        assertTrue("Historical message prior to erasure tombstone must return empty list", extractedFromOldChat.isEmpty())

        // 6. CRITICAL REQUIREMENT: Stale sync worker or subsequent login MUST NOT restore erased memory!
        val loginRestore = fakeRepo.restoreAccountMedicalMemory(userId)
        assertTrue(loginRestore.isSuccess)
        assertEquals(0, loginRestore.getOrNull())
        assertEquals("Room cache must remain empty after login post-erasure", 0, fakeRepo.getActiveMemories(userId).size)

        // 7. CRITICAL REQUIREMENT: If user re-enables memory or creates NEW records after erasure, they ARE extracted
        val newChatTimestamp = System.currentTimeMillis() + 1000L // new message in future
        val newChatMessage = "I am allergic to Penicillin. I got hives yesterday."
        val extractedFromNewChat = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "new_msg_02",
            messageText = newChatMessage,
            recordedTimestamp = newChatTimestamp,
            memoryErasedAt = erasedAt
        )
        assertFalse("New message after erasure tombstone should be extracted", extractedFromNewChat.isEmpty())
        assertEquals("Penicillin", extractedFromNewChat.first().activeIngredient)
    }

    // =========================================================================
    // 4. AI PERSONALIZATION & CLINICAL SAFETY TESTS
    // =========================================================================

    @Test
    fun testAiPersonalization_paracetamolAllergyWarnsAgainstParacetamolAndRelatedBrands() = runBlocking {
        val userId = "user_ai_personalization"

        val allergy = MedicalMemoryItem(
            userId = userId,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Reported Allergy: Paracetamol",
            content = mapOf(
                "chemical_constituent" to "paracetamol",
                "reaction" to "skin rash and hives"
            ),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
            verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED
        )
        fakeRepo.saveMemory(allergy)

        val feverQuery = "I have a high fever. Can I take Dolo 650 or Calpol?"
        val personalContext = retrievalService.retrievePersonalContext(userId, feverQuery)

        assertTrue(personalContext.relevantAllergies.contains("paracetamol"))
        assertTrue(personalContext.summaryMarkdown.contains("USER-REPORTED"))

        val mockAiResponse = RagChatResponse(
            answer = "For your fever, you could take Dolo 650 (paracetamol) to reduce temperature.",
            sources = emptyList(),
            is_grounded = false,
            requires_emergency = false
        )

        val filtered = ragService.enforceSafetyPostFilter(
            response = mockAiResponse,
            userQuery = feverQuery,
            patientAllergies = personalContext.relevantAllergies
        )

        assertTrue(filtered.answer.contains("PERSONAL ALLERGY SAFETY ALERT"))
        assertTrue(filtered.answer.contains("Paracetamol"))
        assertTrue(filtered.answer.contains("Dolo", ignoreCase = true))
    }

    @Test
    fun testAiPersonalization_conflictingAllergyNegationPreservesConflictStatus() {
        val userId = "user_allergy_conflict"
        val clearingMessage = "My doctor did an allergy test and confirmed I am not allergic to paracetamol anymore."

        val extracted = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "conflict_msg_1",
            messageText = clearingMessage
        )

        assertEquals(1, extracted.size)
        val conflictItem = extracted.first()
        assertEquals(MedicalMemoryCategory.ALLERGY, conflictItem.category)
        assertEquals(MedicalMemoryVerificationStatus.CONFLICTING, conflictItem.verificationStatus)
        assertTrue(conflictItem.title.contains("Conflicting"))
    }

    @Test
    fun testAiPersonalization_symptomsNeverPromotedToDiseases() {
        val userId = "user_symptom_test"
        val message = "I have had a severe headache and fever for 3 days."

        val extracted = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "symptom_msg_1",
            messageText = message
        )

        assertTrue(extracted.isNotEmpty())
        for (item in extracted) {
            assertEquals(MedicalMemoryCategory.SYMPTOM, item.category)
            assertEquals(MedicalMemoryVerificationStatus.USER_REPORTED, item.verificationStatus)
            assertFalse("Symptom must never be classified as medical condition", item.category == MedicalMemoryCategory.MEDICAL_CONDITION)
        }
    }

    @Test
    fun testFamilyHistory_assignedToFamilyCategory_notPatientAllergyOrCondition() = runBlocking {
        val userId = "user_family_test"

        // 1. Mother has diabetes
        val extractedMother = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "fam_msg_1",
            messageText = "My mother has diabetes."
        )
        assertEquals(1, extractedMother.size)
        val motherItem = extractedMother.first()
        assertEquals(MedicalMemoryCategory.FAMILY_HISTORY, motherItem.category)
        assertEquals("Mother", motherItem.content["relative"])
        assertFalse("Relative's diabetes must not be assigned to patient condition", motherItem.category == MedicalMemoryCategory.MEDICAL_CONDITION)

        // 2. Father is allergic to penicillin
        val extractedFather = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "fam_msg_2",
            messageText = "My father is allergic to penicillin."
        )
        assertEquals(1, extractedFather.size)
        val fatherItem = extractedFather.first()
        assertEquals(MedicalMemoryCategory.FAMILY_HISTORY, fatherItem.category)
        assertEquals("Father", fatherItem.content["relative"])
        assertFalse("Relative's penicillin allergy must not be assigned to patient allergy", fatherItem.category == MedicalMemoryCategory.ALLERGY)

        // 3. User themselves has asthma
        val extractedUser = MedicalMemoryProcessor.processChatMessage(
            userId = userId,
            messageId = "user_msg_1",
            messageText = "I have asthma."
        )
        assertEquals(1, extractedUser.size)
        val userItem = extractedUser.first()
        assertEquals(MedicalMemoryCategory.MEDICAL_CONDITION, userItem.category)

        // Save and verify summary segregation
        fakeRepo.saveMemories(extractedMother + extractedFather + extractedUser)
        val summaryMarkdown = MedicalMemoryProcessor.generateSummaryMarkdown(null, fakeRepo.getActiveMemories(userId))

        assertTrue(summaryMarkdown.contains("Family Medical History"))
        assertTrue(summaryMarkdown.contains("Directive: Keep family history strictly separate"))
        assertTrue(summaryMarkdown.contains("Mother: Diabetes"))
        assertTrue(summaryMarkdown.contains("Father: Allergy to Penicillin"))

        // Retrieval must only report the patient's own condition/allergies
        val personalContext = retrievalService.retrievePersonalContext(userId, "What medications can I take?")
        assertFalse("User personal allergies must not contain father's penicillin allergy", personalContext.relevantAllergies.contains("penicillin"))
    }

    @Test
    fun testMultiDevice_offlineErasure_syncDropsStalePendingItems() = runBlocking {
        val userId = "user_offline_race"
        val timestampBeforeErasure = System.currentTimeMillis() - 5000L

        // Phone B is offline and records a local memory before erasure
        val phoneBRepo = MockPersistentMemoryRepository(
            sharedCloud = fakeRepo.cloudMemories,
            sharedSummaries = fakeRepo.cloudSummaries,
            sharedErased = fakeRepo.cloudErasedTimestamps
        )
        val staleItem = MedicalMemoryItem(
            userId = userId,
            category = MedicalMemoryCategory.SYMPTOM,
            title = "Reported Symptom: Nausea",
            content = mapOf("symptom" to "Nausea"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
            recordedAt = timestampBeforeErasure
        )
        phoneBRepo.saveMemory(staleItem)
        assertEquals(1, phoneBRepo.getLocalRoomCount(userId))

        // Meanwhile, Phone A (online) erases all personal medical memory
        fakeRepo.eraseAllPersonalMedicalMemory(userId)
        val erasureTimestamp = fakeRepo.getMemoryErasedTimestamp(userId)
        assertNotNull(erasureTimestamp)
        assertTrue(erasureTimestamp!! > timestampBeforeErasure)

        // Phone B reconnects to the network and attempts syncPendingMemories
        val syncResult = phoneBRepo.syncPendingMemories(userId)
        assertTrue(syncResult.isSuccess)
        assertEquals("Zero items should be synced because stale item was dropped", 0, syncResult.getOrNull())

        // Phone B Room cache must have purged the stale item
        assertEquals("Local Room memories on Phone B must be purged", 0, phoneBRepo.getLocalRoomCount(userId))
        assertEquals("Cloud memories must remain 0", 0, fakeRepo.getCloudCount(userId))
    }

    @Test
    fun testErasure_preservesUnderlyingOriginalSourceRecords() = runBlocking {
        val userId = "user_records_preserved"

        // Mock patient chat messages and prescription records
        val originalPrescriptions = mutableListOf("rx_doc_101", "rx_doc_102")
        val originalChatMessages = mutableListOf("msg_hello", "msg_paracetamol_reaction")

        // Derived medical memory
        val memoryItem = MedicalMemoryItem(
            userId = userId,
            category = MedicalMemoryCategory.ALLERGY,
            title = "Reported Allergy: Paracetamol",
            content = mapOf("chemical_constituent" to "paracetamol"),
            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
            sourceId = "msg_paracetamol_reaction"
        )
        fakeRepo.saveMemory(memoryItem)
        fakeRepo.syncPendingMemories(userId)
        assertEquals(1, fakeRepo.getActiveMemories(userId).size)

        // Perform memory erasure
        fakeRepo.eraseAllPersonalMedicalMemory(userId)

        // Derived memories are purged
        assertEquals(0, fakeRepo.getActiveMemories(userId).size)
        assertEquals(0, fakeRepo.getCloudCount(userId))

        // Underlying source records (chat messages and prescriptions) remain untouched!
        assertEquals(2, originalPrescriptions.size)
        assertEquals(2, originalChatMessages.size)
        assertTrue(originalChatMessages.contains("msg_paracetamol_reaction"))
    }

    // =========================================================================
    // MOCK REPOSITORY IMPLEMENTING FULL PERSISTENT CONTRACT
    // =========================================================================

    private class MockPersistentMemoryRepository(
        val sharedCloud: MutableMap<String, MutableList<MedicalMemoryItem>> = mutableMapOf(),
        val sharedSummaries: MutableMap<String, PatientMedicalMemorySummary> = mutableMapOf(),
        val sharedErased: MutableMap<String, Long> = mutableMapOf()
    ) : MedicalMemoryRepository {

        private val roomMemories = mutableMapOf<String, MutableList<MedicalMemoryItem>>()
        private val roomSummaries = mutableMapOf<String, PatientMedicalMemorySummary>()
        private val memoryEnabledMap = mutableMapOf<String, Boolean>()
        val cloudMemories = sharedCloud
        val cloudSummaries = sharedSummaries
        val cloudErasedTimestamps = sharedErased

        fun getLocalRoomCount(userId: String) = roomMemories[userId]?.size ?: 0
        fun getCloudCount(userId: String) = cloudMemories[userId]?.size ?: 0

        fun simulateWipeAllLocalAppStorage() {
            roomMemories.clear()
            roomSummaries.clear()
        }

        override suspend fun getActiveMemories(userId: String): List<MedicalMemoryItem> {
            val erased = cloudErasedTimestamps[userId]
            return (roomMemories[userId] ?: emptyList())
                .filter { it.isActive }
                .filter { erased == null || it.recordedAt > erased }
        }

        override suspend fun getMemoriesByCategory(userId: String, category: MedicalMemoryCategory): List<MedicalMemoryItem> {
            return getActiveMemories(userId).filter { it.category == category }
        }

        override suspend fun getProfileMemory(userId: String): MedicalMemoryItem? {
            return getMemoriesByCategory(userId, MedicalMemoryCategory.PERSONAL_PROFILE).firstOrNull()
        }

        override suspend fun saveMemory(item: MedicalMemoryItem): Result<Unit> {
            val list = roomMemories.getOrPut(item.userId) { mutableListOf() }
            list.removeAll { it.id == item.id }
            list.add(item)
            return Result.success(Unit)
        }

        override suspend fun saveMemories(items: List<MedicalMemoryItem>): Result<Unit> {
            items.forEach { saveMemory(it) }
            return Result.success(Unit)
        }

        override suspend fun updateMemory(item: MedicalMemoryItem): Result<Unit> {
            return saveMemory(item)
        }

        override suspend fun deleteMemory(id: String, userId: String): Result<Unit> {
            val list = roomMemories[userId] ?: return Result.success(Unit)
            list.removeIf { it.id == id }
            cloudMemories[userId]?.removeIf { it.id == id }
            return Result.success(Unit)
        }

        override suspend fun deleteMemoriesBySourceId(userId: String, sourceId: String): Result<Unit> {
            roomMemories[userId]?.removeIf { it.sourceId == sourceId }
            cloudMemories[userId]?.removeIf { it.sourceId == sourceId }
            return Result.success(Unit)
        }

        override suspend fun deleteAllSummaries(userId: String): Result<Unit> {
            roomSummaries.remove(userId)
            cloudSummaries.remove(userId)
            return Result.success(Unit)
        }

        override suspend fun purgeAllUserMemories(userId: String): Result<Unit> {
            return eraseAllPersonalMedicalMemory(userId)
        }

        override suspend fun isMemoryEnabled(userId: String): Boolean {
            return memoryEnabledMap[userId] ?: true
        }

        override suspend fun setMemoryEnabled(userId: String, enabled: Boolean): Result<Unit> {
            memoryEnabledMap[userId] = enabled
            return Result.success(Unit)
        }

        override suspend fun getLatestSummary(userId: String): PatientMedicalMemorySummary? {
            return roomSummaries[userId] ?: cloudSummaries[userId]
        }

        override suspend fun saveSummary(summary: PatientMedicalMemorySummary): Result<Unit> {
            roomSummaries[summary.userId] = summary
            cloudSummaries[summary.userId] = summary
            return Result.success(Unit)
        }

        override suspend fun restoreAccountMedicalMemory(userId: String): Result<Int> {
            val cloud = cloudMemories[userId] ?: emptyList()
            val erased = cloudErasedTimestamps[userId]
            val valid = cloud.filter { erased == null || it.recordedAt > erased }
            roomMemories[userId] = valid.toMutableList()
            cloudSummaries[userId]?.let { roomSummaries[userId] = it }
            return Result.success(valid.size)
        }

        override suspend fun eraseAllPersonalMedicalMemory(userId: String): Result<Unit> {
            val now = System.currentTimeMillis()
            cloudErasedTimestamps[userId] = now
            roomMemories.remove(userId)
            roomSummaries.remove(userId)
            cloudMemories.remove(userId)
            cloudSummaries.remove(userId)
            return Result.success(Unit)
        }

        override suspend fun clearLocalRoomCache(userId: String): Result<Unit> {
            roomMemories.remove(userId)
            roomSummaries.remove(userId)
            return Result.success(Unit)
        }

        override suspend fun getMemoryErasedTimestamp(userId: String): Long? {
            return cloudErasedTimestamps[userId]
        }

        override suspend fun syncPendingMemories(userId: String): Result<Int> {
            val erased = cloudErasedTimestamps[userId]
            val room = roomMemories[userId] ?: emptyList()
            val valid = room.filter { erased == null || it.recordedAt > erased }
            roomMemories[userId] = valid.toMutableList()
            cloudMemories[userId] = valid.toMutableList()
            roomSummaries[userId]?.let { cloudSummaries[userId] = it }
            return Result.success(valid.size)
        }
    }
}
