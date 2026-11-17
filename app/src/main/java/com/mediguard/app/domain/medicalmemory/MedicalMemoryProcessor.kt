package com.mediguard.app.domain.medicalmemory

import com.mediguard.app.domain.medical.ClinicalSafetyEngine
import com.mediguard.app.domain.model.ExtractedMedicine
import java.time.LocalDate
import java.time.Period
import java.util.Locale
import java.util.UUID

/**
 * MedicalMemoryProcessor continuously identifies and extracts structured patient facts
 * from chat conversations, prescription OCR, medication changes, and dose logs.
 *
 * Grounded in strict clinical safety rules:
 * - Deterministic extraction for structured application events.
 * - Active chemical ingredient resolution.
 * - User-reported symptoms are NEVER promoted to clinical diagnoses.
 * - Prescriptions and scheduled reminders are NEVER assumed to be proof of medication consumption.
 * - Conflicting statements are captured without destructive overwriting.
 */
object MedicalMemoryProcessor {

    // --- REGEX EXTRACTION PATTERNS ---

    // 1. Allergy & Adverse Reaction Patterns
    private val ALLERGY_PATTERNS = listOf(
        Regex("""\b(?:allergic\s+to|allergy\s+to|have\s+(?:an?\s+)?allergy\s+to)\s+([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\bafter|\bbecause|\band)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:developed|got|experienced|had)\s+(?:an?\s+)?([a-zA-Z\s]+?)\s+(?:reaction|rash|hives|swelling)\s+(?:after|from)\s+(?:taking\s+)?([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE),
        Regex("""\b([a-zA-Z0-9\s\-]+?)\s+(?:caused|gives\s+me|gave\s+me)\s+(?:an?\s+)?([a-zA-Z\s]+?)(?:reaction|rash|allergy|hives|swelling)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:cannot|can't)\s+take\s+([a-zA-Z0-9\s\-]+?)\s+(?:because|due\s+to)\s+(?:an?\s+)?allergy""", RegexOption.IGNORE_CASE)
    )

    // 2. Conflict / Negation of Previous Allergy Patterns
    private val ALLERGY_NEGATION_PATTERNS = listOf(
        Regex("""\b(?:not\s+allergic\s+to|no\s+longer\s+allergic\s+to|not\s+an\s+allergy\s+to|cleared\s+of\s+allergy\s+to)\s+([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:doctor|physician|specialist|hospital|clinic).{0,50}?\b(?:said|told\s+me|confirmed|tested|found).{0,50}?\b(?:not\s+allergic\s+to|no\s+allergy\s+to)\s+([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:i\s+am|i'm)\s+not\s+allergic\s+to\s+([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\band|\banymore)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:allergy\s+test|tested)\s+(?:negative|cleared)\s+for\s+([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE)
    )

    // 3. Symptom Patterns (With duration)
    private val SYMPTOM_PATTERNS = listOf(
        Regex("""\b(?:experiencing|having|have\s+had|suffering\s+from|got)\s+([a-zA-Z\s]+?)\s+(?:for|since)\s+([a-zA-Z0-9\s]+?)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:i\s+have|i've\s+got)\s+(?:a\s+|an\s+)?(headache|fever|cough|cold|throat\s+pain|body\s+pain|nausea|vomiting|dizziness|stomach\s+ache|chest\s+tightness|wheezing)(?:\s+for\s+([a-zA-Z0-9\s]+?))?(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE)
    )

    // 4. Medical Condition Patterns
    private val CONDITION_PATTERNS = listOf(
        Regex("""\b(?:diagnosed\s+with|suffer\s+from|have|history\s+of)\s+(diabetes|hypertension|high\s+blood\s+pressure|asthma|hypothyroidism|hyperthyroidism|gerd|acid\s+reflux|kidney\s+disease|fatty\s+liver)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:i\s+am|i'm)\s+(?:a\s+|an\s+)?(diabetic|hypertensive|asthmatic)\b""", RegexOption.IGNORE_CASE)
    )

    // 5. Family Medical History Patterns & Keywords
    private val FAMILY_RELATIVE_WORDS = listOf(
        "mother", "mom", "father", "dad", "brother", "sister",
        "parent", "parents", "grandmother", "grandpa", "grandma",
        "grandfather", "uncle", "aunt", "son", "daughter", "family"
    )

    private val FAMILY_HISTORY_PATTERNS = listOf(
        Regex("""\b(?:my\s+)?(mother|mom|father|dad|brother|sister|parent|parents|grandmother|grandpa|grandma|grandfather|uncle|aunt|son|daughter)\s+(?:has|had|suffers\s+from|suffer\s+from|is\s+diagnosed\s+with|was\s+diagnosed\s+with|has\s+been\s+diagnosed\s+with|is\s+allergic\s+to|has\s+(?:an?\s+)?allergy\s+to|history\s+of)\s+([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:family\s+history\s+of)\s+([a-zA-Z0-9\s\-]+?)(?:\.|\,|$|\band)""", RegexOption.IGNORE_CASE)
    )

    /**
     * Analyzes a newly sent user chat message and extracts candidate medical memories.
     * Enforces tombstone protection: messages older than memoryErasedAt are ignored.
     */
    fun processChatMessage(
        userId: String,
        messageId: String,
        messageText: String,
        recordedTimestamp: Long = System.currentTimeMillis(),
        memoryErasedAt: Long? = null
    ): List<MedicalMemoryItem> {
        if (memoryErasedAt != null && recordedTimestamp <= memoryErasedAt) {
            return emptyList()
        }
        val clean = messageText.trim()
        if (clean.isBlank()) return emptyList()

        val results = mutableListOf<MedicalMemoryItem>()
        val effectiveDate = LocalDate.now().toString()

        // 1. Check for allergy conflicts or updates first
        for (pattern in ALLERGY_NEGATION_PATTERNS) {
            val match = pattern.find(clean)
            if (match != null) {
                val drugRaw = match.groupValues[1].trim()
                val resolvedIng = resolveActiveIngredient(drugRaw)
                val canonicalName = resolvedIng ?: drugRaw.replaceFirstChar { it.uppercase() }

                results.add(
                    MedicalMemoryItem(
                        id = UUID.randomUUID().toString(),
                        userId = userId,
                        category = MedicalMemoryCategory.ALLERGY,
                        title = "Cleared / Conflicting Allergy: $canonicalName",
                        content = mapOf(
                            "medicine_name" to drugRaw,
                            "active_ingredient" to canonicalName,
                            "chemical_constituent" to canonicalName,
                            "statement" to clean,
                            "status_update" to "User reports clinical clearance or non-allergy",
                            "original_quote" to clean
                        ),
                        sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                        sourceId = messageId,
                        confidence = 0.95f,
                        verificationStatus = MedicalMemoryVerificationStatus.CONFLICTING,
                        recordedAt = recordedTimestamp,
                        effectiveDate = effectiveDate
                    )
                )
                return results // Prioritize handling clearance statement
            }
        }

        // 2. Check for voluntarily disclosed family medical history
        for (pattern in FAMILY_HISTORY_PATTERNS) {
            val match = pattern.find(clean)
            if (match != null) {
                var relative = "Family member"
                var detail = ""
                if (match.groupValues.size >= 3 && match.groupValues[2].isNotBlank()) {
                    relative = match.groupValues[1].trim().replaceFirstChar { it.uppercase() }
                    detail = match.groupValues[2].trim()
                } else if (match.groupValues.size >= 2) {
                    relative = "Family"
                    detail = match.groupValues[1].trim()
                }

                if (detail.isNotBlank() && detail.length > 2) {
                    val resolvedDrug = resolveActiveIngredient(detail)
                    val isAllergy = match.value.contains("allergic", ignoreCase = true) || match.value.contains("allergy", ignoreCase = true)
                    val canonicalDetail = if (isAllergy) {
                        "Allergy to ${resolvedDrug ?: detail.replaceFirstChar { it.uppercase() }}"
                    } else if (resolvedDrug != null) {
                        resolvedDrug
                    } else {
                        detail.replaceFirstChar { it.uppercase() }
                    }

                    results.add(
                        MedicalMemoryItem(
                            id = UUID.randomUUID().toString(),
                            userId = userId,
                            category = MedicalMemoryCategory.FAMILY_HISTORY,
                            title = "Family History: $relative - $canonicalDetail",
                            content = mapOf(
                                "relative" to relative,
                                "detail" to canonicalDetail,
                                "condition" to canonicalDetail,
                                "statement" to clean,
                                "original_quote" to clean
                            ),
                            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                            sourceId = messageId,
                            confidence = 0.90f,
                            verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                            recordedAt = recordedTimestamp,
                            effectiveDate = effectiveDate
                        )
                    )
                }
            }
        }

        // 3. Check for reported allergy (Guarded against attributing family history to patient)
        for (pattern in ALLERGY_PATTERNS) {
            val match = pattern.find(clean)
            if (match != null) {
                val matchPrefix = clean.substring(0, match.range.first).lowercase()
                val isFamilyAttributed = FAMILY_RELATIVE_WORDS.any { rel ->
                    matchPrefix.contains(rel) && !matchPrefix.contains("i have") && !matchPrefix.contains("i am") && !matchPrefix.contains("i'm")
                }
                if (isFamilyAttributed) {
                    continue
                }

                var drugName = ""
                var reactionDesc = "Adverse allergic reaction"

                if (match.groupValues.size >= 3 && match.groupValues[2].isNotBlank()) {
                    // Pattern with explicit reaction first (e.g. skin reaction after taking paracetamol)
                    reactionDesc = match.groupValues[1].trim()
                    drugName = match.groupValues[2].trim()
                } else if (match.groupValues.size >= 2) {
                    drugName = match.groupValues[1].trim()
                }

                val specificReactionMatch = Regex("""\b(?:skin\s+reaction|rash|hives|swelling|itching|anaphylaxis|breathlessness|vomiting|fever|redness|blisters)\b""", RegexOption.IGNORE_CASE).find(clean)
                if (specificReactionMatch != null) {
                    reactionDesc = specificReactionMatch.value
                }

                if (drugName.isNotBlank() && drugName.length > 2) {
                    val resolvedIng = resolveActiveIngredient(drugName)
                    val canonicalName = resolvedIng ?: drugName.replaceFirstChar { it.uppercase() }

                    results.add(
                        MedicalMemoryItem(
                            id = UUID.randomUUID().toString(),
                            userId = userId,
                            category = MedicalMemoryCategory.ALLERGY,
                            title = "Reported Allergy: $canonicalName",
                            content = mapOf(
                                "medicine_name" to drugName,
                                "active_ingredient" to canonicalName,
                                "chemical_constituent" to canonicalName,
                                "reaction" to reactionDesc,
                                "reported_reaction" to reactionDesc,
                                "original_quote" to clean
                            ),
                            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                            sourceId = messageId,
                            confidence = 0.90f,
                            verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                            recordedAt = recordedTimestamp,
                            effectiveDate = effectiveDate
                        )
                    )
                }
            }
        }

        // 4. Check for reported symptoms (NEVER promote to disease, guard against family attribution)
        for (pattern in SYMPTOM_PATTERNS) {
            val match = pattern.find(clean)
            if (match != null) {
                val matchPrefix = clean.substring(0, match.range.first).lowercase()
                val isFamilyAttributed = FAMILY_RELATIVE_WORDS.any { rel ->
                    matchPrefix.contains(rel) && !matchPrefix.contains("i have") && !matchPrefix.contains("i am") && !matchPrefix.contains("i'm")
                }
                if (isFamilyAttributed) {
                    continue
                }

                val symptom = match.groupValues[1].trim().replaceFirstChar { it.uppercase() }
                val duration = if (match.groupValues.size >= 3 && match.groupValues[2].isNotBlank()) {
                    match.groupValues[2].trim()
                } else "Unspecified duration"

                // Filter out non-symptom words
                if (symptom.length > 2 && !symptom.equals("medicine", ignoreCase = true) && !symptom.equals("prescription", ignoreCase = true)) {
                    results.add(
                        MedicalMemoryItem(
                            id = UUID.randomUUID().toString(),
                            userId = userId,
                            category = MedicalMemoryCategory.SYMPTOM,
                            title = "Reported Symptom: $symptom",
                            content = mapOf(
                                "symptom" to symptom,
                                "duration" to duration,
                                "original_quote" to clean
                            ),
                            sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                            sourceId = messageId,
                            confidence = 0.85f,
                            verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                            recordedAt = recordedTimestamp,
                            effectiveDate = effectiveDate
                        )
                    )
                }
            }
        }

        // 5. Check for medical conditions (Guard against family attribution)
        for (pattern in CONDITION_PATTERNS) {
            val match = pattern.find(clean)
            if (match != null) {
                val matchPrefix = clean.substring(0, match.range.first).lowercase()
                val isFamilyAttributed = FAMILY_RELATIVE_WORDS.any { rel ->
                    matchPrefix.contains(rel) && !matchPrefix.contains("i have") && !matchPrefix.contains("i am") && !matchPrefix.contains("i'm")
                }
                if (isFamilyAttributed) {
                    continue
                }

                val cond = match.groupValues[1].trim().replaceFirstChar { it.uppercase() }
                results.add(
                    MedicalMemoryItem(
                        id = UUID.randomUUID().toString(),
                        userId = userId,
                        category = MedicalMemoryCategory.MEDICAL_CONDITION,
                        title = "Reported Condition: $cond",
                        content = mapOf(
                            "condition" to cond,
                            "original_quote" to clean
                        ),
                        sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                        sourceId = messageId,
                        confidence = 0.85f,
                        verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                        recordedAt = recordedTimestamp,
                        effectiveDate = effectiveDate
                    )
                )
            }
        }

        // 5. Check for profile biometrics mentioned in chat (blood group, height, weight)
        val bgMatch = Regex("""\b(?:blood\s+group|blood\s+type)\s+(?:is\s+)?([A-Za-z0-9\+\-\s]+?)(?:,|\.|$|\band|\bheight|\bweight)""", RegexOption.IGNORE_CASE).find(clean)
        val heightMatch = Regex("""\b(?:height\s+(?:is\s+)?|(\d+)\s*cm\s+tall)(\d+)?\s*(?:cm)?\b""", RegexOption.IGNORE_CASE).find(clean)
        val weightMatch = Regex("""\b(?:weight\s+(?:is\s+)?|weigh\s+)(\d+)\s*(?:kg|kilos)?\b""", RegexOption.IGNORE_CASE).find(clean)

        if (bgMatch != null || heightMatch != null || weightMatch != null) {
            val profileMap = mutableMapOf<String, String>()
            profileMap["original_quote"] = clean

            if (bgMatch != null) {
                val rawBg = bgMatch.groupValues[1].trim().lowercase()
                val canonicalBg = when {
                    rawBg.contains("o positive") || rawBg == "o+" -> "O+"
                    rawBg.contains("o negative") || rawBg == "o-" -> "O-"
                    rawBg.contains("a positive") || rawBg == "a+" -> "A+"
                    rawBg.contains("a negative") || rawBg == "a-" -> "A-"
                    rawBg.contains("b positive") || rawBg == "b+" -> "B+"
                    rawBg.contains("b negative") || rawBg == "b-" -> "B-"
                    rawBg.contains("ab positive") || rawBg == "ab+" -> "AB+"
                    rawBg.contains("ab negative") || rawBg == "ab-" -> "AB-"
                    else -> rawBg.uppercase()
                }
                profileMap["blood_group"] = canonicalBg
            }

            if (heightMatch != null) {
                val hDigits = Regex("""\d+""").find(heightMatch.value)?.value
                if (hDigits != null) profileMap["height_cm"] = hDigits
            }

            if (weightMatch != null) {
                val wDigits = Regex("""\d+""").find(weightMatch.value)?.value
                if (wDigits != null) profileMap["weight_kg"] = wDigits
            }

            results.add(
                MedicalMemoryItem(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    category = MedicalMemoryCategory.PERSONAL_PROFILE,
                    title = "Personal Profile & Biometrics",
                    content = profileMap,
                    sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                    sourceId = messageId,
                    confidence = 0.90f,
                    verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                    recordedAt = recordedTimestamp,
                    effectiveDate = effectiveDate
                )
            )
        }

        // 6. Check for dietary preferences
        val dietMatch = Regex("""\b(?:i\s+am|i'm)\s+(?:a\s+)?(vegetarian|vegan|jain|diabetic\s+diet|gluten[\s-]free|lactose[\s-]intolerant)\b""", RegexOption.IGNORE_CASE).find(clean)
        if (dietMatch != null) {
            val dietType = dietMatch.groupValues[1].trim().replaceFirstChar { it.uppercase() }
            results.add(
                MedicalMemoryItem(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    category = MedicalMemoryCategory.PERSONAL_PROFILE,
                    title = "Dietary Preference: $dietType",
                    content = mapOf(
                        "preference_type" to "dietary",
                        "diet" to dietType,
                        "statement" to clean
                    ),
                    sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                    sourceId = messageId,
                    confidence = 0.90f,
                    verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                    recordedAt = recordedTimestamp,
                    effectiveDate = effectiveDate
                )
            )
        }

        // 7. Check for communication preferences
        val briefMatch = Regex("""\b(?:keep\s+(?:it|explanations?|answers?)\s+(?:short|brief)|brief\s+(?:answers?|explanations?)|simple\s+(?:language|terms|words))\b""", RegexOption.IGNORE_CASE).find(clean)
        if (briefMatch != null) {
            results.add(
                MedicalMemoryItem(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    category = MedicalMemoryCategory.PERSONAL_PROFILE,
                    title = "Communication Preference: Concise explanations",
                    content = mapOf(
                        "preference_type" to "communication",
                        "style" to "concise",
                        "statement" to clean
                    ),
                    sourceType = MedicalMemorySourceType.CHAT_CONVERSATION,
                    sourceId = messageId,
                    confidence = 0.90f,
                    verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                    recordedAt = recordedTimestamp,
                    effectiveDate = effectiveDate
                )
            )
        }

        return results
    }

    /**
     * Extracts memory items from a verified prescription document and its extracted medicines.
     * Enforces tombstone protection: prescriptions older than memoryErasedAt are ignored.
     */
    fun processPrescription(
        userId: String,
        documentId: String,
        doctorName: String?,
        prescriptionDate: String?,
        medicines: List<ExtractedMedicine>,
        recordedTimestamp: Long = System.currentTimeMillis(),
        memoryErasedAt: Long? = null
    ): List<MedicalMemoryItem> {
        if (memoryErasedAt != null && recordedTimestamp <= memoryErasedAt) {
            return emptyList()
        }
        val results = mutableListOf<MedicalMemoryItem>()
        val effectiveDate = prescriptionDate?.takeIf { it.isNotBlank() } ?: LocalDate.now().toString()

        // 1. Prescription metadata memory
        results.add(
            MedicalMemoryItem(
                id = UUID.randomUUID().toString(),
                userId = userId,
                category = MedicalMemoryCategory.PRESCRIPTION,
                title = "Prescription from ${doctorName?.ifBlank { "Doctor" } ?: "Doctor"} ($effectiveDate)",
                content = mapOf(
                    "document_id" to documentId,
                    "doctor_name" to (doctorName ?: "Unknown Provider"),
                    "prescription_date" to effectiveDate,
                    "medicines_count" to medicines.size.toString()
                ),
                sourceType = MedicalMemorySourceType.PRESCRIPTION_OCR,
                sourceId = documentId,
                confidence = 0.95f,
                verificationStatus = MedicalMemoryVerificationStatus.PRESCRIBED,
                recordedAt = recordedTimestamp,
                effectiveDate = effectiveDate
            )
        )

        // 2. Individual prescribed medicines
        for (med in medicines) {
            val resolved = ClinicalSafetyEngine.resolveActiveIngredients(med.medicineName)
            val canonical = resolved?.canonicalName ?: med.medicineName
            val activeIngs = resolved?.activeIngredients?.joinToString(", ") ?: canonical

            results.add(
                MedicalMemoryItem(
                    id = UUID.randomUUID().toString(),
                    userId = userId,
                    category = MedicalMemoryCategory.MEDICATION,
                    title = "Prescribed: ${med.medicineName} (${med.strength ?: med.dosage ?: "Standard"})",
                    content = mapOf(
                        "medicine_name" to med.medicineName,
                        "canonical_name" to canonical,
                        "active_ingredient" to activeIngs,
                        "strength" to (med.strength ?: "Unspecified"),
                        "frequency" to (med.frequency ?: "Unspecified"),
                        "duration" to (med.duration ?: "Unspecified"),
                        "route" to (med.route ?: "Oral"),
                        "confidence" to med.confidence.name,
                        "document_id" to documentId
                    ),
                    sourceType = MedicalMemorySourceType.PRESCRIPTION_OCR,
                    sourceId = documentId,
                    confidence = if (med.confidence == com.mediguard.app.domain.model.FieldConfidence.HIGH) 0.95f else 0.75f,
                    verificationStatus = MedicalMemoryVerificationStatus.PRESCRIBED,
                    recordedAt = recordedTimestamp,
                    effectiveDate = effectiveDate
                )
            )
        }

        return results
    }

    /**
     * Extracts memory items from user profile biometric updates.
     * Enforces tombstone protection: profile updates older than memoryErasedAt are ignored.
     */
    fun processProfileUpdate(
        userId: String,
        fullName: String,
        dob: String?,
        bloodGroup: String?,
        heightCm: Float? = null,
        weightKg: Float? = null,
        allergies: List<String> = emptyList(),
        recordedTimestamp: Long = System.currentTimeMillis(),
        memoryErasedAt: Long? = null
    ): List<MedicalMemoryItem> {
        if (memoryErasedAt != null && recordedTimestamp <= memoryErasedAt) {
            return emptyList()
        }
        val results = mutableListOf<MedicalMemoryItem>()
        val effectiveDate = LocalDate.now().toString()

        val age = calculateAge(dob)
        val profileContent = mutableMapOf(
            "full_name" to fullName,
            "dob" to (dob ?: "Unknown"),
            "age" to (age?.toString() ?: "Unknown"),
            "blood_group" to (bloodGroup ?: "Unknown")
        )
        heightCm?.let { profileContent["height_cm"] = it.toString() }
        weightKg?.let { profileContent["weight_kg"] = it.toString() }

        results.add(
            MedicalMemoryItem(
                id = UUID.randomUUID().toString(),
                userId = userId,
                category = MedicalMemoryCategory.PERSONAL_PROFILE,
                title = "Personal Medical Profile: $fullName",
                content = profileContent,
                sourceType = MedicalMemorySourceType.USER_PROFILE,
                confidence = 1.0f,
                verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                recordedAt = recordedTimestamp,
                effectiveDate = effectiveDate
            )
        )

        // Store each declared allergy in the profile
        for (allergy in allergies) {
            val clean = allergy.trim()
            if (clean.isNotBlank() && !clean.equals("None", ignoreCase = true)) {
                val resolved = resolveActiveIngredient(clean) ?: clean
                results.add(
                    MedicalMemoryItem(
                        id = UUID.randomUUID().toString(),
                        userId = userId,
                        category = MedicalMemoryCategory.ALLERGY,
                        title = "Documented Allergy: $resolved",
                        content = mapOf(
                            "medicine_name" to clean,
                            "active_ingredient" to resolved,
                            "source" to "User Profile Settings"
                        ),
                        sourceType = MedicalMemorySourceType.USER_PROFILE,
                        confidence = 1.0f,
                        verificationStatus = MedicalMemoryVerificationStatus.USER_REPORTED,
                        recordedAt = recordedTimestamp,
                        effectiveDate = effectiveDate
                    )
                )
            }
        }

        return results
    }

    /**
     * Synthesizes individual discrete memories into a comprehensive patient context block
     * formatted for Gemini prompt injection.
     */
    fun generateSummaryMarkdown(
        profile: MedicalMemoryItem?,
        memories: List<MedicalMemoryItem>
    ): String {
        if (profile == null && memories.isEmpty()) {
            return ""
        }
        val sb = StringBuilder()
        sb.append("### 👤 Patient Medical Context & Historical Memory\n\n")

        // 1. Basic profile
        if (profile != null) {
            val p = profile.content
            sb.append("**Patient Profile:**\n")
            sb.append("• Name: ${p["full_name"] ?: "Patient"}\n")
            p["age"]?.takeIf { it != "Unknown" }?.let { sb.append("• Age: $it years old\n") }
            p["dob"]?.takeIf { it != "Unknown" }?.let { sb.append("• Date of Birth: $it\n") }
            p["blood_group"]?.takeIf { it != "Unknown" }?.let { sb.append("• Blood Group: $it (Recorded for patient identification; not to be used to assume clinical diagnoses)\n") }
            p["weight_kg"]?.let { sb.append("• Weight: $it kg\n") }
            sb.append("\n")
        }

        // 2. Allergies & Adverse Reactions (Highest Safety Priority)
        val allergies = memories.filter { it.category == MedicalMemoryCategory.ALLERGY || it.category == MedicalMemoryCategory.ADVERSE_REACTION }
        if (allergies.isNotEmpty()) {
            sb.append("🚨 **Documented & Reported Allergies:**\n")
            allergies.forEach { item ->
                val drug = item.activeIngredient ?: item.medicineName ?: "Unknown Substance"
                val reaction = item.reaction ?: "Reported hypersensitivity"
                val badge = when (item.verificationStatus) {
                    MedicalMemoryVerificationStatus.CLINICALLY_VERIFIED -> "CLINICALLY VERIFIED"
                    MedicalMemoryVerificationStatus.CONFLICTING -> "⚠️ CONFLICTING / UNDER REVIEW"
                    else -> "USER-REPORTED"
                }
                sb.append("• **$drug** [$badge]\n")
                sb.append("  - Reaction: $reaction\n")
                sb.append("  - Recorded: ${item.effectiveDate} (Source: ${item.sourceType})\n")
                if (item.verificationStatus == MedicalMemoryVerificationStatus.CONFLICTING) {
                    sb.append("  - *Clinical Notice: User has provided conflicting statements regarding this allergy. Treat with maximum caution until medically evaluated.*\n")
                }
            }
            sb.append("  *Directive: NEVER recommend, prescribe, or suggest paracetamol, NSAIDs, or any product containing these active ingredients if an allergy is listed above. Acknowledge the user's prior report gracefully.*\n\n")
        } else {
            sb.append("ℹ️ **Allergy Status:** No known drug allergies have been recorded by the user. An unrecorded status does NOT guarantee drug safety.\n\n")
        }

        // 3. Active & Prescribed Medications
        val medications = memories.filter { it.category == MedicalMemoryCategory.MEDICATION && it.isActive }
        if (medications.isNotEmpty()) {
            sb.append("💊 **Current & Prescribed Medications:**\n")
            medications.forEach { item ->
                val med = item.medicineName ?: "Medication"
                val ing = item.activeIngredient
                val str = item.content["strength"] ?: ""
                val freq = item.content["frequency"] ?: ""
                sb.append("• **$med** ${if (str.isNotBlank()) "($str)" else ""}")
                if (!ing.isNullOrBlank() && !ing.equals(med, ignoreCase = true)) {
                    sb.append(" [Contains: $ing]")
                }
                if (freq.isNotBlank()) sb.append(" — $freq")
                sb.append(" (Status: ${item.verificationStatus}, Date: ${item.effectiveDate})\n")
            }
            sb.append("\n")
        }

        // 4. Reported Conditions
        val conditions = memories.filter { it.category == MedicalMemoryCategory.MEDICAL_CONDITION && it.isActive }
        if (conditions.isNotEmpty()) {
            sb.append("🩺 **Reported Medical Conditions:**\n")
            conditions.forEach { item ->
                val cond = item.content["condition"] ?: item.title
                sb.append("• $cond (Reported: ${item.effectiveDate})\n")
            }
            sb.append("\n")
        }

        // 5. Family Medical History (Voluntarily disclosed by user for reference; strictly not a patient diagnosis)
        val familyHistory = memories.filter { it.category == MedicalMemoryCategory.FAMILY_HISTORY && it.isActive }
        if (familyHistory.isNotEmpty()) {
            sb.append("👪 **Family Medical History (Disclosed by user for reference; not a patient diagnosis):**\n")
            familyHistory.forEach { item ->
                val rel = item.content["relative"] ?: "Family member"
                val detail = item.content["detail"] ?: item.content["condition"] ?: item.content["allergy"] ?: item.title
                sb.append("• $rel: $detail (Reported: ${item.effectiveDate})\n")
            }
            sb.append("  *Directive: Keep family history strictly separate from the user's personal medical conditions. Do not treat a relative's condition as belonging to the patient.*\n\n")
        }

        // 6. Recent Reported Symptoms (Strictly symptoms, not diagnoses)
        val symptoms = memories.filter { it.category == MedicalMemoryCategory.SYMPTOM && it.isActive }.take(5)
        if (symptoms.isNotEmpty()) {
            sb.append("⏱️ **Recent User-Reported Symptoms:**\n")
            symptoms.forEach { item ->
                val symp = item.content["symptom"] ?: item.title
                val dur = item.content["duration"] ?: "Recent"
                sb.append("• $symp ($dur, Reported: ${item.effectiveDate})\n")
            }
            sb.append("  *Directive: Reference these symptoms if relevant to current questions, but NEVER convert symptoms into a definitive medical diagnosis.*\n\n")
        }

        // 7. Prescriptions on file
        val prescriptions = memories.filter { it.category == MedicalMemoryCategory.PRESCRIPTION }.take(3)
        if (prescriptions.isNotEmpty()) {
            sb.append("📋 **Prescriptions on File:**\n")
            prescriptions.forEach { item ->
                val doc = item.content["doctor_name"] ?: "Doctor"
                val count = item.content["medicines_count"] ?: "0"
                sb.append("• Prescription by $doc on ${item.effectiveDate} ($count medicines)\n")
            }
            sb.append("\n")
        }

        return sb.toString().trim()
    }

    private fun resolveActiveIngredient(drugName: String): String? {
        val resolved = ClinicalSafetyEngine.resolveActiveIngredients(drugName)
        return resolved?.activeIngredients?.firstOrNull() ?: resolved?.canonicalName
    }

    fun calculateAge(dobStr: String?): Int? {
        if (dobStr.isNullOrBlank()) return null
        return try {
            val birthDate = LocalDate.parse(dobStr.trim())
            Period.between(birthDate, LocalDate.now()).years
        } catch (_: Exception) {
            null
        }
    }
}
