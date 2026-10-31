package com.mediguard.app.ui.chat

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.local.dao.MessageDao
import com.mediguard.app.data.local.entity.MessageEntity
import com.mediguard.app.data.remote.SupabaseService
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import com.mediguard.app.data.remote.dto.toDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class PrescriptionContextState(
    val prescriptionId: String,
    val title: String,
    val contextSummary: String,
    val imageUri: String? = null
)

class ChatViewModel(
    private val messageDao: MessageDao,
    private val authRepository: com.mediguard.app.domain.repository.AuthRepository,
    private val medicalRagService: com.mediguard.app.data.remote.MedicalRagService = com.mediguard.app.data.remote.MedicalRagService(),
    private val application: Application? = null,
    private val coroutineScope: kotlinx.coroutines.CoroutineScope? = null
) : ViewModel() {

    private val scope: kotlinx.coroutines.CoroutineScope
        get() = coroutineScope ?: viewModelScope

    private val _userId = MutableStateFlow<String?>(null)

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending

    private val _activePrescription = MutableStateFlow<PrescriptionContextState?>(null)
    val activePrescription: StateFlow<PrescriptionContextState?> = _activePrescription

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage

    private val _lastFailedMessage = MutableStateFlow<String?>(null)
    val lastFailedMessage: StateFlow<String?> = _lastFailedMessage
    private val _lastFailedAttachment = MutableStateFlow<String?>(null)
    private val _lastFailedAttachmentUri = MutableStateFlow<String?>(null)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val allMessages: StateFlow<List<MessageEntity>> = _userId.flatMapLatest { uid ->
        val effectiveUid = uid ?: authRepository.getEffectiveUserId()
        messageDao.getAllMessages(effectiveUid)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch {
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
                    timestamp = System.currentTimeMillis(),
                    syncStatus = "LOCAL_ONLY"
                )
                messageDao.insertMessage(welcomeMsg)
            }
        }
    }

    fun setPrescriptionContext(id: String, title: String, context: String, imageUri: String? = null) {
        _activePrescription.value = PrescriptionContextState(
            prescriptionId = id,
            title = title,
            contextSummary = context,
            imageUri = imageUri
        )
    }

    fun clearPrescriptionContext() {
        _activePrescription.value = null
    }

    fun dismissError() {
        _errorMessage.value = null
    }

    fun sendMessage(content: String, attachmentName: String? = null, attachmentUri: String? = null) {
        if (_isSending.value) return
        val trimmed = content.trim()
        if (trimmed.isBlank() && attachmentName.isNullOrBlank()) return

        val isImageAttachment = !attachmentUri.isNullOrBlank() && run {
            val nameLower = attachmentName?.lowercase().orEmpty()
            val uriLower = attachmentUri.lowercase()
            nameLower.endsWith(".jpg") || nameLower.endsWith(".jpeg") || nameLower.endsWith(".png") ||
            nameLower.endsWith(".webp") || nameLower.endsWith(".bmp") ||
            uriLower.contains("image") || uriLower.contains("media") || uriLower.contains("photo") ||
            (!nameLower.endsWith(".pdf") && !nameLower.endsWith(".txt") && !nameLower.endsWith(".doc"))
        }

        // Cache attachment locally if provided so permissions persist across follow-up queries
        val persistentAttachmentUri = if (!attachmentUri.isNullOrBlank()) {
            saveAttachmentLocally(attachmentUri, attachmentName)
        } else null

        // If an attachment was uploaded in chat, set it as the active prescription/report context
        if (!persistentAttachmentUri.isNullOrBlank()) {
            val docTitle = attachmentName?.takeIf { it.isNotBlank() } ?: "Attached Medical Report"
            _activePrescription.value = PrescriptionContextState(
                prescriptionId = "chat_${System.currentTimeMillis()}",
                title = docTitle,
                contextSummary = "Attached Medical Document / Lab Report: $docTitle",
                imageUri = persistentAttachmentUri
            )
        }

        val effectiveAttachmentUri = persistentAttachmentUri ?: attachmentUri
        val displayContent = when {
            isImageAttachment -> {
                if (trimmed.isNotBlank()) "[IMAGE:$effectiveAttachmentUri]\n$trimmed" else "[IMAGE:$effectiveAttachmentUri]"
            }
            !attachmentName.isNullOrBlank() -> {
                if (trimmed.isNotBlank()) "[Attached: $attachmentName]\n$trimmed" else "[Attached: $attachmentName]"
            }
            else -> trimmed
        }

        scope.launch {
            _isSending.value = true
            _errorMessage.value = null
            try {
                val uid = authRepository.getEffectiveUserId()
                val isRegistered = uid != "guest" && runCatching { java.util.UUID.fromString(uid) }.isSuccess
                val syncStatus = if (isRegistered) "PENDING_INSERT" else "LOCAL_ONLY"
                val userMsg = MessageEntity(
                    userId = uid,
                    content = displayContent,
                    isFromUser = true,
                    timestamp = System.currentTimeMillis(),
                    syncStatus = syncStatus
                )
                messageDao.insertMessage(userMsg)
                if (isRegistered) {
                    syncMessageToRemote(userMsg)
                }

                val activeCtx = _activePrescription.value
                val effectiveUri = persistentAttachmentUri ?: activeCtx?.imageUri
                val imageBytes = readImageBytes(effectiveUri)
                val imageMimeType = if (effectiveUri?.endsWith(".png", true) == true) "image/png" else "image/jpeg"

                val query = when {
                    !attachmentName.isNullOrBlank() && trimmed.isNotBlank() ->
                        "$trimmed (referring to $attachmentName)"
                    !attachmentName.isNullOrBlank() && trimmed.isBlank() ->
                        "Please analyze and explain this attached medical document ('$attachmentName') in simple, clear language. Highlight any diagnoses, test results, prescribed medications, and important precautions."
                    else -> trimmed
                }

                // Collect multi-turn history excluding current message
                val messagesSnapshot = allMessages.value.ifEmpty {
                    runCatching { messageDao.getAllMessages(uid).first() }.getOrDefault(emptyList())
                }
                val recentHistory = messagesSnapshot
                    .filter { it.timestamp < userMsg.timestamp }
                    .takeLast(6)
                    .map { msg ->
                        val clean = msg.content
                            .replace(Regex("\\[IMAGE:.*?\\]"), "[Attached medical report image]")
                            .replace(Regex("\\[Attached:.*?\\]"), "[Attached document]")
                            .trim()
                        clean to msg.isFromUser
                    }

                val sessionToken = runCatching {
                    SupabaseService.client.auth.currentSessionOrNull()?.accessToken
                }.getOrNull()

                val ragResult = medicalRagService.queryMedicalChat(
                    question = query,
                    authToken = sessionToken,
                    prescriptionContext = activeCtx?.contextSummary,
                    imageBytes = imageBytes,
                    imageMimeType = imageMimeType,
                    conversationHistory = recentHistory
                )

                if (ragResult.isSuccess) {
                    val response = ragResult.getOrThrow()
                    val replyText = medicalRagService.formatMessageWithSources(response)
                    val aiMsg = MessageEntity(
                        userId = uid,
                        content = replyText,
                        isFromUser = false,
                        timestamp = System.currentTimeMillis(),
                        syncStatus = syncStatus
                    )
                    messageDao.insertMessage(aiMsg)
                    if (isRegistered) {
                        syncMessageToRemote(aiMsg)
                    }
                    _lastFailedMessage.value = null
                    _lastFailedAttachment.value = null
                    _lastFailedAttachmentUri.value = null
                    _errorMessage.value = null
                } else {
                    _lastFailedMessage.value = trimmed
                    _lastFailedAttachment.value = attachmentName
                    _lastFailedAttachmentUri.value = attachmentUri
                    _errorMessage.value = classifyErrorMessage(ragResult.exceptionOrNull())
                }
            } catch (e: Exception) {
                _lastFailedMessage.value = trimmed
                _lastFailedAttachment.value = attachmentName
                _lastFailedAttachmentUri.value = attachmentUri
                _errorMessage.value = classifyErrorMessage(e)
            } finally {
                _isSending.value = false
            }
        }
    }

    fun retryLastMessage() {
        val failed = _lastFailedMessage.value ?: return
        val attachment = _lastFailedAttachment.value
        val attachmentUri = _lastFailedAttachmentUri.value
        if (_isSending.value) return

        scope.launch {
            _isSending.value = true
            _errorMessage.value = null
            try {
                val uid = authRepository.getEffectiveUserId()
                val isRegistered = uid != "guest" && runCatching { java.util.UUID.fromString(uid) }.isSuccess
                val syncStatus = if (isRegistered) "PENDING_INSERT" else "LOCAL_ONLY"
                val activeCtx = _activePrescription.value
                val sessionToken = runCatching {
                    SupabaseService.client.auth.currentSessionOrNull()?.accessToken
                }.getOrNull()

                val effectiveUri = attachmentUri ?: activeCtx?.imageUri
                val imageBytes = readImageBytes(effectiveUri)
                val imageMimeType = if (effectiveUri?.endsWith(".png", true) == true) "image/png" else "image/jpeg"

                val query = when {
                    !attachment.isNullOrBlank() && failed.isNotBlank() ->
                        "$failed (referring to $attachment)"
                    !attachment.isNullOrBlank() && failed.isBlank() ->
                        "Please analyze and explain this attached medical document ('$attachment') in simple, clear language."
                    else -> failed
                }

                val messagesSnapshot = allMessages.value.ifEmpty {
                    runCatching { messageDao.getAllMessages(uid).first() }.getOrDefault(emptyList())
                }
                val recentHistory = messagesSnapshot
                    .takeLast(6)
                    .map { msg ->
                        val clean = msg.content
                            .replace(Regex("\\[IMAGE:.*?\\]"), "[Attached medical report image]")
                            .replace(Regex("\\[Attached:.*?\\]"), "[Attached document]")
                            .trim()
                        clean to msg.isFromUser
                    }

                val ragResult = medicalRagService.queryMedicalChat(
                    question = query,
                    authToken = sessionToken,
                    prescriptionContext = activeCtx?.contextSummary,
                    imageBytes = imageBytes,
                    imageMimeType = imageMimeType,
                    conversationHistory = recentHistory
                )

                if (ragResult.isSuccess) {
                    val response = ragResult.getOrThrow()
                    val replyText = medicalRagService.formatMessageWithSources(response)
                    val aiMsg = MessageEntity(
                        userId = uid,
                        content = replyText,
                        isFromUser = false,
                        timestamp = System.currentTimeMillis(),
                        syncStatus = syncStatus
                    )
                    messageDao.insertMessage(aiMsg)
                    if (isRegistered) {
                        syncMessageToRemote(aiMsg)
                    }
                    _lastFailedMessage.value = null
                    _lastFailedAttachment.value = null
                    _lastFailedAttachmentUri.value = null
                    _errorMessage.value = null
                } else {
                    _errorMessage.value = classifyErrorMessage(ragResult.exceptionOrNull())
                }
            } catch (e: Exception) {
                _errorMessage.value = classifyErrorMessage(e)
            } finally {
                _isSending.value = false
            }
        }
    }

    private fun classifyErrorMessage(throwable: Throwable?): String {
        if (throwable == null) {
            return "Couldn't connect to MediGuard right now. Check your connection and try again."
        }
        val msg = throwable.message?.lowercase().orEmpty()
        val causeMsg = throwable.cause?.message?.lowercase().orEmpty()
        val combined = "$msg $causeMsg"

        return when {
            throwable is java.net.SocketTimeoutException || combined.contains("timeout") || combined.contains("timed out") ->
                "Couldn't connect to MediGuard: response took longer than expected. Tap retry to try again."
            combined.contains("401") || combined.contains("unauthorized") || combined.contains("session") || combined.contains("jwt") ->
                "Couldn't connect to MediGuard: your session has expired. Please sign in again."
            combined.contains("429") || combined.contains("rate limit") || combined.contains("resource_exhausted") || combined.contains("too many requests") ->
                "Couldn't connect to MediGuard: server is busy right now. Please wait a moment and try again."
            throwable is java.net.UnknownHostException || throwable is java.net.ConnectException || combined.contains("unable to resolve host") || combined.contains("failed to connect") ->
                "Couldn't connect to MediGuard. Please check your internet connection and try again."
            else ->
                "Couldn't connect to MediGuard right now. Check your connection and try again."
        }
    }

    private fun readImageBytes(uriString: String?): ByteArray? {
        if (uriString.isNullOrBlank()) return null
        val app = application ?: return null
        return runCatching {
            val uri = Uri.parse(uriString)
            val isPdf = uriString.endsWith(".pdf", ignoreCase = true) ||
                (uri.scheme == "content" && app.contentResolver.getType(uri)?.contains("pdf", ignoreCase = true) == true)

            val rawBytes = if (isPdf) {
                renderPdfPageToJpeg(uri, app)
            } else if (uri.scheme == "content") {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } else {
                val file = if (uri.scheme == "file") File(uri.path ?: uriString) else File(uriString)
                if (file.exists()) file.readBytes() else null
            }

            rawBytes?.let { bytes ->
                if (bytes.size > 1024 * 1024) {
                    compressImageBytes(bytes)
                } else {
                    bytes
                }
            }
        }.getOrNull()
    }

    private fun compressImageBytes(rawBytes: ByteArray, maxDim: Int = 1600, quality: Int = 85): ByteArray {
        return runCatching {
            val options = android.graphics.BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, options)
            var sampleSize = 1
            while (options.outWidth / sampleSize > maxDim || options.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOptions = android.graphics.BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
            val bitmap = android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                ?: return rawBytes
            val stream = java.io.ByteArrayOutputStream()
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, stream)
            stream.toByteArray()
        }.getOrDefault(rawBytes)
    }

    private fun saveAttachmentLocally(sourceUriStr: String, name: String?): String {
        val app = application ?: return sourceUriStr
        return runCatching {
            val uri = Uri.parse(sourceUriStr)
            val reportsDir = File(app.filesDir, "chat_reports").apply { if (!exists()) mkdirs() }
            val ext = when {
                name?.endsWith(".png", true) == true -> ".png"
                name?.endsWith(".pdf", true) == true -> ".pdf"
                else -> ".jpg"
            }
            val targetFile = File(reportsDir, "report_${System.currentTimeMillis()}$ext")
            val stream = if (uri.scheme == "content") {
                app.contentResolver.openInputStream(uri)
            } else {
                val f = if (uri.scheme == "file") File(uri.path ?: sourceUriStr) else File(sourceUriStr)
                if (f.exists()) f.inputStream() else null
            }
            stream?.use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (targetFile.exists() && targetFile.length() > 0) {
                targetFile.absolutePath
            } else {
                sourceUriStr
            }
        }.getOrDefault(sourceUriStr)
    }

    private fun renderPdfPageToJpeg(uri: Uri, app: Application): ByteArray? {
        return runCatching {
            val pfd: android.os.ParcelFileDescriptor? = if (uri.scheme == "content") {
                app.contentResolver.openFileDescriptor(uri, "r")
            } else {
                val file = if (uri.scheme == "file") File(uri.path ?: uri.toString()) else File(uri.toString())
                if (file.exists()) {
                    android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                } else null
            }

            pfd?.use { descriptor ->
                val renderer = android.graphics.pdf.PdfRenderer(descriptor)
                renderer.use { pdfRenderer ->
                    if (pdfRenderer.pageCount > 0) {
                        val page = pdfRenderer.openPage(0)
                        page.use { pdfPage ->
                            val bitmap = android.graphics.Bitmap.createBitmap(
                                pdfPage.width * 2,
                                pdfPage.height * 2,
                                android.graphics.Bitmap.Config.ARGB_8888
                            )
                            val canvas = android.graphics.Canvas(bitmap)
                            canvas.drawColor(android.graphics.Color.WHITE)
                            pdfPage.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val stream = java.io.ByteArrayOutputStream()
                            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, stream)
                            stream.toByteArray()
                        }
                    } else null
                }
            }
        }.getOrNull()
    }

    fun clearChatHistory() {
        scope.launch {
            val uid = authRepository.getEffectiveUserId()
            messageDao.deleteAllMessages(uid)
            _activePrescription.value = null
            val welcomeMsg = MessageEntity(
                userId = uid,
                content = "Hello! 👋 I'm your **MediGuard Assistant**.\n\n" +
                          "I'm here to help you:\n" +
                          "• **Track medications & doses** — keep your adherence on schedule\n" +
                          "• **Look up drug information** — warnings, uses, and precautions from **FDA DailyMed**\n" +
                          "• **Check food & alcohol interactions** — stay safe with your prescriptions\n\n" +
                          "How can I assist you with your health today?",
                isFromUser = false,
                timestamp = System.currentTimeMillis(),
                syncStatus = "LOCAL_ONLY"
            )
            messageDao.insertMessage(welcomeMsg)
        }
    }

    private fun syncMessageToRemote(msg: MessageEntity) {
        scope.launch(Dispatchers.IO) {
            try {
                val user = SupabaseService.client.auth.currentSessionOrNull()?.user
                val isUuid = user != null && runCatching { java.util.UUID.fromString(user.id) }.isSuccess
                if (isUuid && user != null) {
                    val dto = msg.toDto()
                    SupabaseService.client.postgrest["messages"].upsert(dto)
                    messageDao.updateSyncStatusByTimestamp(msg.userId, msg.timestamp, "SYNCED")
                }
            } catch (e: Exception) {
                // If offline or network error, message remains PENDING_INSERT in Room for SyncWorker to retry
                android.util.Log.w("ChatViewModel", "Message remote sync deferred to SyncWorker: ${e.message?.take(80)}")
                application?.let { com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(it) }
            }
        }
    }
}
