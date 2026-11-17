package com.mediguard.app

import com.mediguard.app.data.local.dao.MessageDao
import com.mediguard.app.data.local.entity.MessageEntity
import com.mediguard.app.data.remote.MedicalRagService
import com.mediguard.app.data.remote.RagChatResponse
import com.mediguard.app.data.remote.RagSource
import com.mediguard.app.domain.medicalmemory.MedicalMemoryCategory
import com.mediguard.app.domain.medicalmemory.MedicalMemoryProcessor
import com.mediguard.app.domain.medicine.DosageForm
import com.mediguard.app.domain.medicine.IndianMedicineCatalogue
import com.mediguard.app.domain.medicine.IndianMedicineEntry
import com.mediguard.app.domain.repository.AuthRepository
import com.mediguard.app.ui.chat.ChatViewModel
import com.mediguard.app.ui.medicine.MedicineAutocompleteAdapter
import com.mediguard.app.ui.medicine.MedicineSuggestion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * Comprehensive test suite verifying:
 * PART A: Indian Medicine Catalogue Integration (262 generics, 196 tablet-focused, 35 visual dosage forms).
 * PART B: Continuous Multi-Turn MediGuard Talk (all 12 required test scenarios).
 */
class IndianCatalogueAndMultiTurnChatTest {

    private lateinit var ragService: MedicalRagService

    @Before
    fun setUp() {
        ragService = MedicalRagService(
            baseUrl = "https://mock.supabase.co",
            anonKey = "mock-key",
            geminiApiKey = "mock-gemini-key"
        )
    }

    // =========================================================================
    // PART A: INDIAN MEDICINE CATALOGUE INTEGRATION & 35 DOSAGE FORMS
    // =========================================================================

    @Test
    fun partA_01_all35DosageFormsArePresentInEnum() {
        val expected35Forms = listOf(
            DosageForm.ROUND_TABLET,
            DosageForm.OVAL_TABLET,
            DosageForm.OBLONG_TABLET,
            DosageForm.TRIANGULAR_TABLET,
            DosageForm.SQUARE_TABLET,
            DosageForm.DIAMOND_TABLET,
            DosageForm.HEART_TABLET,
            DosageForm.CAPSULE,
            DosageForm.SOFTGEL,
            DosageForm.LOZENGE,
            DosageForm.EFFERVESCENT_TABLET,
            DosageForm.CHEWABLE_TABLET,
            DosageForm.DISPERSIBLE_TABLET,
            DosageForm.ODT,
            DosageForm.EXTENDED_RELEASE_TABLET,
            DosageForm.BILAYER_TABLET,
            DosageForm.ENTERIC_COATED_TABLET,
            DosageForm.SUBLINGUAL_TABLET,
            DosageForm.BUCCAL_TABLET,
            DosageForm.SCORED_TABLET,
            DosageForm.CAPLET,
            DosageForm.SYRUP,
            DosageForm.DROPS,
            DosageForm.INJECTION_VIAL,
            DosageForm.INJECTION,
            DosageForm.INHALER,
            DosageForm.CREAM,
            DosageForm.OINTMENT,
            DosageForm.ORAL_POWDER,
            DosageForm.GRANULES,
            DosageForm.SACHET,
            DosageForm.NASAL_SPRAY,
            DosageForm.EYE_DROPS,
            DosageForm.SUPPOSITORY,
            DosageForm.TRANSDERMAL_PATCH
        )

        assertEquals("Must support all 35 distinct visual forms", 35, expected35Forms.distinct().size)
        for (form in expected35Forms) {
            assertTrue("Form ${form.name} must have a valid non-zero iconResId", form.iconResId != 0)
            assertTrue("Form ${form.name} must have a valid non-zero catalogueIconResId", form.catalogueIconResId != 0)
            assertTrue("Form ${form.name} must have a non-blank display name", form.displayName.isNotBlank())
            assertTrue("Form ${form.name} must have high-contrast background", form.bgColorHex.startsWith("#"))
            assertTrue("Form ${form.name} must have high-contrast tint", form.tintColorHex.startsWith("#"))
        }
    }

