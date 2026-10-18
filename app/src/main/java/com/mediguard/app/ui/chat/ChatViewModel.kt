package com.mediguard.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.local.dao.MessageDao
import com.mediguard.app.data.local.entity.MessageEntity
import com.mediguard.app.data.remote.SupabaseService
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ChatViewModel(
    private val messageDao: MessageDao,
    private val authRepository: com.mediguard.app.domain.repository.AuthRepository,
    private val medicalRagService: com.mediguard.app.data.remote.MedicalRagService = com.mediguard.app.data.remote.MedicalRagService()
) : ViewModel() {

    private val _userId = MutableStateFlow<String?>(null)

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val allMessages: StateFlow<List<MessageEntity>> = _userId.flatMapLatest { uid ->
        val effectiveUid = uid ?: authRepository.getEffectiveUserId()
        messageDao.getAllMessages(effectiveUid)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            val uid = authRepository.getEffectiveUserId()
            _userId.value = uid

            // Ensure friendly welcome message if thread is empty
            val count = messageDao.getLocalOnlyCount(uid)
            if (count == 0) {
                val welcomeMsg = MessageEntity(
                    userId = uid,
                    content = "Hello! 👋 I'm your **MediGuard Assistant**.\n\n" +
                              "I'm here to help you:\n" +
                              "• **Track medications & doses** — keep your adherence on schedule\n" +
                              "• **Look up drug information** — warnings, uses, and precautions from **FDA DailyMed**\n" +
                              "• **Check food & alcohol interactions** — stay safe with your prescriptions\n\n" +
                              "How can I assist you with your health today?",
                    isFromUser = false,
                    timestamp = System.currentTimeMillis()
                )
                messageDao.insertMessage(welcomeMsg)
            }
        }
    }

    fun sendMessage(content: String, attachmentName: String? = null) {
        if (_isSending.value) return
        val trimmed = content.trim()
        if (trimmed.isBlank() && attachmentName.isNullOrBlank()) return

        val displayContent = if (!attachmentName.isNullOrBlank()) {
            if (trimmed.isNotBlank()) "[Attached: $attachmentName]\n$trimmed" else "[Attached: $attachmentName]"
        } else {
            trimmed
        }

        viewModelScope.launch {
            _isSending.value = true
            try {
                val uid = authRepository.getEffectiveUserId()
                val userMsg = MessageEntity(
                    userId = uid,
                    content = displayContent,
                    isFromUser = true,
                    timestamp = System.currentTimeMillis()
                )
                messageDao.insertMessage(userMsg)
                syncMessageToRemote(userMsg)

                val replyText = if (!attachmentName.isNullOrBlank() && trimmed.isBlank()) {
                    "I've received your document '$attachmentName'. Please note that document summaries and guidance are for informational reference only. Always confirm medication dosages and interactions with your prescribing doctor or pharmacist."
                } else {
                    val query = if (!attachmentName.isNullOrBlank()) "$trimmed (referring to $attachmentName)" else trimmed
                    val sessionToken = runCatching {
                        SupabaseService.client.auth.currentSessionOrNull()?.accessToken
                    }.getOrNull()

                    val ragResult = medicalRagService.queryMedicalChat(query, sessionToken)
                    if (ragResult.isSuccess) {
                        medicalRagService.formatMessageWithSources(ragResult.getOrThrow())
                    } else {
                        medicalRagService.getOfflineFallbackResponse(query)
                    }
                }

                val aiMsg = MessageEntity(
                    userId = uid,
                    content = replyText,
                    isFromUser = false,
                    timestamp = System.currentTimeMillis()
                )
                messageDao.insertMessage(aiMsg)
                syncMessageToRemote(aiMsg)
            } catch (e: Exception) {
                val uid = authRepository.getEffectiveUserId()
                val errorMsg = MessageEntity(
                    userId = uid,
                    content = medicalRagService.getOfflineFallbackResponse(trimmed),
                    isFromUser = false,
                    timestamp = System.currentTimeMillis()
                )
                messageDao.insertMessage(errorMsg)
            } finally {
                _isSending.value = false
            }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            val uid = authRepository.getEffectiveUserId()
            messageDao.deleteAllMessages(uid)
            val welcomeMsg = MessageEntity(
                userId = uid,
                content = "Hello! 👋 I'm your **MediGuard Assistant**.\n\n" +
                          "I'm here to help you:\n" +
                          "• **Track medications & doses** — keep your adherence on schedule\n" +
                          "• **Look up drug information** — warnings, uses, and precautions from **FDA DailyMed**\n" +
                          "• **Check food & alcohol interactions** — stay safe with your prescriptions\n\n" +
                          "How can I assist you with your health today?",
                isFromUser = false,
                timestamp = System.currentTimeMillis()
            )
            messageDao.insertMessage(welcomeMsg)
        }
    }

    private fun syncMessageToRemote(msg: MessageEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val user = SupabaseService.client.auth.currentSessionOrNull()?.user
                val isUuid = user != null && runCatching { java.util.UUID.fromString(user.id) }.isSuccess
                if (isUuid && user != null) {
                    val dto = com.mediguard.app.data.remote.dto.MessageDto(
                        userId = user.id,
                        content = msg.content,
                        isFromUser = msg.isFromUser,
                        timestamp = msg.timestamp,
                        createdAt = java.time.Instant.ofEpochMilli(msg.timestamp).toString()
                    )
                    SupabaseService.client.from("messages").insert(dto)
                }
            } catch (_: Exception) {
                // Offline or local-only; Room preserves message safely
            }
        }
    }
}
