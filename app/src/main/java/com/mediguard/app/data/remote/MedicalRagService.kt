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
class MedicalRagService(
    private val baseUrl: String = BuildConfig.SUPABASE_URL,
    private val anonKey: String = BuildConfig.SUPABASE_KEY
) {
    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /**
     * Sends a clinical question to the secure Supabase Edge Function.
     */
    suspend fun queryMedicalChat(
        question: String,
        authToken: String? = null
    ): Result<RagChatResponse> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trimEnd('/')
        if (cleanBase.isBlank() || cleanBase == "placeholder") {
            return@withContext Result.failure(IllegalStateException("Supabase URL is not configured."))
        }

        val endpoint = "$cleanBase/functions/v1/medical-chat"
        var connection: HttpURLConnection? = null
        try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 25000
                doInput = true
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("apikey", anonKey)
                val effectiveToken = authToken?.takeIf { it.isNotBlank() } ?: anonKey
                setRequestProperty("Authorization", "Bearer $effectiveToken")
            }

            // Write request body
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
                Log.w(TAG, "Medical chat Edge Function error ($statusCode): $responseBody")
                return@withContext Result.failure(
                    RuntimeException("Edge Function returned HTTP $statusCode: $responseBody")
                )
            }

            val parsedResponse = jsonParser.decodeFromString(RagChatResponse.serializer(), responseBody)
            Result.success(parsedResponse)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query medical chat: ${e.message}", e)
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Appends clickable citation links and metadata to a grounded answer.
     * Deduplicates references and formats as clean Markdown bullet points.
     */
    fun formatMessageWithSources(response: RagChatResponse): String {
        if (response.sources.isEmpty()) {
            return response.answer
        }

        // Deduplicate sources to avoid repeating identical titles and URLs
        val uniqueSources = response.sources.distinctBy { source ->
            val u = source.source_url?.trim()?.lowercase() ?: ""
            val t = (source.source_title ?: source.drug_name ?: "").trim().lowercase()
            val s = (source.clinical_section ?: "").trim().lowercase()
            "$u|$t|$s"
        }

        val sb = StringBuilder(response.answer.trim())
        sb.append("\n\n**Sources:**")
        uniqueSources.forEach { source ->
            val title = source.source_title?.takeIf { it.isNotBlank() }
                ?: source.drug_name
                ?: "Medical Reference"
            val sectionTag = if (!source.clinical_section.isNullOrBlank()) " [${source.clinical_section}]" else ""
            val url = source.source_url?.takeIf { it.isNotBlank() }

            if (url != null) {
                sb.append("\n• [$title$sectionTag]($url)")
            } else {
                sb.append("\n• $title$sectionTag")
            }
        }
        return sb.toString()
    }


    /**
     * Safe, explicitly labeled offline fallback response when network/RAG is unavailable.
     * Never masquerades as verified clinical literature.
     */
    fun getOfflineFallbackResponse(query: String): String {
        val lower = query.lowercase()
        val advice = when {
            lower.contains("severe") || lower.contains("allergy") || lower.contains("reaction") || lower.contains("breathe") || lower.contains("chest pain") ->
                "If you experience severe reactions like difficulty breathing, rash, facial swelling, or dizziness, seek emergency medical care immediately (call 911). For mild symptoms, discuss with your prescribing physician."
            lower.contains("miss") || lower.contains("forgot") ->
                "If you missed a dose, take it as soon as you remember. If it is close to your next scheduled dose, skip the missed one. Never double up doses without consulting your doctor or pharmacist."
            lower.contains("schedule") || lower.contains("pill") || lower.contains("today") || lower.contains("dose") ->
                "You can view and log today's doses directly on your Home screen. Remember to take each dose with a full glass of water and tap 'Take Now' to keep your adherence score high!"
            lower.contains("food") || lower.contains("eat") || lower.contains("meal") ->
                "Food requirements vary by medicine. For example, metformin is taken with meals to minimize stomach upset, whereas levothyroxine is taken on an empty stomach. Always check your prescription label."
            lower.contains("alcohol") || lower.contains("drink") ->
                "Alcohol can interact dangerously with many prescription medications, including NSAIDs, acetaminophen, sedatives, and metformin. Consult your doctor or pharmacist regarding alcohol restrictions."
            lower.contains("hello") || lower.contains("hi") || lower.contains("hey") ->
                "Hello! I am your MediGuard health assistant. I can help track your medications, check pill schedules, and answer medication guidance questions. How can I help you today?"
            lower.contains("thank") ->
                "You're very welcome! Stay healthy and remember to take your medications on time. I'm always here if you have more questions."
            else ->
                "MediGuard is currently operating in offline mode. For specific clinical questions, dosages, or medication changes, always consult your physician or pharmacist."
        }

        return "[Offline Assistant Mode]\n" +
               "Notice: Network is currently unavailable. This response is an offline template and is not verified against medical reference literature.\n\n" +
               advice
    }

    companion object {
        private const val TAG = "MedicalRagService"
    }
}
