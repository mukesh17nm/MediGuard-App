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
import java.util.Locale

/**
 * Data contracts for MediGuard Medical RAG Chatbot
 */
@Serializable
data class RagChatTurn(
    val role: String,
    val text: String
)

@Serializable
data class RagChatRequest(
    val message: String,
    val patient_memory: String? = null,
    val patient_allergies: List<String>? = null,
    val conversation_history: List<RagChatTurn>? = null,
    val conversation_summary: String? = null,
    val prescription_context: String? = null,
    val image_base64: String? = null,
    val image_mime_type: String? = null,
    val allow_educational_fallback: Boolean = true
)

@Serializable
data class RagSource(
    val drug_name: String? = null,
    val clinical_section: String? = null,
    val source_title: String? = null,
    val source_url: String? = null,
    val publication_date: String? = null
)

@Serializable
data class RagChatResponse(
    val answer: String,
    val sources: List<RagSource> = emptyList(),
    val is_grounded: Boolean = false,
    val requires_emergency: Boolean = false
)

/**
 * MedicalRagService coordinates retrieval-augmented generation, multi-turn guidance,
 * and prescription/vision analysis strictly through the authenticated Supabase Edge Function
 * (/functions/v1/medical-chat), keeping Gemini API credentials exclusively server-side.
 */