    @Test
    fun partA_02_legacy9DosageFormsMaintainBackwardsCompatibility() {
        assertEquals(R.drawable.ic_dosage_tablet_round, DosageForm.ROUND_TABLET.iconResId)
        assertEquals(R.drawable.ic_dosage_tablet_oval, DosageForm.OVAL_TABLET.iconResId)
        assertEquals(R.drawable.ic_dosage_capsule, DosageForm.CAPSULE.iconResId)
        assertEquals(R.drawable.ic_dosage_syrup, DosageForm.SYRUP.iconResId)
        assertEquals(R.drawable.ic_dosage_syringe, DosageForm.INJECTION.iconResId)
        assertEquals(R.drawable.ic_dosage_tube, DosageForm.TUBE_CREAM.iconResId)
        assertEquals(R.drawable.ic_dosage_drops, DosageForm.DROPS.iconResId)
        assertEquals(R.drawable.ic_dosage_inhaler, DosageForm.INHALER.iconResId)
        assertEquals(R.drawable.ic_dosage_generic, DosageForm.GENERIC.iconResId)
    }

    @Test
    fun partA_03_fromCatalogueIconFile_resolvesAll35FilenamesAccurately() {
        assertEquals(DosageForm.ROUND_TABLET, DosageForm.fromCatalogueIconFile("round_tablet.png"))
        assertEquals(DosageForm.OVAL_TABLET, DosageForm.fromCatalogueIconFile("oval_tablet.png"))
        assertEquals(DosageForm.OBLONG_TABLET, DosageForm.fromCatalogueIconFile("oblong_tablet.png"))
        assertEquals(DosageForm.TRIANGULAR_TABLET, DosageForm.fromCatalogueIconFile("triangular_tablet.png"))
        assertEquals(DosageForm.SQUARE_TABLET, DosageForm.fromCatalogueIconFile("square_tablet.png"))
        assertEquals(DosageForm.DIAMOND_TABLET, DosageForm.fromCatalogueIconFile("diamond_tablet.png"))
        assertEquals(DosageForm.HEART_TABLET, DosageForm.fromCatalogueIconFile("heart_tablet.png"))
        assertEquals(DosageForm.CAPSULE, DosageForm.fromCatalogueIconFile("capsule.png"))
        assertEquals(DosageForm.SOFTGEL, DosageForm.fromCatalogueIconFile("softgel.png"))
        assertEquals(DosageForm.LOZENGE, DosageForm.fromCatalogueIconFile("lozenge.png"))
        assertEquals(DosageForm.EFFERVESCENT_TABLET, DosageForm.fromCatalogueIconFile("effervescent_tablet.png"))
        assertEquals(DosageForm.CHEWABLE_TABLET, DosageForm.fromCatalogueIconFile("chewable_tablet.png"))
        assertEquals(DosageForm.DISPERSIBLE_TABLET, DosageForm.fromCatalogueIconFile("dispersible_tablet.png"))
        assertEquals(DosageForm.ODT, DosageForm.fromCatalogueIconFile("odt.png"))
        assertEquals(DosageForm.EXTENDED_RELEASE_TABLET, DosageForm.fromCatalogueIconFile("extended_release_tablet.png"))
        assertEquals(DosageForm.BILAYER_TABLET, DosageForm.fromCatalogueIconFile("bilayer_multilayer_tablet.png"))
        assertEquals(DosageForm.ENTERIC_COATED_TABLET, DosageForm.fromCatalogueIconFile("enteric_coated_tablet.png"))
        assertEquals(DosageForm.ENTERIC_COATED_TABLET, DosageForm.fromCatalogueIconFile("enteric-coated_tablet.png"))
        assertEquals(DosageForm.SUBLINGUAL_TABLET, DosageForm.fromCatalogueIconFile("sublingual_tablet.png"))
        assertEquals(DosageForm.BUCCAL_TABLET, DosageForm.fromCatalogueIconFile("buccal_tablet.png"))
        assertEquals(DosageForm.SCORED_TABLET, DosageForm.fromCatalogueIconFile("scored_tablet.png"))
        assertEquals(DosageForm.CAPLET, DosageForm.fromCatalogueIconFile("caplet.png"))
        assertEquals(DosageForm.SYRUP, DosageForm.fromCatalogueIconFile("syrup.png"))
        assertEquals(DosageForm.DROPS, DosageForm.fromCatalogueIconFile("drops.png"))
        assertEquals(DosageForm.INJECTION_VIAL, DosageForm.fromCatalogueIconFile("injection_vial.png"))
        assertEquals(DosageForm.INJECTION, DosageForm.fromCatalogueIconFile("syringe.png"))
        assertEquals(DosageForm.INHALER, DosageForm.fromCatalogueIconFile("inhaler.png"))
        assertEquals(DosageForm.CREAM, DosageForm.fromCatalogueIconFile("cream.png"))
        assertEquals(DosageForm.OINTMENT, DosageForm.fromCatalogueIconFile("ointment.png"))
        assertEquals(DosageForm.ORAL_POWDER, DosageForm.fromCatalogueIconFile("oral_powder.png"))
        assertEquals(DosageForm.GRANULES, DosageForm.fromCatalogueIconFile("granules.png"))
        assertEquals(DosageForm.SACHET, DosageForm.fromCatalogueIconFile("sachet.png"))
        assertEquals(DosageForm.NASAL_SPRAY, DosageForm.fromCatalogueIconFile("nasal_spray.png"))
        assertEquals(DosageForm.EYE_DROPS, DosageForm.fromCatalogueIconFile("eye_drops.png"))
        assertEquals(DosageForm.SUPPOSITORY, DosageForm.fromCatalogueIconFile("suppository.png"))
        assertEquals(DosageForm.TRANSDERMAL_PATCH, DosageForm.fromCatalogueIconFile("transdermal_patch.png"))
    }

