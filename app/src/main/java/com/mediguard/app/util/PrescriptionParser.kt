package com.mediguard.app.util

import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.model.FieldConfidence
import com.mediguard.app.domain.model.PrescriptionSummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

object PrescriptionParser {

    private val STRENGTH_REGEX = Regex(
        """\b(\d+(?:\.\d+)?)\s*(mg|mcg|g|gm|ml|iu|IU|%|units|mEq)\b""",
        RegexOption.IGNORE_CASE
    )

    private val DOSE_REGEX = Regex(
        """\b(\d+(?:\.\d+)?|half|one|two|three)\s*(tablets?|tabs?|capsules?|caps?|puffs?|drops?|spoons?|tsp|tbsp|ml|pills?)\b""",
        RegexOption.IGNORE_CASE
    )

    private val DURATION_REGEX = Regex(
        """(?:\bfor\s*|\bx\s*)?(\d+)\s*(days?|d|weeks?|wks?|w|months?|mos?|m)\b""",
        RegexOption.IGNORE_CASE
    )

    private val NUMERIC_FREQUENCY_REGEX = Regex(
        """\b([012])-([012])-([012])\b"""
    )

    private val COMMON_DRUG_PREFIXES = listOf(
        "tab.", "tab", "tablet", "cap.", "cap", "capsule",
        "syr.", "syr", "syrup", "inj.", "inj", "injection",
        "oint.", "oint", "ointment", "drops", "inhaler",
        "susp.", "susp", "suspension", "cream", "gel"
    )

    private val EXCLUDED_LINE_KEYWORDS = listOf(
        "address", "phone", "tel", "clinic", "hospital", "dr.", "doctor",
        "signature", "reg no", "patient", "name:", "age:", "gender:", "sex:",
        "diagnosis", "bp:", "blood pressure", "investigation", "weight:", "wt:",
        "follow up", "next visit", "page ", "date:"
    )

    fun parsePrescriptionText(rawText: String): PrescriptionSummary {
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var doctorOrClinic: String? = null
        var patientName: String? = null
        var prescriptionDateStr: String? = null
        var prescriptionDateMs: Long? = null

        val extractedMedicines = mutableListOf<ExtractedMedicine>()
        val warnings = mutableListOf<String>()

        // 1. Metadata extraction
        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT)

            if (doctorOrClinic == null) {
                if (lower.startsWith("dr.") || lower.startsWith("dr ") || lower.contains("clinic") || lower.contains("hospital")) {
                    doctorOrClinic = line.removePrefix("Rx:").removePrefix("RX:").trim()
                }
            }

            if (patientName == null) {
                val ptMatch = Regex("""(?:patient(?:\s*name)?|pt(?:\s*name)?|name)\s*[:\-]\s*([A-Za-z\s\.]+)(?:,|\n|$)""", RegexOption.IGNORE_CASE).find(line)
                if (ptMatch != null) {
                    val nameFound = ptMatch.groupValues[1].trim()
                    if (nameFound.length in 2..40 && !nameFound.equals("null", ignoreCase = true)) {
                        patientName = nameFound
                    }
                }
            }

