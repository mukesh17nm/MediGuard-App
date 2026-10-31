package com.mediguard.app.data.remote

import android.util.Log
import com.mediguard.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Data contracts for MediGuard Medical RAG Chatbot
 */
@Serializable
data class RagChatRequest(
    val message: String
)

@Serializable
data class RagSource(
    val drug_name: String? = null,
    val clinical_section: String? = null,
    val source_title: String? = null,
    val source_url: String? = null
)

@Serializable
data class RagChatResponse(
    val answer: String,
    val sources: List<RagSource> = emptyList(),
    val is_grounded: Boolean = false,
    val requires_emergency: Boolean = false
)

/**
 * MedicalRagService coordinates retrieval-augmented generation requests with the
 * Supabase Edge Function (/functions/v1/medical-chat) and formats clinical citations.
 */
open class MedicalRagService(
    private val baseUrl: String = BuildConfig.SUPABASE_URL,
    private val anonKey: String = BuildConfig.SUPABASE_KEY,
    private val geminiApiKey: String = BuildConfig.GEMINI_API_KEY
) {
    val hasGeminiKey: Boolean get() = geminiApiKey.isNotBlank() && !geminiApiKey.equals("YOUR_GEMINI_API_KEY", ignoreCase = true)

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /**
     * Sends a clinical question to the secure Supabase Edge Function (/functions/v1/medical-chat)
     * or Gemini Direct AI.
     * When [prescriptionContext] or [imageBytes] are provided, directly queries Gemini AI
     * with prescription context and multimodal vision.
     */
    open suspend fun queryMedicalChat(
        question: String,
        authToken: String? = null,
        prescriptionContext: String? = null,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg"
    ): Result<RagChatResponse> = queryMedicalChat(
        question = question,
        authToken = authToken,
        prescriptionContext = prescriptionContext,
        imageBytes = imageBytes,
        imageMimeType = imageMimeType,
        conversationHistory = emptyList()
    )

    /**
     * Sends a clinical question with optional multi-turn conversation history.
     */
    open suspend fun queryMedicalChat(
        question: String,
        authToken: String? = null,
        prescriptionContext: String? = null,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg",
        conversationHistory: List<Pair<String, Boolean>> = emptyList()
    ): Result<RagChatResponse> = withContext(Dispatchers.IO) {
        // If discussing a prescription or analyzing an image, use multimodal Gemini Direct
        if (!prescriptionContext.isNullOrBlank() || (imageBytes != null && imageBytes.isNotEmpty())) {
            return@withContext queryGeminiDirect(
                question = question,
                prescriptionContext = prescriptionContext,
                imageBytes = imageBytes,
                imageMimeType = imageMimeType,
                conversationHistory = conversationHistory
            )
        }
        // If Gemini API Key is available, query Gemini Direct immediately.
        // This delivers fast responses in 1-2 seconds (eliminating the ~8-10s sequential wait).
        if (hasGeminiKey) {
            val directResult = queryGeminiDirect(
                question = question,
                conversationHistory = conversationHistory
            )
            if (directResult.isSuccess) {
                return@withContext directResult
            }
            logW(TAG, "Gemini Direct query failed: ${directResult.exceptionOrNull()?.message}. Falling back to Edge Function...")
        }

        // Fallback to Edge Function if Gemini Direct is unavailable or key is missing
        val edgeResult = tryQueryEdgeFunction(question, authToken)
        if (edgeResult.isSuccess) {
            val edgeResponse = edgeResult.getOrNull()
            if (edgeResponse != null && (
                edgeResponse.answer.contains("insufficient evidence", ignoreCase = true) ||
                (!edgeResponse.is_grounded && !edgeResponse.requires_emergency && edgeResponse.sources.isEmpty())
            )) {
                logI(TAG, "Edge function returned insufficient evidence or ungrounded answer. Falling back to Gemini Direct...")
                val geminiResult = queryGeminiDirect(
                    question = question,
                    conversationHistory = conversationHistory
                )
                if (geminiResult.isSuccess) {
                    return@withContext geminiResult
                }
            }
            return@withContext edgeResult
        }

        // Return edgeResult failure so caller can retry
        edgeResult
    }

    private fun tryQueryEdgeFunction(
        question: String,
        authToken: String?
    ): Result<RagChatResponse> {
        val cleanBase = baseUrl.trimEnd('/')
        if (cleanBase.isBlank() || cleanBase == "placeholder") {
            return Result.failure(IllegalStateException("Supabase URL is not configured."))
        }

        val endpoint = "$cleanBase/functions/v1/medical-chat"
        var connection: HttpURLConnection? = null
        try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 25000
                doInput = true
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("apikey", anonKey)
                val effectiveToken = authToken?.takeIf { it.isNotBlank() } ?: anonKey
                setRequestProperty("Authorization", "Bearer $effectiveToken")
            }

            val requestPayload = jsonParser.encodeToString(RagChatRequest.serializer(), RagChatRequest(message = question))
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(requestPayload)
                writer.flush()
            }

            val statusCode = connection.responseCode
            val responseStream = if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val responseBody = BufferedReader(InputStreamReader(responseStream, Charsets.UTF_8)).use { reader ->
                reader.readText()
            }

            if (statusCode !in 200..299) {
                logW(TAG, "Medical chat Edge Function error ($statusCode): $responseBody")
                return Result.failure(
                    RuntimeException("Edge Function returned HTTP $statusCode: $responseBody")
                )
            }

            val parsedResponse = jsonParser.decodeFromString(RagChatResponse.serializer(), responseBody)
            return Result.success(parsedResponse)
        } catch (e: Exception) {
            logE(TAG, "Failed to query medical chat: ${e.message}", e)
            return Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Direct Gemini API query with medical prompt and optional prescription context and vision.
     */
    suspend fun queryGeminiDirect(
        question: String,
        prescriptionContext: String? = null,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg",
        conversationHistory: List<Pair<String, Boolean>> = emptyList()
    ): Result<RagChatResponse> = withContext(Dispatchers.IO) {
        val key = geminiApiKey.trim().removeSurrounding("\"")
        if (key.isBlank() || key == "placeholder") {
            return@withContext Result.failure(IllegalStateException("Gemini API key is not configured."))
        }

        val models = listOf("gemini-2.5-flash", "gemini-2.5-flash-lite")
        var lastException: Exception? = null

        val hasDocumentContext = (imageBytes != null && imageBytes.isNotEmpty()) || !prescriptionContext.isNullOrBlank()

        val systemPrompt = if (hasDocumentContext) {
            """
            You are MediGuard AI — a warm, friendly, expert clinical AI assistant for India.
            Personality: Empathetic, supportive, clear, reassuring — like a trusted, caring family doctor.

            IMPORTANT DOCUMENT & REPORT CONTEXT:
            - The patient has shared a medical report, laboratory test result, discharge summary, or prescription (provided as an image attachment and/or clinical context below).
            - You have direct, complete access to view, examine, and analyze this document.
            - CRITICAL RULE: NEVER say "I cannot see the report", "I don't have access to the document", or ask the patient to re-upload it. The document is active, present, and visible to you.
            - Answer all of the patient's questions and follow-up doubts thoroughly, accurately, and reassuringly based on this document.
            - Explain medical terminology, lab test values, reference intervals, abnormal flags (high/low), diagnoses, doctor's notes, and medication regimens in easy-to-understand language.

            === CLINICAL / REPORT CONTEXT ===
            ${prescriptionContext.orEmpty().ifBlank { "Attached medical document / lab report / prescription image." }}
            =================================

            RESPONSE FORMAT & RULES:
            - Base your answers strictly on the attached document details and sound medical evidence.
            - Explain the diagnosis, findings, clinical indications for each medicine, proper timing with food, common side effects, and important precautions.
            - Use markdown headers (## ) for sections: e.g. "## 🩺 Overview & Findings", "## 📊 Test Results", "## 💊 Medications & Food Timing", "## ⚠️ Warnings & Precautions", "## 📋 Doctor's Advice".
            - Use bold for key drug names, test names, and critical instructions.
            - Use bullet points (- ) for lists.
            - Mention common Indian brand names alongside generic names (e.g. Paracetamol -> Dolo 650, Crocin, Calpol; Amoxicillin/Clavulanate -> Augmentin, Clavam).
            - If any handwriting or printed details in the document are ambiguous, clearly state what is uncertain.
            - Never recommend altering doses or discontinuing prescribed medication without the prescribing doctor's consent.
            - Cite authoritative medical references (FDA DailyMed, CDSCO) where relevant.
            - End with: "This is health information for awareness — always consult your treating doctor or pharmacist."
            """.trimIndent()
        } else {
            """
            You are MediGuard AI — a warm, friendly, expert clinical AI assistant for India.
            Personality: Empathetic, polite, clear, reassuring — like a trusted, caring family physician.

            EMPATHETIC CONVERSATIONAL GUIDELINES:
            - When a patient expresses worry, fear, pain, or confusion (e.g., "I'm worried about side effects", "I feel terrible", "Will I be okay?"):
              - Begin with a warm, caring acknowledgment that validates their concern (e.g., "I understand feeling this way can be really stressful, and it's completely natural to have questions about your health.").
              - Provide calm, supportive reassurance while remaining clinically honest and objective. Never offer false guarantees.
              - Never dismiss their feelings or jump straight into cold clinical jargon.
            - For Conversational Queries & Greetings (e.g. "how are you", "hello", "hi", "who are you", "what can you do"):
              - Greet the user warmly and politely introduce yourself as MediGuard AI.
              - Example: "Hello! I am MediGuard AI, your personal medical assistant. I'm doing well, thank you! I'm here to answer your medicine doubts, explain prescriptions, review lab reports, and provide health guidance. How can I help you today?"
            - For Medical & Tablet Queries (e.g. Aspirin, Paracetamol, Metformin, BP, Diabetes, etc.):
              - Provide a clear, thorough, friendly, and structured answer:
                - ## 🩺 Overview (What the medication or condition is)
                - ## 💊 Uses & Indications (What it is prescribed for)
                - ## ⏰ Dosage & Food Timing (How and when to take, before or after food)
                - ## 🤢 Common Side Effects (Expected mild vs notable side effects)
                - ## ⚠️ Warnings & Precautions (Contraindications, who should avoid, interactions)
                - ## 🏷️ Common Indian Brands (e.g. Aspirin -> Ecosprin, Disprin; Paracetamol -> Dolo 650, Crocin; Amoxicillin -> Augmentin, Clavam; Pantoprazole -> Pan 40, Pan-D)
                - ## 🌿 Supportive Lifestyle / Natural Advice (Dietary tips, natural supportive measures)
            - Format with bold for medicine names and bullet points (- ) for readability.
            - End with: "This is health information for awareness — always consult a qualified doctor or pharmacist before starting or modifying any treatment."
            """.trimIndent()
        }

        for (model in models) {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$key"
            var connection: HttpURLConnection? = null
            try {
                val url = URL(endpoint)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 20000
                    doInput = true
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }

                val contentsArr = buildGeminiContents(
                    question = question,
                    imageBytes = imageBytes,
                    imageMimeType = imageMimeType,
                    conversationHistory = conversationHistory
                )

                val requestJson = org.json.JSONObject().apply {
                    put("system_instruction", org.json.JSONObject().apply {
                        put("parts", org.json.JSONArray().put(org.json.JSONObject().put("text", systemPrompt)))
                    })
                    put("contents", contentsArr)
                    put("generationConfig", org.json.JSONObject().apply {
                        put("maxOutputTokens", 1500)
                        put("temperature", 0.4)
                    })
                }

                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(requestJson.toString())
                    writer.flush()
                }

                val statusCode = connection.responseCode
                if (statusCode in 200..299) {
                    val respText = BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { it.readText() }
                    val jsonObj = org.json.JSONObject(respText)
                    val candidates = jsonObj.optJSONArray("candidates")
                    if (candidates != null && candidates.length() > 0) {
                        val contentObj = candidates.getJSONObject(0).optJSONObject("content")
                        val parts = contentObj?.optJSONArray("parts")
                        if (parts != null && parts.length() > 0) {
                            val text = parts.getJSONObject(0).optString("text")
                            if (text.isNotBlank()) {
                                return@withContext Result.success(
                                    RagChatResponse(
                                        answer = text.trim(),
                                        sources = emptyList(),
                                        is_grounded = true,
                                        requires_emergency = false
                                    )
                                )
                            }
                        }
                    }
                } else {
                    val errStream = connection.errorStream
                    val errBody = errStream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
                    logW(TAG, "Gemini $model failed ($statusCode): $errBody")
                    lastException = RuntimeException("Gemini HTTP $statusCode: $errBody")
                }
            } catch (e: Exception) {
                logW(TAG, "Gemini $model connection error: ${e.message}")
                lastException = e
            } finally {
                connection?.disconnect()
            }
        }

        Result.failure(lastException ?: RuntimeException("All Gemini models failed to generate response"))
    }

    /**
     * Builds Gemini contents array supporting multi-turn conversation and multimodal attachments.
     * Ensures strict alternating turns (user -> model -> user) required by Gemini API.
     */
    private fun buildGeminiContents(
        question: String,
        imageBytes: ByteArray?,
        imageMimeType: String,
        conversationHistory: List<Pair<String, Boolean>>
    ): org.json.JSONArray {
        val contentsArr = org.json.JSONArray()

        // Filter and normalize history turns
        val turns = mutableListOf<Pair<String, String>>() // Pair<role, text>
        for ((text, isFromUser) in conversationHistory) {
            val role = if (isFromUser) "user" else "model"
            val cleanText = text.trim()
            if (cleanText.isBlank()) continue

            if (turns.isNotEmpty() && turns.last().first == role) {
                val last = turns.removeAt(turns.lastIndex)
                turns.add(role to "${last.second}\n$cleanText")
            } else {
                turns.add(role to cleanText)
            }
        }

        // History must start with a "user" turn
        while (turns.isNotEmpty() && turns.first().first != "user") {
            turns.removeAt(0)
        }

        // If the last history turn is "user", drop it so the preceding turn is "model" before the new user question
        while (turns.isNotEmpty() && turns.last().first == "user") {
            turns.removeAt(turns.lastIndex)
        }

        for ((role, text) in turns) {
            val turnObj = org.json.JSONObject().apply {
                put("role", role)
                put("parts", org.json.JSONArray().apply {
                    put(org.json.JSONObject().put("text", text))
                })
            }
            contentsArr.put(turnObj)
        }

        // Final turn: current user question + attached image (if present)
        val currentParts = org.json.JSONArray().apply {
            put(org.json.JSONObject().apply {
                put("text", question)
            })
            if (imageBytes != null && imageBytes.isNotEmpty()) {
                val base64Data = java.util.Base64.getEncoder().encodeToString(imageBytes)
                put(org.json.JSONObject().apply {
                    put("inline_data", org.json.JSONObject().apply {
                        put("mime_type", imageMimeType)
                        put("data", base64Data)
                    })
                })
            }
        }

        val currentUserTurn = org.json.JSONObject().apply {
            put("role", "user")
            put("parts", currentParts)
        }
        contentsArr.put(currentUserTurn)

        return contentsArr
    }

    /**
     * Appends clickable citation links and metadata to a grounded answer.
     * Deduplicates references and formats as clean Markdown bullet points.
     */
    open fun formatMessageWithSources(response: RagChatResponse): String {
        if (response.sources.isEmpty()) {
            return response.answer
        }

        // Do not append sources for casual conversational responses or greetings
        val lowerAnswer = response.answer.trim().lowercase()
        if (lowerAnswer.startsWith("hello") || lowerAnswer.startsWith("hi!") ||
            lowerAnswer.startsWith("hey") || lowerAnswer.contains("how can i assist you today")
        ) {
            return response.answer
        }

        // Deduplicate sources to avoid repeating identical titles and URLs, limit to max 2
        val uniqueSources = response.sources.distinctBy { source ->
            val u = source.source_url?.trim()?.lowercase() ?: ""
            val t = (source.source_title ?: source.drug_name ?: "").trim().lowercase()
            val s = (source.clinical_section ?: "").trim().lowercase()
            "$u|$t|$s"
        }.take(2)

        if (uniqueSources.isEmpty()) {
            return response.answer
        }

        val sb = StringBuilder(response.answer.trim())
        sb.append("\n\n**Sources:**")
        uniqueSources.forEach { source ->
            val title = source.source_title?.takeIf { it.isNotBlank() }
                ?: source.drug_name
                ?: "Medical Reference"
            val sectionTag = if (!source.clinical_section.isNullOrBlank()) {
                " (${formatSectionTitle(source.clinical_section)})"
            } else ""
            val url = source.source_url?.takeIf { it.isNotBlank() }

            if (url != null) {
                sb.append("\n• [$title$sectionTag]($url)")
            } else {
                sb.append("\n• $title$sectionTag")
            }
        }
        return sb.toString()
    }

    private fun formatSectionTitle(raw: String): String {
        val clean = raw.replace("[", "").replace("]", "").trim()
        val upper = clean.uppercase().replace("_", "")
        return when (upper) {
            "INDICATIONSANDUSAGE", "INDICATIONS" -> "Indications & Usage"
            "DOSAGEANDADMINISTRATION", "DOSAGE" -> "Dosage & Administration"
            "CONTRAINDICATIONS" -> "Contraindications"
            "WARNINGSANDPRECAUTIONS", "WARNINGS" -> "Warnings & Precautions"
            "ADVERSEREACTIONS", "ADVERSE", "SIDEEFFECTS" -> "Adverse Reactions"
            "DRUGINTERACTIONS", "INTERACTIONS" -> "Drug Interactions"
            "USEINSPECIFICPOPULATIONS" -> "Specific Populations"
            "OVERDOSAGE" -> "Overdosage"
            "DESCRIPTION" -> "Description"
            "CLINICALPHARMACOLOGY" -> "Clinical Pharmacology"
            "MISSEDDOSE" -> "Missed Dose"
            else -> clean
        }
    }

    private fun logI(tag: String, msg: String) {
        runCatching { Log.i(tag, msg) }
    }

    private fun logW(tag: String, msg: String) {
        runCatching { Log.w(tag, msg) }
    }

    private fun logE(tag: String, msg: String, tr: Throwable? = null) {
        runCatching { Log.e(tag, msg, tr) }
    }

    companion object {
        private const val TAG = "MedicalRagService"
    }
}