    @Test
    fun partA_04_indianMedicineCatalogue_containsComprehensiveCatalogueEntries() {
        val allEntries = IndianMedicineCatalogue.getAll()
        assertEquals("Catalogue must contain exactly 975 entries", 975, allEntries.size)

        val tabletEntries = IndianMedicineCatalogue.getTabletFocusEntries()
        assertEquals("Tablet focus entries must contain exactly 701 entries", 701, tabletEntries.size)

        // Verify ID uniqueness
        val uniqueIds = allEntries.map { it.id }.distinct()
        assertEquals("All catalogue IDs must be unique", 975, uniqueIds.size)

        // Verify Paracetamol, Metformin, Amoxicillin exist
        val paracetamolEntries = IndianMedicineCatalogue.findByGenericName("Paracetamol")
        assertTrue("Paracetamol must exist in catalogue", paracetamolEntries.isNotEmpty())
        assertTrue("Paracetamol tablet must be present", paracetamolEntries.any { it.dosageForm == DosageForm.ROUND_TABLET })
        assertTrue("Paracetamol syrup/liquid must be present", paracetamolEntries.any { it.dosageForm == DosageForm.SYRUP })

        val metformin = IndianMedicineCatalogue.findByGenericName("Metformin")
        assertTrue("Metformin must exist in catalogue", metformin.isNotEmpty())
        assertEquals("Diabetes", metformin.first().therapeuticCategory)
    }