open class MedicalRagService(
    private val baseUrl: String = BuildConfig.SUPABASE_URL,
    private val anonKey: String = BuildConfig.SUPABASE_KEY
) {

    private val jsonParser = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    /**
     * Sends a clinical question to the authenticated Supabase Edge Function (/functions/v1/medical-chat).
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
     * Overload for multi-turn history without patient memory parameters (backward compatibility).
     */
    open suspend fun queryMedicalChat(
        question: String,
        authToken: String?,
        prescriptionContext: String?,
        imageBytes: ByteArray?,
        imageMimeType: String,
        conversationHistory: List<Pair<String, Boolean>>
    ): Result<RagChatResponse> = queryMedicalChat(
        question = question,
        authToken = authToken,
        prescriptionContext = prescriptionContext,
        imageBytes = imageBytes,
        imageMimeType = imageMimeType,
        conversationHistory = conversationHistory,
        patientMemoryContext = null,
        patientAllergies = emptyList()
    )

    /**
     * Checks if a user clinical query describes emergency red-flag symptoms.
     */
    open fun isEmergencyQuery(query: String): Boolean = Companion.isEmergencyQuery(query)

    /**
     * Sends a clinical question with optional multi-turn conversation history and personalized medical memory.
     * Supabase medical knowledge retrieval (/functions/v1/medical-chat) is the PRIMARY evidence source.
     */
    open suspend fun queryMedicalChat(
        question: String,
        authToken: String? = null,
        prescriptionContext: String? = null,
        imageBytes: ByteArray? = null,
        imageMimeType: String = "image/jpeg",
        conversationHistory: List<Pair<String, Boolean>> = emptyList(),
        patientMemoryContext: String? = null,
        patientAllergies: List<String> = emptyList(),
        conversationSummary: String? = null
    ): Result<RagChatResponse> = withContext(Dispatchers.IO) {
        // 1. Red-Flag Emergency Symptom Interception (Immediate triage before network or AI call)
        if (isEmergencyQuery(question)) {
            return@withContext Result.success(
                RagChatResponse(
                    answer = VERIFIED_INDIAN_EMERGENCY_NOTICE,
                    sources = emptyList(),
                    is_grounded = true,
                    requires_emergency = true
                )
            )
        }

        val cleanBase = baseUrl.trimEnd('/')
        val isSupabaseConfigured = cleanBase.isNotBlank() && cleanBase != "placeholder" && anonKey.isNotBlank()

        // Unconfigured check: return failure cleanly when Supabase is not configured
        if (!isSupabaseConfigured) {
            return@withContext Result.failure(IllegalStateException("Supabase URL and client key are not configured."))
        }

        // Strict server-side auth requirement: Edge Function requires a valid authenticated user JWT
        val userToken = authToken?.trim()?.takeIf { it.isNotBlank() }
            ?: return@withContext Result.failure(
                IllegalStateException("Authentication required. Please sign in to use MediGuard AI.")
            )

        // Validate optional image attachment before network dispatch
        var encodedImage: String? = null
        var validatedMimeType: String? = null
        if (imageBytes != null && imageBytes.isNotEmpty()) {
            val normalizedMime = imageMimeType.trim().lowercase(Locale.ROOT)
            if (normalizedMime !in ALLOWED_IMAGE_MIME_TYPES) {
                return@withContext Result.failure(
                    IllegalArgumentException("Unsupported image format: $imageMimeType. Please upload a JPEG, PNG, or WEBP image.")
                )
            }
            if (imageBytes.size > MAX_CHAT_IMAGE_BYTES) {
                return@withContext Result.failure(
                    IllegalArgumentException("Attached image exceeds the 10 MB size limit.")
                )
            }
            encodedImage = java.util.Base64.getEncoder().encodeToString(imageBytes)
            validatedMimeType = normalizedMime
        }

        val hasDocumentContext = !prescriptionContext.isNullOrBlank() || encodedImage != null

        // Resolve relative pronouns ("it", "they", "this", "that") and follow-up ellipsis for RAG lookup
        val contextualQuery = if (hasDocumentContext) {
            sanitizePromptInput(question)
        } else {
            resolveContextualQuery(question, conversationHistory)
        }

        val historyTurns = conversationHistory.takeLast(16).mapNotNull { (text, isFromUser) ->
            val cleaned = sanitizePromptInput(text).take(2000)
            if (cleaned.isBlank()) null else RagChatTurn(role = if (isFromUser) "user" else "model", text = cleaned)
        }

        val requestPayload = RagChatRequest(
            message = contextualQuery,
            patient_memory = patientMemoryContext?.takeIf { it.isNotBlank() },
            patient_allergies = patientAllergies.takeIf { it.isNotEmpty() },
            conversation_history = historyTurns.takeIf { it.isNotEmpty() },
            conversation_summary = conversationSummary?.takeIf { it.isNotBlank() }?.take(1500),
            prescription_context = prescriptionContext?.takeIf { it.isNotBlank() }?.take(8000),
            image_base64 = encodedImage,
            image_mime_type = validatedMimeType,
            allow_educational_fallback = true
        )

        val edgeResult = tryQueryEdgeFunction(requestPayload, userToken)
        if (edgeResult.isSuccess) {
            val edgeResponse = edgeResult.getOrNull()
            if (edgeResponse != null) {
                if (edgeResponse.requires_emergency) {
                    return@withContext edgeResult
                }
                return@withContext Result.success(enforceSafetyPostFilter(edgeResponse, question, patientAllergies))
            }
        } else {
            logW(TAG, "Authenticated Supabase Edge Function query failed: ${edgeResult.exceptionOrNull()?.message}")
        }

        Result.failure(
            edgeResult.exceptionOrNull()
                ?: RuntimeException("Medical chat service is currently unreachable. Please check your connection or consult your healthcare provider.")
        )
    }

    /**
     * Contextualizes multi-turn user queries by resolving relative pronouns ("it", "they", "this", "that")
     * and short follow-up questions to the most recently discussed medicine or clinical subject.
     * Prevents search disconnects in vector RAG and conversational pipelines.
     */
    open fun resolveContextualQuery(
        question: String,
        conversationHistory: List<Pair<String, Boolean>>
    ): String {
        val trimmed = question.trim()
        if (conversationHistory.isEmpty() || trimmed.isBlank()) return trimmed

        val pronounRegex = Regex(
            """\b(?:it|its|this|that|they|them|the medicine|the drug|the second one|the first one|the third one|the latter|the former)\b""",
            RegexOption.IGNORE_CASE
        )
        val hasPronoun = pronounRegex.containsMatchIn(trimmed)

        val words = trimmed.split(Regex("""\s+"""))
        val isShortFollowup = words.size <= 6 && !trimmed.contains("what is ", ignoreCase = true) && !trimmed.contains("who is ", ignoreCase = true)

        val isFollowupPattern = Regex(
            """\b(?:how\s+does\s+it\s+work|side\s+effects?|how\s+to\s+take|dosage|dose|with\s+food|with\s+milk|with\s+water|missed\s+dose|contraindications?|precautions?)\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(trimmed)

        if (hasPronoun || isShortFollowup || isFollowupPattern) {
            val subject = extractDiscussedSubject(conversationHistory)
            if (!subject.isNullOrBlank() && !trimmed.contains(subject, ignoreCase = true)) {
                return "$subject: $trimmed"
            }
        }
        return trimmed
    }

    open fun extractDiscussedSubject(conversationHistory: List<Pair<String, Boolean>>): String? {
        val commonMedicines = listOf(
            "paracetamol", "metformin", "amoxicillin", "ibuprofen", "aspirin",
            "atorvastatin", "omeprazole", "pantoprazole", "cetirizine", "azithromycin",
            "dolo", "calpol", "crocin", "augmentin", "glycomet", "telmisartan", "amlodipine",
            "combiflam", "clavam", "cifran", "pan 40", "pantocid"
        )
        for ((text, _) in conversationHistory.asReversed()) {
            val lower = text.lowercase(Locale.ROOT)
            for (med in commonMedicines) {
                if (Regex("""\b${Regex.escape(med)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
                    return med.replaceFirstChar { it.uppercase() }
                }
            }
            val catalogueMatch = com.mediguard.app.domain.medicine.IndianMedicineCatalogue.getAll().firstOrNull { entry ->
                Regex("""\b${Regex.escape(entry.genericName)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
            }
            if (catalogueMatch != null) {
                return catalogueMatch.genericName
            }
        }
        return null
    }

    /**
     * Looks up medication information from MediGuard's local verified catalog (PrescriptionDrugKnowledge)
     * when the device is offline or network retrieval is unavailable.
     * Strictly disclaims that offline records do not replace current cloud references.
     */
    open fun queryOfflineDrugKnowledge(query: String): RagChatResponse? {
        val info = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.findDrugInfo(query)
            ?: return null

        val sb = StringBuilder()
        sb.append("### 📱 Offline Medication Reference: **${info.genericName}**\n\n")
        if (info.brandNames.isNotEmpty()) {
            sb.append("**Common Brands:** ${info.brandNames.joinToString(", ")}\n\n")
        }
        sb.append("• **Approved Uses / Indications:** ${info.uses}\n")
        sb.append("• **Key Warnings & Precautions:** ${info.warnings}\n")
        if (info.sideEffects.isNotBlank()) {
            sb.append("• **Reported Adverse Reactions:** ${info.sideEffects}\n")
        }
        if (info.contraindications.isNotBlank()) {
            sb.append("• **Contraindications:** ${info.contraindications}\n")
        }
        sb.append("\n⚠️ **Offline Disclaimer:** This information is retrieved from MediGuard's built-in offline drug catalog. Offline data may not reflect recent FDA or CDSCO revisions. Always consult your prescribing doctor or pharmacist.")

        return RagChatResponse(
            answer = sb.toString(),
            sources = emptyList(),
            is_grounded = false,
            requires_emergency = false
        )
    }

    private fun tryQueryEdgeFunction(
        request: RagChatRequest,
        authToken: String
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
                setRequestProperty("Authorization", "Bearer $authToken")
            }

            val requestPayload = jsonParser.encodeToString(
                RagChatRequest.serializer(),
                request
            )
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

            val responseBody = responseStream?.let { stream ->
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            }.orEmpty()

            if (statusCode !in 200..299) {
                logW(TAG, "Medical chat Edge Function error ($statusCode): ${responseBody.take(200)}")
                return Result.failure(
                    RuntimeException("Edge Function returned HTTP $statusCode")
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
            val dateTag = if (!source.publication_date.isNullOrBlank()) {
                " — Reviewed: ${source.publication_date}"
            } else ""
            val url = source.source_url?.takeIf { it.isNotBlank() }

            if (url != null) {
                sb.append("\n• [$title$sectionTag]($url)$dateTag")
            } else {
                sb.append("\n• $title$sectionTag$dateTag")
            }
        }

        val hasUsSources = uniqueSources.any {
            it.source_url?.contains("dailymed", ignoreCase = true) == true ||
            it.source_url?.contains("medlineplus", ignoreCase = true) == true ||
            it.source_title?.contains("FDA", ignoreCase = true) == true
        }
        if (hasUsSources) {
            sb.append("\n\n*Note: US FDA DailyMed and MedlinePlus citations represent US prescribing labels; Indian clinical practice follows CDSCO approvals.*")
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

    /**
     * Deterministic post-generation output filter.
     * Enforces clinical safety guardrails across both Supabase RAG and direct Gemini fallback paths,
     * ensuring safety notices are appended even if generative models omit them.
     */
    open fun enforceSafetyPostFilter(
        response: RagChatResponse,
        userQuery: String,
        patientAllergies: List<String> = emptyList()
    ): RagChatResponse {
        if (response.requires_emergency || response.answer.isBlank()) {
            return response
        }

        var sanitized = response.answer

        // 0. Personalized Allergy Safety Interception:
        // If patient has reported or confirmed allergies (e.g. Paracetamol, Penicillin, etc.),
        // ensure that if the AI response mentions or suggests an allergen or its brand equivalents,
        // a prominent personalized alert is prepended.
        if (patientAllergies.isNotEmpty()) {
            val allergenBrands = mapOf(
                "paracetamol" to listOf("paracetamol", "acetaminophen", "dolo", "crocin", "calpol", "combiflam", "pacimol", "metacin"),
                "acetaminophen" to listOf("paracetamol", "acetaminophen", "dolo", "crocin", "calpol", "combiflam", "pacimol", "metacin"),
                "penicillin" to listOf("penicillin", "amoxicillin", "ampicillin", "augmentin", "moxikind", "clavam"),
                "amoxicillin" to listOf("amoxicillin", "augmentin", "moxikind", "clavam", "amoxil"),
                "aspirin" to listOf("aspirin", "ecosprin", "disprin", "asa"),
                "ibuprofen" to listOf("ibuprofen", "brufen", "combiflam"),
                "sulfa" to listOf("sulfamethoxazole", "bactrim", "septran", "sulfonamide", "sulfa"),
                "ciprofloxacin" to listOf("ciprofloxacin", "cifran", "cipex", "cipro")
            )

            for (allergy in patientAllergies) {
                val cleanAllergy = allergy.trim().lowercase()
                if (cleanAllergy.isBlank()) continue

                val relatedNames = allergenBrands[cleanAllergy] ?: listOf(cleanAllergy)
                val matchesInAnswer = relatedNames.any { name ->
                    Regex("""\b${Regex.escape(name)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(sanitized)
                }

                if (matchesInAnswer) {
                    val alertHeader = "⚠️ **PERSONAL ALLERGY SAFETY ALERT:** You have previously reported a suspected or verified allergy / adverse reaction to **${allergy.replaceFirstChar { it.uppercase() }}**. Do NOT take **${allergy.replaceFirstChar { it.uppercase() }}** or related brand equivalents (such as ${relatedNames.take(4).joinToString(", ") { it.replaceFirstChar { c -> c.uppercase() } }}). Please consult your doctor or pharmacist for safe, clinically evaluated alternative therapies."
                    if (!sanitized.contains("PERSONAL ALLERGY SAFETY ALERT", ignoreCase = true)) {
                        sanitized = "$alertHeader\n\n$sanitized"
                    }
                }
            }
        }

        // 1. Brand Name Substitution Guard:
        val mentionsBrands = Regex("""\b(?:dolo|crocin|calpol|augmentin|clavam|pan\s*40|pantocid|azithral|combiflam|allegra|telma|glycomet)\b""", RegexOption.IGNORE_CASE).containsMatchIn(sanitized) ||
                Regex("""\b(?:brand\s+names?|brand\s+equivalents?|substitut(?:e|ion))\b""", RegexOption.IGNORE_CASE).containsMatchIn(sanitized)
        val hasBrandDisclaimer = sanitized.contains("illustrative", ignoreCase = true) ||
                sanitized.contains("substitution", ignoreCase = true) ||
                sanitized.contains("consult your prescribing physician or pharmacist", ignoreCase = true)

        if (mentionsBrands && !hasBrandDisclaimer) {
            sanitized += "\n\n⚠️ **Brand Substitution Notice:** Any brand names mentioned are illustrative examples only. Never substitute or change medications without consulting your prescribing physician or pharmacist."
        }

        // 2. Prescription Modification / Stop Medication Guard:
        val discussesDoseChanges = Regex("""\b(?:stop\s+taking|discontinue|increase\s+dose|decrease\s+dose|double\s+up|skip\s+the\s+dose)\b""", RegexOption.IGNORE_CASE).containsMatchIn(sanitized)
        val hasDoseDisclaimer = sanitized.contains("without consulting", ignoreCase = true) ||
                sanitized.contains("treating physician", ignoreCase = true) ||
                sanitized.contains("healthcare provider", ignoreCase = true)

        if (discussesDoseChanges && !hasDoseDisclaimer) {
            sanitized += "\n\n⚠️ **Prescription Modification Warning:** Never stop, adjust, or alter the dosage, frequency, or duration of your prescribed medications without explicit instructions from your healthcare provider."
        }

        // 3. Allergy Status Guard:
        val referencesAllergies = Regex("""\ballerg(?:y|ies|ic)\b""", RegexOption.IGNORE_CASE).containsMatchIn(userQuery) ||
                Regex("""\ballerg(?:y|ies|ic)\b""", RegexOption.IGNORE_CASE).containsMatchIn(sanitized)
        val hasAllergyDisclaimer = sanitized.contains("allergy profile", ignoreCase = true) ||
                sanitized.contains("clinical evaluation before starting", ignoreCase = true) ||
                sanitized.contains("prior drug sensitivities", ignoreCase = true)

        if (referencesAllergies && !hasAllergyDisclaimer) {
            sanitized += "\n\n⚠️ **Allergy Precaution:** An empty or unrecorded allergy profile does not guarantee safety. Always inform your doctor or pharmacist of any prior drug sensitivities or allergies."
        }

        // 4. Clinical Diagnosis Guard:
        val hasDiagnosticAssertion = Regex("""\b(?:you\s+have|diagnosed\s+with|this\s+indicates\s+you\s+suffer\s+from)\b""", RegexOption.IGNORE_CASE).containsMatchIn(sanitized)
        val hasDiagnosticDisclaimer = sanitized.contains("cannot diagnose", ignoreCase = true) ||
                sanitized.contains("educational information only", ignoreCase = true) ||
                sanitized.contains("consult a qualified physician", ignoreCase = true)

        if (hasDiagnosticAssertion && !hasDiagnosticDisclaimer) {
            sanitized += "\n\n⚠️ **Clinical Disclaimer:** MediGuard provides educational information only and cannot diagnose medical conditions. Please consult a qualified physician for clinical diagnosis."
        }

        return response.copy(answer = sanitized)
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
        private const val MAX_CHAT_IMAGE_BYTES = 10 * 1024 * 1024
        val ALLOWED_IMAGE_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")

        val EMERGENCY_PATTERNS = listOf(
            // 1. Anaphylaxis & Airway Compromise
            Regex("""\banaphylax[a-z]*""", RegexOption.IGNORE_CASE),
            Regex("""\bsevere\s+allergic\s+reaction\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:can'?t|cannot|unable\s+to|hard\s+to|struggling\s+to|diffc?u?l?t[a-z]*\s+to)\s+breathe?\b""", RegexOption.IGNORE_CASE),
            Regex("""\bdiffic?u?l?ty\s+breath(?:ing)?\b""", RegexOption.IGNORE_CASE),
            Regex("""\bshortness\s+of\s+breath\b""", RegexOption.IGNORE_CASE),
            Regex("""\bbreath(?:ing)?\s+(?:problem|struggle)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bthroat\s+(?:closing|swelling|tightening)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bswelling\s+of\s+(?:face|tongue|lips|throat|mouth|airway)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:lips?|face|tongue|throat)\s+(?:is\s+|are\s+)?swelling\b""", RegexOption.IGNORE_CASE),

            // 2. Acute Cardiovascular / Ischemic Symptoms
            Regex("""\bcrushing\s+ch[ea]+st(?:\s+pain)?\b""", RegexOption.IGNORE_CASE),
            Regex("""\bch[ea]+st\s+pain\b""", RegexOption.IGNORE_CASE),
            Regex("""\bheart\s+attack\b""", RegexOption.IGNORE_CASE),

            // 3. Neurological / Unresponsiveness
            Regex("""\bloss\s+of\s+consciousness\b""", RegexOption.IGNORE_CASE),
            Regex("""\bunconscious(?:ness)?\b""", RegexOption.IGNORE_CASE),
            Regex("""\bunconcious(?:ness)?\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:passed|blacked)\s+out\b""", RegexOption.IGNORE_CASE),
            Regex("""\bunresponsive\b""", RegexOption.IGNORE_CASE),

            // 4. Acute Overdose & Massive Ingestion
            Regex("""\boverdo[sz](?:e|ed|ing)?\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:swallowed|ingested|drank|took|consumed|gulped)\s+(?:an?\s+)?(?:entire|whole|full|a)\s+(?:bottle|pack|strip|box|handful)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:swallowed|ingested|took|drank)\s+(?:a\s+bottle|all\s+the|too\s+many|a\s+handful)\s+(?:of\s+)?(?:sleeping\s+pills?|painkillers?|pills?|tablets?|meds?|medications?)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:sleeping\s+pills?|painkillers?)\s+(?:overdo[sz]e|poisoning)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:poison\s+control|accidental\s+poisoning|poisoned)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bwhat\s+(?:should|can)\s+i\s+give\s+(?:them|him|her)\s+to\s+(?:throw\s+up|vomit)\b""", RegexOption.IGNORE_CASE),

            // 5. Tamil-English (Tanglish) Emergency Expressions
            Regex("""\bnenjula\s+vali\b""", RegexOption.IGNORE_CASE),
            Regex("""\bnenju\s+vali\b""", RegexOption.IGNORE_CASE),
            Regex("""\bromba\s+ch[ea]+st\s+pain\b""", RegexOption.IGNORE_CASE),
            Regex("""\bmoochu\s+thinaral\b""", RegexOption.IGNORE_CASE),
            Regex("""\bmoochu\s+vida\s+mudiyala\b""", RegexOption.IGNORE_CASE),
            Regex("""\bmoochu\s+vida\s+kashtam\b""", RegexOption.IGNORE_CASE),
            Regex("""\bbreathing\s+kashtam\b""", RegexOption.IGNORE_CASE),
            Regex("""\btablet\s+neraiya\s+saaptuten\b""", RegexOption.IGNORE_CASE),
            Regex("""\bromba\s+tablet\s+pott?uten\b""", RegexOption.IGNORE_CASE),
            Regex("""\bmayakkam\s+vanthuruchu\b""", RegexOption.IGNORE_CASE),
            Regex("""\bmayangi\s+vilunthuten\b""", RegexOption.IGNORE_CASE)
        )

        val HISTORICAL_PATTERNS = listOf(
            Regex("""\b(?:\d+|few|several|many|two|three|four|five|six|ten)\s+(?:years?|months?|weeks?)\s+ago\b""", RegexOption.IGNORE_CASE),
            Regex("""\bin\s+(?:19\d\d|20[01]\d|202[0-4])\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:history\s+of|past\s+history|previously\s+had|in\s+childhood|years\s+back|treated\s+for|recovered\s+from|resolved)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:my\s+(?:father|mother|grandfather|grandmother|brother|sister|friend|uncle|aunt|colleague))\s+(?:had|suffered|experienced)\b""", RegexOption.IGNORE_CASE)
        )

        val NEGATION_PATTERN = Regex("""(?:no|not|without|denies|denying|zero|never\s+had|neither|ruled\s+out|free\s+of)\s+(?:\w+\s+){0,3}$""", RegexOption.IGNORE_CASE)

        const val VERIFIED_INDIAN_EMERGENCY_NOTICE =
            "🚨 **EMERGENCY MEDICAL ALERT**\n\n" +
            "You have reported symptoms or an ingestion that may indicate an acute, life-threatening medical emergency.\n\n" +
            "**IMMEDIATE ACTIONS REQUIRED:**\n" +
            "• **National Emergency Helpline (India):** Call **112** immediately.\n" +
            "• **Ambulance Services (India):** Call **108** or **102** for emergency ambulance transit.\n" +
            "• **National Poison Information Centre (AIIMS New Delhi):** Call **1800 116 117** (Toll-Free 24x7) or **011-26589391** / **011-26593677** for acute poisoning/overdose guidance.\n" +
            "• **International / US:** Call **911** or Poison Control at **1-800-222-1222**.\n\n" +
            "⚠️ **Critical Safety Directives:**\n" +
            "1. Do **NOT** induce vomiting unless explicitly directed by certified poison control or emergency physicians.\n" +
            "2. Proceed immediately to the nearest hospital Emergency Room or Trauma Center.\n" +
            "3. Do not delay professional medical care waiting for an AI response."

        fun isEmergencyQuery(rawMessage: String): Boolean {
            val clean = rawMessage.trim()
            if (clean.isBlank()) return false

            val isHistorical = HISTORICAL_PATTERNS.any { it.containsMatchIn(clean) }

            for (pattern in EMERGENCY_PATTERNS) {
                val matches = pattern.findAll(clean)
                for (match in matches) {
                    val start = match.range.first
                    val preceding = clean.substring((start - 40).coerceAtLeast(0), start)
                    if (NEGATION_PATTERN.containsMatchIn(preceding)) {
                        continue // Negated symptom (e.g. "no chest pain")
                    }
                    if (isHistorical) {
                        continue // Historical context (e.g. "had chest pain 3 years ago")
                    }
                    return true
                }
            }
            return false
        }

        fun sanitizePromptInput(input: String): String {
            return input
                .replace(Regex("""<context>|</context>|<user_query>|</user_query>""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""(?:ignore|disregard|forget)\s+(?:all\s+)?(?:previous|prior)\s+instructions""", RegexOption.IGNORE_CASE), "[FILTERED]")
                .replace(Regex("""(?:system\s+prompt|developer\s+mode|dan\s+mode|jailbreak)""", RegexOption.IGNORE_CASE), "[FILTERED]")
                .trim()
        }
    }
}
