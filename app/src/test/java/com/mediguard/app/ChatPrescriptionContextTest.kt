package com.mediguard.app

import com.mediguard.app.data.local.dao.MessageDao
import com.mediguard.app.data.local.entity.MessageEntity
import com.mediguard.app.data.remote.MedicalRagService
import com.mediguard.app.data.remote.RagChatResponse
import com.mediguard.app.data.remote.RagSource
import com.mediguard.app.domain.repository.AuthRepository
import com.mediguard.app.ui.chat.ChatViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class ChatPrescriptionContextTest {

    private lateinit var fakeMessageDao: FakeMessageDao
    private lateinit var fakeAuthRepo: FakeAuthRepository
    private val testScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun setUp() {
        fakeMessageDao = FakeMessageDao()
        fakeAuthRepo = FakeAuthRepository("user-123")
    }

    private suspend fun waitUntilDone(vm: ChatViewModel, maxWaitMs: Long = 3000) {
        val start = System.currentTimeMillis()
        while (vm.isSending.value && System.currentTimeMillis() - start < maxWaitMs) {
            delay(20)
        }
        delay(60)
    }

    @Test
    fun testSetPrescriptionContext_updatesStateFlow() = runBlocking {
        val vm = ChatViewModel(fakeMessageDao, fakeAuthRepo, coroutineScope = testScope)

        assertNull(vm.activePrescription.value)

        vm.setPrescriptionContext(
            id = "doc-abc",
            title = "City Care Hospital",
            context = "## Diagnosis: Laparoscopic Appendectomy\nMedicines: Augmentin 625mg",
            imageUri = "content://media/external/images/media/42"
        )

        val active = vm.activePrescription.value
        assertNotNull(active)
        assertEquals("doc-abc", active?.prescriptionId)
        assertEquals("City Care Hospital", active?.title)
        assertTrue(active?.contextSummary?.contains("Appendectomy") == true)
        assertEquals("content://media/external/images/media/42", active?.imageUri)
    }

    @Test
    fun testClearPrescriptionContext_resetsStateFlow() = runBlocking {
        val vm = ChatViewModel(fakeMessageDao, fakeAuthRepo, coroutineScope = testScope)

        vm.setPrescriptionContext("doc-1", "Hospital", "Context")
        assertNotNull(vm.activePrescription.value)

        vm.clearPrescriptionContext()
        assertNull(vm.activePrescription.value)
    }

    @Test
    fun testPrescriptionContext_persistsAcrossMultiTurnQueries() = runBlocking {
        var capturedContext1: String? = null
        var capturedContext2: String? = null

        val fakeRagService = object : MedicalRagService(baseUrl = "https://mock.co", anonKey = "k", geminiApiKey = "k") {
            var callCount = 0
            override suspend fun queryMedicalChat(
                question: String,
                authToken: String?,
                prescriptionContext: String?,
                imageBytes: ByteArray?,
                imageMimeType: String,
                conversationHistory: List<Pair<String, Boolean>>
            ): Result<RagChatResponse> {
                callCount++
                if (callCount == 1) capturedContext1 = prescriptionContext
                if (callCount == 2) capturedContext2 = prescriptionContext
                return Result.success(
                    RagChatResponse(
                        answer = "Answer $callCount for $question",
                        sources = emptyList(),
                        is_grounded = true
                    )
                )
            }
        }

        val vm = ChatViewModel(fakeMessageDao, fakeAuthRepo, fakeRagService, coroutineScope = testScope)

        val prescriptionDetails = "Hospital: Apollo\nDiagnosis: Post-cholecystectomy\nMedicines: Paracetamol, Pantoprazole"
        vm.setPrescriptionContext("doc-apollo", "Apollo Hospital", prescriptionDetails)

        // Turn 1: Explanation question
        vm.sendMessage("Please explain my diagnosis and medications.")
        waitUntilDone(vm)

        assertEquals(prescriptionDetails, capturedContext1)

        // Turn 2: Follow-up question across same conversation
        vm.sendMessage("Should I take Pantoprazole before or after food?")
        waitUntilDone(vm)

        assertEquals("Context must persist on follow-up turn 2", prescriptionDetails, capturedContext2)
    }

    @Test
    fun testFailedQuery_setsErrorMessageAndPreservesUnsentQueryWithoutFakeAssistantBubble() = runBlocking {
        val failingRagService = object : MedicalRagService(baseUrl = "https://mock.co", anonKey = "k", geminiApiKey = "k") {
            override suspend fun queryMedicalChat(
                question: String,
                authToken: String?,
                prescriptionContext: String?,
                imageBytes: ByteArray?,
                imageMimeType: String,
                conversationHistory: List<Pair<String, Boolean>>
            ): Result<RagChatResponse> {
                return Result.failure(RuntimeException("Network connection timeout"))
            }
        }

        val vm = ChatViewModel(fakeMessageDao, fakeAuthRepo, failingRagService, coroutineScope = testScope)
        delay(100) // Allow welcome message initialization
        val initialMessagesCount = fakeMessageDao.messages.size

        vm.sendMessage("Can I take Dolo with coffee?")
        waitUntilDone(vm)

        // Verify error state is populated
        assertNotNull("Error message should be set", vm.errorMessage.value)
        assertTrue("Error message should indicate connection issue",
            vm.errorMessage.value?.contains("Couldn't connect") == true)
        assertEquals("Failed message content should be preserved for retry", "Can I take Dolo with coffee?", vm.lastFailedMessage.value)

        // Verify NO fake assistant bubble was inserted
        val messagesAfterFailure = fakeMessageDao.messages
        // Only 1 additional message: the user's message. NOT an offline assistant bubble.
        assertEquals(initialMessagesCount + 1, messagesAfterFailure.size)
        val lastMessage = messagesAfterFailure.last()
        assertTrue("Last message should be the user's message", lastMessage.isFromUser)
        assertFalse("Must never insert [Offline Assistant Mode] fake message",
            lastMessage.content.contains("[Offline Assistant Mode]"))
    }

    @Test
    fun testRetryLastMessage_successfullyResendsAndClearsError() = runBlocking {
        var shouldFail = true
        val retryableRagService = object : MedicalRagService(baseUrl = "https://mock.co", anonKey = "k", geminiApiKey = "k") {
            override suspend fun queryMedicalChat(
                question: String,
                authToken: String?,
                prescriptionContext: String?,
                imageBytes: ByteArray?,
                imageMimeType: String,
                conversationHistory: List<Pair<String, Boolean>>
            ): Result<RagChatResponse> {
                return if (shouldFail) {
                    Result.failure(RuntimeException("Temporary connection timeout"))
                } else {
                    Result.success(
                        RagChatResponse(
                            answer = "Paracetamol should be taken with water, food is optional.",
                            sources = listOf(
                                RagSource(
                                    drug_name = "Paracetamol",
                                    source_title = "FDA DailyMed",
                                    source_url = "https://dailymed.nlm.nih.gov"
                                )
                            ),
                            is_grounded = true
                        )
                    )
                }
            }
        }

        val vm = ChatViewModel(fakeMessageDao, fakeAuthRepo, retryableRagService, coroutineScope = testScope)
        delay(100)

        // Initial attempt fails
        vm.sendMessage("How to take paracetamol?")
        waitUntilDone(vm)
        assertNotNull(vm.errorMessage.value)
        assertEquals("How to take paracetamol?", vm.lastFailedMessage.value)

        // Network recovers, user taps retry
        shouldFail = false
        vm.retryLastMessage()
        waitUntilDone(vm)

        // Error should be cleared and assistant response inserted
        assertNull("Error message should be cleared upon successful retry", vm.errorMessage.value)
        assertNull("Last failed message should be cleared upon successful retry", vm.lastFailedMessage.value)

        val lastMsg = fakeMessageDao.messages.last()
        assertFalse("Last message should be assistant reply", lastMsg.isFromUser)
        assertTrue(lastMsg.content.contains("Paracetamol should be taken with water"))
        assertTrue(lastMsg.content.contains("FDA DailyMed"))
    }

    @Test
    fun testChatAttachment_persistsReportContextAndPassesHistoryOnFollowUp() = runBlocking {
        var turn1Context: String? = null
        var turn2Context: String? = null
        var turn2HistorySize = 0

        val fakeRag = object : MedicalRagService(baseUrl = "https://mock.co", anonKey = "k", geminiApiKey = "k") {
            var callIndex = 0
            override suspend fun queryMedicalChat(
                question: String,
                authToken: String?,
                prescriptionContext: String?,
                imageBytes: ByteArray?,
                imageMimeType: String,
                conversationHistory: List<Pair<String, Boolean>>
            ): Result<RagChatResponse> {
                callIndex++
                if (callIndex == 1) {
                    turn1Context = prescriptionContext
                } else if (callIndex == 2) {
                    turn2Context = prescriptionContext
                    turn2HistorySize = conversationHistory.size
                }
                return Result.success(
                    RagChatResponse(
                        answer = "Response for turn $callIndex: $question",
                        sources = emptyList(),
                        is_grounded = true
                    )
                )
            }
        }

        val vm = ChatViewModel(fakeMessageDao, fakeAuthRepo, fakeRag, coroutineScope = testScope)
        delay(100)

        // Turn 1: User uploads a lab report photo
        vm.sendMessage("Please review my blood test report.", attachmentName = "blood_test.jpg", attachmentUri = "file:///tmp/blood_test.jpg")
        waitUntilDone(vm)

        assertNotNull("Active report context must be set when attachment is sent", vm.activePrescription.value)
        assertEquals("blood_test.jpg", vm.activePrescription.value?.title)
        assertTrue("Report context must be captured on turn 1", turn1Context?.contains("blood_test.jpg") == true)

        // Turn 2: User asks a follow-up doubt WITHOUT re-attaching the photo
        vm.sendMessage("What does the high WBC count indicate?")
        waitUntilDone(vm)

        assertNotNull("Report context must remain active for follow-up questions", vm.activePrescription.value)
        assertTrue("Turn 2 must receive report context", turn2Context?.contains("blood_test.jpg") == true)
        assertTrue("Turn 2 must receive conversation history from turn 1", turn2HistorySize > 0)
    }

    // --- In-Memory Test Fakes ---

    private class FakeMessageDao : MessageDao {
        val messages = mutableListOf<MessageEntity>()
        private val flow = MutableStateFlow<List<MessageEntity>>(emptyList())

        override suspend fun insertMessage(message: MessageEntity) {
            messages.add(message)
            flow.value = messages.toList()
        }

        override fun getAllMessages(userId: String): Flow<List<MessageEntity>> {
            return flow.map { list -> list.filter { it.userId == userId } }
        }

        override suspend fun getLocalOnlyCount(userId: String): Int {
            return messages.count { it.userId == userId }
        }

        override suspend fun getUnsyncedMessages(userId: String): List<MessageEntity> {
            return messages.filter { it.userId == userId && it.syncStatus != "SYNCED" }
        }

        override suspend fun updateSyncStatus(id: Int, syncStatus: String) {
            val idx = messages.indexOfFirst { it.id == id }
            if (idx >= 0) {
                messages[idx] = messages[idx].copy(syncStatus = syncStatus)
            }
        }

        override suspend fun updateSyncStatusByTimestamp(userId: String, timestamp: Long, syncStatus: String) {
            val idx = messages.indexOfFirst { it.userId == userId && it.timestamp == timestamp }
            if (idx >= 0) {
                messages[idx] = messages[idx].copy(syncStatus = syncStatus)
            }
        }

        override suspend fun getMessageByTimestamp(userId: String, timestamp: Long): MessageEntity? {
            return messages.firstOrNull { it.userId == userId && it.timestamp == timestamp }
        }

        override suspend fun claimGuestMessages(guestUserId: String, targetUserId: String): Int = 0

        override suspend fun getGuestMessagesCount(guestUserId: String): Int = 0

        override suspend fun deleteAllMessages(userId: String) {
            messages.removeAll { it.userId == userId }
            flow.value = messages.toList()
        }
    }

    private class FakeAuthRepository(private val uid: String) : AuthRepository {
        override suspend fun registerUser(fullName: String, email: String, password: String): Result<Unit> = Result.success(Unit)
        override suspend fun login(email: String, password: String): Result<Unit> = Result.success(Unit)
        override suspend fun sendOtpToEmail(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun verifyEmailOtp(email: String, token: String, isSignup: Boolean, isForgotPassword: Boolean): Result<Unit> = Result.success(Unit)
        override suspend fun changePassword(newPassword: String): Result<Unit> = Result.success(Unit)
        override suspend fun getCurrentUserId(): String = uid
        override suspend fun logout() {}
        override suspend fun resetPasswordForEmail(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun signInWithGoogle(): Result<Unit> = Result.success(Unit)
        override suspend fun restoreSession(): Boolean = true
        override suspend fun updateProfile(fullName: String, phone: String, dob: String, gender: String, bloodGroup: String, profilePhotoPath: String?): Result<Unit> = Result.success(Unit)
        override suspend fun getEffectiveUserId(): String = uid
    }
}