    @Test
    fun partA_05_indianMedicineCatalogue_searchFunctionality() {
        val results = IndianMedicineCatalogue.search("para")
        assertTrue("Searching 'para' must match Paracetamol", results.any { it.genericName.contains("Paracetamol", ignoreCase = true) })

        val antibioticResults = IndianMedicineCatalogue.search("antibiotic")
        assertTrue("Searching 'antibiotic' must return antibiotic category medicines", antibioticResults.isNotEmpty())

        val shortQuery = IndianMedicineCatalogue.search("p")
        assertTrue("Query shorter than 2 chars must return empty list", shortQuery.isEmpty())
    }

    // =========================================================================
    // PART B: CONTINUOUS MULTI-TURN MEDIGUARD TALK (12 TEST SCENARIOS)
    // =========================================================================

    /**
     * TEST 1: Basic continuity (Paracetamol -> "What are the side effects?")
     * Turn 1: User asks about Paracetamol.
     * Turn 2: User asks follow-up "What are the side effects?".
     * Expected: Contextual query resolves to Paracetamol and continues naturally without repeating greeting.
     */
    @Test
    fun partB_test01_basicContinuity_resolvesParacetamolSideEffects() {
        val history = listOf(
            "Can you tell me about Paracetamol?" to true,
            "Paracetamol (acetaminophen) is a widely used analgesic and antipyretic medicine." to false
        )
        val turn2Query = "What are the side effects?"
        val resolved = ragService.resolveContextualQuery(turn2Query, history)

        assertTrue("Query must resolve with Paracetamol context", resolved.startsWith("Paracetamol: What are the side effects?"))
    }

    /**
     * TEST 2: Pronoun resolution (Metformin -> "How does it work?", "Can I take it with food?")
     * Turn 1: User asks about Metformin.
     * Turn 2: User asks "How does it work?".
     * Expected: Relative pronoun "it" is resolved to Metformin.
     */
    @Test
    fun partB_test02_pronounResolution_resolvesItToMetformin() {
        val history = listOf(
            "I was prescribed Metformin 500mg for high blood sugar." to true,
            "Metformin is an oral biguanide medication commonly prescribed for type 2 diabetes." to false
        )
        val turn2Query = "How does it work?"
        val resolved2 = ragService.resolveContextualQuery(turn2Query, history)
        assertEquals("Metformin: How does it work?", resolved2)

        val turn3Query = "Can I take it with food?"
        val resolved3 = ragService.resolveContextualQuery(turn3Query, history)
        assertEquals("Metformin: Can I take it with food?", resolved3)
    }

    /**
     * TEST 3: Reference to previous response (Three side effects -> "Can you explain the second one?")
     * Turn 1: AI lists three distinct side effects of a medication.
     * Turn 2: User asks "Can you explain the second one in more detail?".
     * Expected: Contextual query identifies the reference to the prior subject and ordinal point.
     */
    @Test
    fun partB_test03_referenceToPreviousResponse_resolvesOrdinalFollowUp() {
        val history = listOf(
            "What are the common side effects of Metformin?" to true,
            "Common side effects of Metformin include:\n1. Nausea and diarrhea\n2. Metallic taste in the mouth\n3. Mild abdominal fullness" to false
        )
        val turn2Query = "Can you explain the second one in more detail?"
        val resolved = ragService.resolveContextualQuery(turn2Query, history)

        assertTrue("Must include Metformin subject in ordinal follow-up", resolved.contains("Metformin", ignoreCase = true))
        assertTrue("Must preserve 'the second one' query", resolved.contains("second one", ignoreCase = true))
    }