            if (prescriptionDateStr == null) {
                val dateMatch = Regex("""(?:date\s*[:\-]\s*)?(\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4})""", RegexOption.IGNORE_CASE).find(line)
                if (dateMatch != null) {
                    val candidateDate = dateMatch.groupValues[1]
                    val parsedMs = parseDateStringToMs(candidateDate)
                    if (parsedMs != null) {
                        prescriptionDateStr = candidateDate
                        prescriptionDateMs = parsedMs
                    }
                }
            }
        }

        // 2. Identify and parse medicine lines
        for (line in lines) {
            if (isAdministrativeLine(line)) {
                continue
            }

            if (mightBeMedicineLine(line)) {
                val med = parseSingleMedicineLine(line, prescriptionDateMs)
                if (med != null) {
                    extractedMedicines.add(med)
                }
            }
        }

        if (extractedMedicines.isEmpty()) {
            warnings.add("No explicit medicines could be automatically structured. Please review the OCR text or add medicines manually.")
        } else {
            val unconfirmedCount = extractedMedicines.count { it.needsConfirmation }
            if (unconfirmedCount > 0) {
                warnings.add("$unconfirmedCount medicine(s) require manual verification of name, dosage, or frequency.")
            }
        }

        return PrescriptionSummary(
            doctorOrClinic = doctorOrClinic,
            patientName = patientName,
            prescriptionDate = prescriptionDateStr,
            prescriptionDateMs = prescriptionDateMs,
            rawOcrText = rawText,
            medicines = extractedMedicines,
            warnings = warnings
        )
    }

    private fun isAdministrativeLine(line: String): Boolean {
        val lower = line.lowercase(Locale.ROOT).trim()
        // If line is just a page separator or Rx symbol
        if (line.startsWith("---") && line.endsWith("---")) return true
        if (Regex("""^(rx|r/x|r\.x\.)[:\s]*$""", RegexOption.IGNORE_CASE).matches(lower)) return true

        // If line matches excluded keywords without drug hints
        for (kw in EXCLUDED_LINE_KEYWORDS) {
            if (lower.startsWith(kw) && !containsMedicineKeywords(lower)) {
                return true
            }
        }
        return false
    }

    private fun containsMedicineKeywords(lower: String): Boolean {
        return COMMON_DRUG_PREFIXES.any { lower.contains(it) } ||
                STRENGTH_REGEX.containsMatchIn(lower)
    }

    private fun mightBeMedicineLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.length < 3) return false

        val lower = trimmed.lowercase(Locale.ROOT)

        // Check if starts with list index: "1.", "1)", "1 -", etc.
        val hasListPrefix = Regex("""^\d+[\.\)\-]\s+""").containsMatchIn(trimmed)
        val hasCommonPrefix = COMMON_DRUG_PREFIXES.any { lower.startsWith("$it ") || lower.startsWith("$it.") }
        val hasStrength = STRENGTH_REGEX.containsMatchIn(trimmed)
        val hasFrequency = NUMERIC_FREQUENCY_REGEX.containsMatchIn(trimmed) ||
                Regex("""\b(od|bd|bid|tds|tid|qid|hs|sos|daily|once daily|twice daily)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)

        return hasListPrefix || hasCommonPrefix || hasStrength || hasFrequency
    }

    fun parseSingleMedicineLine(line: String, defaultStartDateMs: Long?): ExtractedMedicine? {
        val cleanedLine = line.replace(Regex("""^\d+[\.\)\-]\s*"""), "").trim()
        if (cleanedLine.isBlank()) return null

        var workingText = cleanedLine

        // Extract Strength (e.g. 500mg, 650 mg)
        var strength: String? = null
        val strengthMatch = STRENGTH_REGEX.find(workingText)
        if (strengthMatch != null) {
            val amount = strengthMatch.groupValues[1]
            val unit = strengthMatch.groupValues[2]
            strength = "$amount $unit"
        }

        // Extract Dosage (e.g. 1 tablet, 2 capsules, 5 ml)
        var dosage: String? = null
        var dosageUnit: String? = null
        val doseMatch = DOSE_REGEX.find(workingText)
        if (doseMatch != null) {
            val doseAmount = doseMatch.groupValues[1]
            val unit = normalizeDoseUnit(doseMatch.groupValues[2])
            dosage = "$doseAmount $unit"
            dosageUnit = unit
        }

        // Extract Route
        var route: String? = null
        val routeMatch = Regex("""\b(oral|po|sublingual|topical|intravenous|iv|intramuscular|im|inhalation|nasal|ophthalmic|rectal)\b""", RegexOption.IGNORE_CASE).find(workingText)
        if (routeMatch != null) {
            route = routeMatch.groupValues[1].replaceFirstChar { it.uppercase() }
        }

        // Extract Frequency (never infer!)
        var frequency: String? = null
        val numFreqMatch = NUMERIC_FREQUENCY_REGEX.find(workingText)
        if (numFreqMatch != null) {
            val pattern = numFreqMatch.value
            val desc = when (pattern) {
                "1-0-0" -> "Once daily (Morning)"
                "0-1-0" -> "Once daily (Afternoon)"
                "0-0-1" -> "Once daily (Night)"
                "1-0-1" -> "Twice daily (Morning, Night)"
                "1-1-0" -> "Twice daily (Morning, Afternoon)"
                "1-1-1" -> "Three times daily (Morning, Afternoon, Night)"
                "0-1-1" -> "Twice daily (Afternoon, Night)"
                else -> pattern
            }
            frequency = "$pattern • $desc"
        } else {
            val freqMatch = Regex(
                """\b(once daily|twice daily|thrice daily|once a day|twice a day|thrice a day|every\s*\d+\s*hours?|bid|bd|tid|tds|qid|qds|od|qd|hs|bt|sos|prn|as needed)\b""",
                RegexOption.IGNORE_CASE
            ).find(workingText)

            if (freqMatch != null) {
                frequency = normalizeFrequency(freqMatch.value)
            }
        }

        // Extract Duration
        var duration: String? = null
        var durationDays: Int? = null
        val durationMatch = DURATION_REGEX.find(workingText)
        if (durationMatch != null) {
            val amount = durationMatch.groupValues[1].toIntOrNull() ?: 1
            val unitRaw = durationMatch.groupValues[2].lowercase(Locale.ROOT)
            when {
                unitRaw.startsWith("d") -> {
                    duration = "$amount ${if (amount == 1) "day" else "days"}"
                    durationDays = amount
                }
                unitRaw.startsWith("w") -> {
                    duration = "$amount ${if (amount == 1) "week" else "weeks"}"
                    durationDays = amount * 7
                }
                unitRaw.startsWith("m") -> {
                    duration = "$amount ${if (amount == 1) "month" else "months"}"
                    durationDays = amount * 30
                }
            }
        }

        // Extract Meal Instructions
        var mealInstructions: String? = null
        when {
            Regex("""\b(before\s*(?:food|meals?)|ac|empty\s*stomach)\b""", RegexOption.IGNORE_CASE).containsMatchIn(workingText) -> {
                mealInstructions = "Before meals"
            }
            Regex("""\b(after\s*(?:food|meals?)|pc)\b""", RegexOption.IGNORE_CASE).containsMatchIn(workingText) -> {
                mealInstructions = "After meals"
            }
            Regex("""\bwith\s*(?:food|meals?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(workingText) -> {
                mealInstructions = "With food"
            }
        }

        // Special Instructions
        var specialInstructions: String? = null
        val specialMatch = Regex("""\b(at bedtime|with warm water|do not crush|after dinner)\b""", RegexOption.IGNORE_CASE).find(workingText)
        if (specialMatch != null) {
            specialInstructions = specialMatch.value.replaceFirstChar { it.uppercase() }
        }

        // Calculate Dates if duration known
        val startDateMs = defaultStartDateMs ?: System.currentTimeMillis()
        val endDateMs = if (durationDays != null) {
            val cal = Calendar.getInstance()
            cal.timeInMillis = startDateMs
            cal.add(Calendar.DAY_OF_YEAR, durationDays)
            cal.timeInMillis
        } else {
            null
        }

        // Extract Medicine Name
        val rawName = extractMedicineName(cleanedLine, strength)
        if (rawName.isBlank() || rawName.length < 2 || rawName.equals("rx", ignoreCase = true)) {
            return null
        }

        // Ambiguity / Quality verification checks
        val isHandwritingOrAmbiguous = checkHandwritingOrAmbiguity(rawName)
        val missingCrucialInfo = strength == null || frequency == null || dosage == null
        val needsConfirmation = isHandwritingOrAmbiguous || missingCrucialInfo

        val confidence = when {
            isHandwritingOrAmbiguous -> FieldConfidence.LOW
            missingCrucialInfo -> FieldConfidence.MEDIUM
            else -> FieldConfidence.HIGH
        }

        return ExtractedMedicine(
            id = UUID.randomUUID().toString(),
            medicineName = rawName,
            strength = strength,
            dosage = dosage,
            dosageUnit = dosageUnit,
            route = route,
            frequency = frequency,
            duration = duration,
            startDate = startDateMs,
            endDate = endDateMs,
            mealInstructions = mealInstructions,
            specialInstructions = specialInstructions,
            reminderTimes = mutableListOf(), // Never invent reminder times!
            confidence = confidence,
            sourceText = line,
            needsConfirmation = needsConfirmation,
            isSelectedForReminder = true
        )
    }

    private fun extractMedicineName(line: String, strength: String?): String {
        var text = line

        // Remove list bullets / numbering: "1.", "1)", etc.
        text = text.replace(Regex("""^\d+[\.\)\-]\s*"""), "")

        // Remove common prefixes
        for (prefix in COMMON_DRUG_PREFIXES) {
            val regex = Regex("""^$prefix[\.\s:]+""", RegexOption.IGNORE_CASE)
            text = text.replace(regex, "")
        }

        // If strength was found, name is typically before or around the strength
        if (strength != null) {
            val strengthIdx = text.indexOf(strength.split(" ")[0], ignoreCase = true)
            if (strengthIdx > 0) {
                text = text.substring(0, strengthIdx).trim()
            }
        } else {
            // Cut off at first occurrence of frequency, duration, or meal instructions
            val cutRegex = Regex(
                """\b(for\s*\d+|1-0-1|0-0-1|1-1-1|1-0-0|od|bd|bid|tds|tid|qid|hs|sos|once|twice|thrice|daily|before|after)\b""",
                RegexOption.IGNORE_CASE
            )
            val cutMatch = cutRegex.find(text)
            if (cutMatch != null && cutMatch.range.first > 2) {
                text = text.substring(0, cutMatch.range.first).trim()
            }
        }

        // Clean trailing punctuation and unwanted symbols
        text = text.replace(Regex("""[,\-:\(\)]+$"""), "").trim()
        return text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
    }

    private fun checkHandwritingOrAmbiguity(name: String): Boolean {
        if (name.length < 3) return true
        val lettersCount = name.count { it.isLetter() }
        val digitsOrSymbolsCount = name.length - lettersCount

        // If name has excessive digits, symbols, or low letter ratio typical of noisy OCR
        if (lettersCount < 2 || digitsOrSymbolsCount > lettersCount) {
            return true
        }

        // Detect suspicious repetitive characters (e.g. "vvvv", "llll", "iiii", "~~")
        if (Regex("""([a-zA-Z])\1{3,}""").containsMatchIn(name)) {
            return true
        }

        return false
    }

    private fun normalizeDoseUnit(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("tab") -> "tablet"
            lower.startsWith("cap") -> "capsule"
            lower.startsWith("puff") -> "puff"
            lower.startsWith("drop") -> "drop"
            lower.startsWith("pill") -> "pill"
            lower.startsWith("spoon") || lower == "tsp" -> "tsp"
            lower == "tbsp" -> "tbsp"
            lower == "ml" -> "ml"
            else -> raw
        }
    }

    private fun normalizeFrequency(raw: String): String {
        val upper = raw.trim().uppercase(Locale.ROOT)
        return when (upper) {
            "OD", "QD" -> "Once daily (OD)"
            "BD", "BID" -> "Twice daily (BD)"
            "TDS", "TID" -> "Three times daily (TDS)"
            "QID", "QDS" -> "Four times daily (QID)"
            "HS", "BT" -> "At bedtime (HS)"
            "SOS", "PRN" -> "As needed (SOS)"
            else -> raw.replaceFirstChar { it.uppercase() }
        }
    }

    private fun parseDateStringToMs(dateStr: String): Long? {
        val formats = listOf(
            "dd/MM/yyyy", "dd-MM-yyyy", "dd.MM.yyyy",
            "d/M/yyyy", "d-M-yyyy",
            "yyyy-MM-dd", "yyyy/MM/dd",
            "dd/MM/yy", "dd-MM-yy"
        )

        for (pattern in formats) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.isLenient = false
                val parsed = sdf.parse(dateStr)
                if (parsed != null) {
                    val cal = Calendar.getInstance()
                    cal.time = parsed
                    // Sanity check year between 2000 and 2050
                    val yr = cal.get(Calendar.YEAR)
                    if (yr in 2000..2050) {
                        return cal.timeInMillis
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }
}
