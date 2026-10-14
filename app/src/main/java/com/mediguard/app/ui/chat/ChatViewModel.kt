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
    private val authRepository: com.mediguard.app.domain.repository.AuthRepository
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
                    content = "Hello! I'm your MediGuard Assistant. I'm here to help track your medication schedule, answer health queries, and ensure you never miss a dose.",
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

                delay(800)
                val lower = displayContent.lowercase()
                val replyText = when {
                    !attachmentName.isNullOrBlank() ->
                        "I've received your document '$attachmentName'. Please note that document summaries and guidance are for informational reference only. Always confirm medication dosages and interactions with your prescribing doctor or pharmacist."
                    lower.contains("hello") || lower.contains("hi") || lower.contains("hey") ->
                        "Hello! I am your MediGuard health assistant. I can help track your medications, check pill schedules, and answer dosage questions. How can I help you today?"
                    lower.contains("schedule") || lower.contains("pill") || lower.contains("today") || lower.contains("dose") ->
                        "You can view and log today's doses directly on your Home screen. Remember to take each dose with a full glass of water and tap 'Take Now' to keep your adherence score high!"
                    lower.contains("miss") || lower.contains("forgot") ->
                        "If you missed a dose, take it as soon as you remember. If it is close to your next scheduled dose, skip the missed one. Never double up doses without consulting your doctor."
                    lower.contains("side effect") || lower.contains("allergy") || lower.contains("reaction") ->
                        "If you experience severe reactions like difficulty breathing, rash, or dizziness, seek emergency medical care immediately. For mild symptoms, discuss with your prescribing physician."
                    lower.contains("thank") ->
                        "You're very welcome! Stay healthy and remember to take your medications on time. I'm always here if you have more questions."
                    else ->
                        "Thank you for sharing. For specific health concerns, always consult your physician. Is there a reminder or medication in MediGuard you'd like help managing?"
                }

                val aiMsg = MessageEntity(
                    userId = uid,
                    content = replyText,
                    isFromUser = false,
                    timestamp = System.currentTimeMillis()
                )
                messageDao.insertMessage(aiMsg)
                syncMessageToRemote(aiMsg)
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
                content = "Hello! I'm your MediGuard Assistant. I'm here to help track your medication schedule, answer health queries, and ensure you never miss a dose.",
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