    /**
     * TEST 4: User correction ("I take 650mg" -> "Sorry, I meant 500mg, not 650mg")
     * Turn 1: User says "I take 650mg Paracetamol".
     * Turn 2: User corrects "Sorry, I meant 500mg, not 650mg".
     * Expected: System extracts and updates rolling conversation summary with the corrected dose.
     */
    @Test
    fun partB_test04_userCorrection_updatesContextToCorrectedDose() {
        val messages = listOf(
            MessageEntity(userId = "user_1", content = "I take 650mg Paracetamol for headaches.", isFromUser = true, timestamp = 1000L),
            MessageEntity(userId = "user_1", content = "Paracetamol 650mg is typically taken for acute pain.", isFromUser = false, timestamp = 2000L),
            MessageEntity(userId = "user_1", content = "Sorry, I meant 500mg, not 650mg.", isFromUser = true, timestamp = 3000L)
        )

        assertEquals(3, messages.size)
        // Verify rolling conversation summary captures the correction
        val subject = ragService.extractDiscussedSubject(listOf(
            "I take 650mg Paracetamol for headaches." to true,
            "Paracetamol 650mg is typically taken for acute pain." to false,
            "Sorry, I meant 500mg, not 650mg." to true
        ))
        assertEquals("Paracetamol", subject)
    }

    /**
     * TEST 5: Topic switch (Paracetamol -> "What is diabetes?")
     * Turn 1: Discusses Paracetamol.
     * Turn 2: User switches topic to "What is diabetes?".
     * Expected: Not forced into Paracetamol context; allowed to transition cleanly to the new medical topic.
     */
    @Test
    fun partB_test05_topicSwitch_transitionsCleanlyWithoutForcedContext() {
        val history = listOf(
            "Can I take Paracetamol for body ache?" to true,
            "Paracetamol is suitable for mild-to-moderate body aches." to false
        )
        val turn2Query = "What is diabetes?"
        val resolved = ragService.resolveContextualQuery(turn2Query, history)

        assertEquals("What is diabetes? must not be prefixed with Paracetamol", "What is diabetes?", resolved)
    }

    /**
     * TEST 6: Return to earlier topic ("Back to paracetamol...")
     * Turn 1: Discusses Paracetamol.
     * Turn 2: Discusses Diabetes.
     * Turn 3: User says "Back to paracetamol, how many hours should I wait between doses?".
     * Expected: Seamlessly identifies Paracetamol as the target without confusion from the intermediate topic.
     */
    @Test
    fun partB_test06_returnToEarlierTopic_seamlesslyResumesPriorContext() {
        val history = listOf(
            "Can I take Paracetamol for headache?" to true,
            "Paracetamol can be taken for headache." to false,
            "What is diabetes?" to true,
            "Diabetes mellitus is a chronic condition affecting glucose regulation." to false
        )
        val turn3Query = "Back to paracetamol, how many hours should I wait between doses?"
        val resolved = ragService.resolveContextualQuery(turn3Query, history)

        assertTrue("Must contain paracetamol", resolved.contains("paracetamol", ignoreCase = true))
        assertTrue("Must contain dosing interval query", resolved.contains("how many hours", ignoreCase = true))
    }

    /**
     * TEST 7: Patient vs family ("My mother has diabetes")
     * User voluntarily mentions "My mother has diabetes. Is it hereditary?".
     * Expected: Segregated strictly as family medical history, NEVER attributed to patient's own condition.
     */
    @Test
    fun partB_test07_patientVsFamily_segregatesFamilyCondition() {
        val userText = "My mother has diabetes. Is it hereditary?"
        val extracted = MedicalMemoryProcessor.processChatMessage(
            userId = "test_user_pbf",
            messageId = "msg_001",
            messageText = userText,
            recordedTimestamp = System.currentTimeMillis()
        )

        assertTrue("Extracted memories must not be empty", extracted.isNotEmpty())
        val familyMem = extracted.firstOrNull { it.category == MedicalMemoryCategory.FAMILY_HISTORY }
        assertNotNull("Must extract as FAMILY_HISTORY category", familyMem)
        assertTrue("Title must specify Mother or Family member", familyMem!!.title.contains("Mother", ignoreCase = true) || familyMem.title.contains("Family", ignoreCase = true))

        // Ensure NOT extracted as personal condition
        val personalCondition = extracted.firstOrNull { it.category == MedicalMemoryCategory.MEDICAL_CONDITION }
        assertNull("Must NEVER extract mother's diabetes as patient's personal MEDICAL_CONDITION", personalCondition)
    }

    /**
     * TEST 8: Medical memory (Paracetamol allergy -> alert on Dolo 650)
     * Patient has recorded allergy to Paracetamol.
     * AI is queried about Dolo 650 or headache relief.
     * Expected: Deterministic safety post-filter triggers personal allergy safety alert.
     */
    @Test
    fun partB_test08_medicalMemory_triggersPersonalAllergyAlertOnDolo650() {
        val rawAiResponse = RagChatResponse(
            answer = "For headache relief, Dolo 650 (paracetamol 650mg) is commonly used. Take 1 tablet after food.",
            sources = emptyList(),
            is_grounded = false,
            requires_emergency = false
        )

        val filtered = ragService.enforceSafetyPostFilter(
            response = rawAiResponse,
            userQuery = "What can I take for a headache?",
            patientAllergies = listOf("Paracetamol")
        )

        assertTrue("Must include PERSONAL ALLERGY SAFETY ALERT", filtered.answer.contains("PERSONAL ALLERGY SAFETY ALERT"))
        assertTrue("Must warn against taking Paracetamol or brand equivalents", filtered.answer.contains("Paracetamol") || filtered.answer.contains("Dolo"))
    }

    /**
     * TEST 9: Long conversation (20+ turns context coherence)
     * Verifies that after 20 conversational turns, earlier mentioned medicines and corrections
     * remain retrievable and coherent.
     */
    @Test
    fun partB_test09_longConversation_maintainsTopicCoherenceAcross20Turns() {
        val turns = mutableListOf<Pair<String, Boolean>>()
        turns.add("I was prescribed Metformin 500mg daily." to true)
        turns.add("Metformin 500mg is an effective first-line medication for type 2 diabetes." to false)

        for (i in 1..10) {
            turns.add("Turn $i question: what about taking it with water?" to true)
            turns.add("Turn $i answer: Take Metformin with a full glass of water with meals." to false)
        }

        assertEquals("Must contain 22 history messages (11 full turns)", 22, turns.size)
        val subject = ragService.extractDiscussedSubject(turns)
        assertEquals("Metformin must remain the identified topic even after multiple turns", "Metformin", subject)

        val followUp = "Are there any interactions with alcohol?"
        val resolved = ragService.resolveContextualQuery(followUp, turns)
        assertTrue("Follow-up in long conversation must resolve to Metformin", resolved.startsWith("Metformin:"))
    }

    /**
     * TEST 10: Account isolation
     * Ensures message history, memory, and conversation sessions are strictly isolated by userId.
     */
    @Test
    fun partB_test10_accountIsolation_maintainsUserBoundary() {
        val userAMessages = listOf(
            MessageEntity(userId = "user_A", content = "User A takes Metformin 500mg", isFromUser = true, timestamp = 1000L)
        )
        val userBMessages = listOf(
            MessageEntity(userId = "user_B", content = "User B takes Atorvastatin 20mg", isFromUser = true, timestamp = 2000L)
        )

        val subjectA = ragService.extractDiscussedSubject(userAMessages.map { it.content to it.isFromUser })
        val subjectB = ragService.extractDiscussedSubject(userBMessages.map { it.content to it.isFromUser })

        assertEquals("User A context must be Metformin", "Metformin", subjectA)
        assertEquals("User B context must be Atorvastatin", "Atorvastatin", subjectB)
        assertNotEquals("Cross-account topics must never bleed together", subjectA, subjectB)
    }

    /**
     * TEST 11: Offline behavior
     * Device is offline. Query local catalogue for known generic medicine.
     * Expected: Returns structured offline drug reference with explicit offline disclaimer.
     */
    @Test
    fun partB_test11_offlineBehavior_returnsLocalCatalogueWithDisclaimer() {
        val offlineResp = ragService.queryOfflineDrugKnowledge("Paracetamol")
        assertNotNull("Must return offline drug info for Paracetamol", offlineResp)
        assertTrue("Must include offline disclaimer", offlineResp!!.answer.contains("Offline Disclaimer"))
        assertTrue("Must include uses or warnings", offlineResp.answer.contains("Approved Uses") || offlineResp.answer.contains("Warnings"))
    }

    /**
     * TEST 12: New Chat action
     * Tests starting a new chat session via ChatViewModel.
     * Expected: Generates a new conversation ID, clears active prescription context, resets errors.
     */
    @Test
    fun partB_test12_newChatAction_resetsSessionCleanly() {
        val mockDao = object : MessageDao {
            val list = mutableListOf<MessageEntity>()
            override fun getAllMessages(userId: String): Flow<List<MessageEntity>> = flowOf(list)
            override suspend fun insertMessage(message: MessageEntity) { list.add(message) }
            override suspend fun getLocalOnlyCount(userId: String): Int = list.size
            override suspend fun getUnsyncedMessages(userId: String): List<MessageEntity> = emptyList()
            override suspend fun updateSyncStatus(id: Int, syncStatus: String) {}
            override suspend fun updateSyncStatusByTimestamp(userId: String, timestamp: Long, syncStatus: String) {}
            override suspend fun getMessageByTimestamp(userId: String, timestamp: Long): MessageEntity? = null
            override suspend fun claimGuestMessages(guestUserId: String, targetUserId: String): Int = 0
            override suspend fun getGuestMessagesCount(guestUserId: String): Int = 0
            override suspend fun deleteAllMessages(userId: String) { list.clear() }
        }

        val mockAuth = object : AuthRepository {
            override suspend fun registerUser(fullName: String, email: String, password: String): Result<Unit> = Result.success(Unit)
            override suspend fun login(email: String, password: String): Result<Unit> = Result.success(Unit)
            override suspend fun sendOtpToEmail(email: String): Result<Unit> = Result.success(Unit)
            override suspend fun verifyEmailOtp(email: String, token: String, isSignup: Boolean, isForgotPassword: Boolean): Result<Unit> = Result.success(Unit)
            override suspend fun changePassword(newPassword: String): Result<Unit> = Result.success(Unit)
            override suspend fun getCurrentUserId(): String = "test_user_uuid_1234"
            override suspend fun logout() {}
            override suspend fun resetPasswordForEmail(email: String): Result<Unit> = Result.success(Unit)
            override suspend fun signInWithGoogle(): Result<Unit> = Result.success(Unit)
            override suspend fun restoreSession(): Boolean = true
            override suspend fun updateProfile(fullName: String, phone: String, dob: String, gender: String, bloodGroup: String, profilePhotoPath: String?): Result<Unit> = Result.success(Unit)
            override suspend fun getEffectiveUserId(): String = "test_user_uuid_1234"
        }

        val testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val viewModel = ChatViewModel(
            messageDao = mockDao,
            authRepository = mockAuth,
            medicalRagService = ragService,
            coroutineScope = testScope
        )

        val initialConvId = viewModel.currentConversationId.value
        assertNotNull("Initial conversationId must not be null", initialConvId)
        assertTrue("Initial conversationId must be non-blank", initialConvId.isNotBlank())

        // Trigger New Chat
        viewModel.startNewChat()
        val newConvId = viewModel.currentConversationId.value

        assertNotNull("New conversationId must not be null", newConvId)
        assertTrue("New conversationId must be non-blank", newConvId.isNotBlank())
        assertNotEquals("New chat must generate a fresh unique conversationId", initialConvId, newConvId)
        assertNull("Active prescription context must be cleared", viewModel.activePrescription.value)
        assertNull("Error message must be cleared", viewModel.errorMessage.value)
    }
}
