package com.mediguard.app.util

import com.mediguard.app.domain.medical.PrescriptionDrugKnowledge
import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.model.FieldConfidence
import com.mediguard.app.domain.model.FieldLevelConfidence
import com.mediguard.app.domain.model.MedicalDocumentType
import com.mediguard.app.domain.model.PrescriptionSummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

object PrescriptionParser {

    private val STRENGTH_REGEX = Regex(
        """\b(\d+(?:\.\d+)?)\s*(mg|mcg|g|gm|ml|iu|IU|%|units|mEq)(?!\w)""",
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

    private val QUANTITY_REGEX = Regex(
        """\b(?:qty|quantity|count|total|#)\s*[:\-]?\s*(\d+)\s*(tablets?|tabs?|capsules?|caps?|pills?|bottles?|strips?|vials?|tubes?)?\b""",
        RegexOption.IGNORE_CASE
    )

    private val COMMON_DRUG_PREFIXES = listOf(
        "tab.", "tab", "tablet", "t.", "t ",
        "cap.", "cap", "capsule", "c.", "c ",
        "syr.", "syr", "syrup", "syp.", "syp", "inj.", "inj", "injection", "i.",
        "oint.", "oint", "ointment", "drops", "inhaler",
        "susp.", "susp", "suspension", "cream", "gel",
        "adv:", "adv.", "rx:", "rx"
    )

    // Form/administrative keywords that MUST NEVER be parsed as medicines
    private val EXCLUDED_FORM_KEYWORDS = listOf(
        "address", "sex", "gender", "clinic", "hospital", "date", "age",
        "occupation", "diagnosis", "treatment", "diagnosis & treatment",
        "diagnosis and treatment", "provisional diagnosis", "chief complaint",
        "complaints", "history", "examination", "investigation", "investigations",
        "lab", "labs", "test", "tests", "dr.", "dr ", "doctor", "physician",
        "consultant", "reg no", "patient", "name:", "phone", "tel", "email",
        "bp:", "blood pressure", "pulse", "weight", "wt:", "height", "ht:",
        "follow up", "next visit", "page ", "signature", "advice", "diet",
        "ward and unit", "ward", "unit", "i.p. no.", "i.p. no", "ip no.", "ip no",
        "date of admission", "date of discharge", "doa", "dod", "treatment given",
        "discharge slip", "discharge summary", "surgery", "operation", "procedure",
        "suture removal", "department", "dept",
        // Eye examination / Optical keywords
        "visual acuity", "refraction", "tonometry", "slit lamp", "fundus", "retina",
        "cornea", "intraocular pressure", "iop", "spectacle", "glasses", "vision",
        "distant vision", "near vision", "with happiness", "wishing you", "speedy recovery",
        "compliments", "welcome"
    )

    private val NON_MEDICINE_EXACT_OR_PREFIX = setOf(
        "address", "sex", "gender", "clinic", "hospital", "date", "age",
        "occupation", "occ", "diagnosis", "treatment", "diagnosis & treatment",
        "diagnosis and treatment", "doctor", "dr", "patient", "pt", "rx",
        "reg no", "bp", "pulse", "weight", "wt", "height", "ht", "signature",
        "history", "investigation", "lab", "test", "advice", "follow up", "next visit",
        "ward and unit", "ward", "unit", "i.p. no", "ip no", "ip", "doa", "dod",
        "date of admission", "date of discharge", "treatment given", "surgery",
        "discharge slip", "discharge summary", "suture removal", "department", "dept",
        "visual acuity", "refraction", "tonometry", "slit lamp", "fundus", "retina",
        "cornea", "intraocular pressure", "iop", "spectacle", "glasses", "vision",
        "distant vision", "near vision", "with happiness", "wishing you", "speedy recovery",
        "happiness"
    )

    fun determineDocumentType(rawText: String): MedicalDocumentType {
        return MedicalReportParser.determineDocumentType(rawText)
    }

    fun parsePrescriptionText(rawText: String): PrescriptionSummary {
        val docType = determineDocumentType(rawText)
        val lines = rawText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        var doctorOrClinic: String? = null
        var patientName: String? = null
        var prescriptionDateStr: String? = null
        var prescriptionDateMs: Long? = null
        var diagnosis: String? = null
        var ipNo: String? = null
        var department: String? = null
        var sex: String? = null
        var age: String? = null
        var surgeryOrProcedure: String? = null
        var admissionDate: String? = null
        var dischargeDate: String? = null
        var followUp: String? = null

        val extractedMedicines = mutableListOf<ExtractedMedicine>()
        val warnings = mutableListOf<String>()

        // 1. Metadata extraction (Doctor, Hospital, Patient, IP No, Dates, Diagnosis, Surgery, Follow-up)
        for (i in lines.indices) {
            val line = lines[i]
            val strippedLine = stripListPrefix(line)
            val lower = strippedLine.lowercase(Locale.ROOT)
            val nextLine = lines.getOrNull(i + 1)?.let { stripListPrefix(it) }?.takeIf { it.isNotBlank() }

            // Doctor / Clinic / Hospital Name
            if (doctorOrClinic == null) {
                if (lower.startsWith("dr.") || lower.startsWith("dr ") || lower.contains("clinic") ||
                    lower.contains("hospital") || lower.contains("government of") || lower.contains("health centre")
                ) {
                    doctorOrClinic = strippedLine.removePrefix("Rx:").removePrefix("RX:").trim()
                }
            }

            // Department / Ward
            if (department == null) {
                val deptMatch = Regex(
                    """(?:department(?:\s*of)?|dept(?:\s*of)?|ward\s*(?:&|and)\s*unit)\s*[:\-]?\s*([^\n\r]+)""",
                    RegexOption.IGNORE_CASE
                ).find(strippedLine)
                if (deptMatch != null) {
                    val found = deptMatch.groupValues[1].trim()
                    if (found.isNotBlank() && found.length in 2..80) {
                        department = found
                    }
                } else if (lower.contains("oto-rhino-laryngology") || lower.contains("ent department") ||
                    lower.contains("pediatrics") || lower.contains("cardiology") || lower.contains("orthopedics")
                ) {
                    department = strippedLine
                }
            }

            // Patient Name (handles both inline label and multi-line label)
            if (patientName == null) {
                val ptMatch = Regex(
                    """(?:patient(?:\s*name)?|pt(?:\s*name)?|\bname)\s*[:\-]\s*([A-Za-z\s\.]+?)(?=\s*(?:[(,;\n]|\bage\b|\bsex\b|\bgender\b|\bip\b|\bward\b|\bdate\b|$))""",
                    RegexOption.IGNORE_CASE
                ).find(strippedLine)

                if (ptMatch != null) {
                    val nameFound = ptMatch.groupValues[1].trim()
                    if (nameFound.length in 2..40 && !nameFound.equals("null", ignoreCase = true) &&
                        !nameFound.equals("m", ignoreCase = true) && !nameFound.equals("f", ignoreCase = true)
                    ) {
                        patientName = nameFound
                    }
                } else if (Regex("""^(?:patient(?:\s*name)?|pt(?:\s*name)?|\bname)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine)) {
                    // Check next line for patient name
                    if (nextLine != null && !isAdministrativeLine(nextLine) && nextLine.length in 2..40 &&
                        nextLine.all { it.isLetter() || it.isWhitespace() || it == '.' }
                    ) {
                        patientName = nextLine.trim()
                    }
                }
            }

            // Age
            if (age == null) {
                val ageMatch = Regex("""\bage\s*[:\-]?\s*(\d{1,3}(?:\s*(?:yrs?|years?))?)\b""", RegexOption.IGNORE_CASE).find(strippedLine)
                if (ageMatch != null) {
                    age = ageMatch.groupValues[1].trim()
                } else if (Regex("""^age\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine) && nextLine != null) {
                    val nextAgeMatch = Regex("""^(\d{1,3}(?:\s*(?:yrs?|years?))?)$""", RegexOption.IGNORE_CASE).find(nextLine)
                    if (nextAgeMatch != null) {
                        age = nextAgeMatch.groupValues[1].trim()
                    }
                } else {
                    val standaloneAge = Regex("""\b(\d{1,3}\s*(?:yrs?|years?))\b""", RegexOption.IGNORE_CASE).find(strippedLine)
                    if (standaloneAge != null) {
                        age = standaloneAge.groupValues[1].trim()
                    }
                }
            }

            // Sex / Gender
            if (sex == null) {
                val sexMatch = Regex("""\b(?:sex|gender)\s*[:\-]?\s*(male|female|other|m|f)\b""", RegexOption.IGNORE_CASE).find(strippedLine)
                if (sexMatch != null) {
                    val s = sexMatch.groupValues[1].trim()
                    sex = when (s.lowercase(Locale.ROOT)) {
                        "m", "male" -> "Male"
                        "f", "female" -> "Female"
                        else -> s.replaceFirstChar { it.uppercase() }
                    }
                } else if (Regex("""^(?:sex|gender)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine) && nextLine != null) {
                    val s = nextLine.trim().lowercase(Locale.ROOT)
                    if (s == "m" || s == "male") sex = "Male"
                    else if (s == "f" || s == "female") sex = "Female"
                } else {
                    val standaloneSex = Regex("""\b(male|female)\b""", RegexOption.IGNORE_CASE).find(strippedLine)
                    if (standaloneSex != null) {
                        sex = standaloneSex.groupValues[1].lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }
                    }
                }
            }

            // IP No
            if (ipNo == null) {
                val ipMatch = Regex(
                    """(?:i\.?p\.?\s*(?:no\.?|number)?|ip\s*no\.?)\s*[:\-]?\s*(\d+[\w\-]*)""",
                    RegexOption.IGNORE_CASE
                ).find(line) ?: Regex(
                    """(?:i\.?p\.?\s*(?:no\.?|number)?|ip\s*no\.?)\s*[:\-]?\s*(\d+[\w\-]*)""",
                    RegexOption.IGNORE_CASE
                ).find(strippedLine)

                if (ipMatch != null) {
                    ipNo = ipMatch.groupValues[1].trim()
                } else if (Regex("""^(?:i\.?p\.?\s*(?:no\.?|number)?|ip\s*no\.?)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine) && nextLine != null) {
                    val nextIpMatch = Regex("""^(\d+[\w\-]*)""").find(nextLine)
                    if (nextIpMatch != null) {
                        ipNo = nextIpMatch.groupValues[1].trim()
                    }
                }
            }

            // Admission Date
            if (admissionDate == null) {
                val admMatch = Regex("""(?:date\s*of\s*admission|admission\s*date|doa)\s*[:\-]?\s*(\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4})""", RegexOption.IGNORE_CASE).find(strippedLine)
                if (admMatch != null) {
                    admissionDate = admMatch.groupValues[1].trim()
                } else if (Regex("""^(?:date\s*of\s*admission|admission\s*date|doa)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine) && nextLine != null) {
                    val nextDate = Regex("""(\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4})""").find(nextLine)
                    if (nextDate != null) admissionDate = nextDate.groupValues[1].trim()
                }
            }

            // Discharge Date
            if (dischargeDate == null) {
                val disMatch = Regex("""(?:date\s*of\s*discharge|discharge\s*date|dod)\s*[:\-]?\s*(\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4})""", RegexOption.IGNORE_CASE).find(strippedLine)
                if (disMatch != null) {
                    dischargeDate = disMatch.groupValues[1].trim()
                } else if (Regex("""^(?:date\s*of\s*discharge|discharge\s*date|dod)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine) && nextLine != null) {
                    val nextDate = Regex("""(\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4})""").find(nextLine)
                    if (nextDate != null) dischargeDate = nextDate.groupValues[1].trim()
                }
            }

            // Prescription Date (prefer discharge date if hospital discharge slip)
            if (prescriptionDateStr == null) {
                val dateCandidate = dischargeDate ?: run {
                    val dateMatch = Regex(
                        """(?:date\s*[:\-]\s*)?(\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4})""",
                        RegexOption.IGNORE_CASE
                    ).find(strippedLine)
                    dateMatch?.groupValues?.get(1)
                }

                if (dateCandidate != null) {
                    val parsedMs = parseDateStringToMs(dateCandidate)
                    if (parsedMs != null) {
                        prescriptionDateStr = dateCandidate
                        prescriptionDateMs = parsedMs
                    }
                }
            }

            // Diagnosis
            if (diagnosis == null) {
                val diagMatch = Regex(
                    """(?:diagnosis\s*(?:&|and)\s*treatment|provisional\s*diagnosis|\bdiagnosis\b|\bdx\b)\s*[:\-]\s*([^\n\r]+)""",
                    RegexOption.IGNORE_CASE
                ).find(strippedLine)
                if (diagMatch != null) {
                    val candidateDiag = diagMatch.groupValues[1].trim()
                    if (candidateDiag.isNotBlank() && candidateDiag.length in 2..100) {
                        diagnosis = candidateDiag
                    }
                } else if (Regex("""^(?:diagnosis\s*(?:&|and)\s*treatment|provisional\s*diagnosis|\bdiagnosis\b|\bdx\b)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine)) {
                    if (nextLine != null && !isAdministrativeLine(nextLine) && nextLine.length in 2..100) {
                        diagnosis = nextLine.trim()
                    }
                }
            }

            // Surgery / Procedure / Treatment Given
            if (surgeryOrProcedure == null) {
                val surgMatch = Regex(
                    """(?:treatment\s*given|surgery(?:\s*done)?|procedure|operation|operative\s*findings)\s*[:\-]\s*([^\n\r]+)""",
                    RegexOption.IGNORE_CASE
                ).find(strippedLine)
                if (surgMatch != null) {
                    val candidateSurg = surgMatch.groupValues[1].trim()
                    if (candidateSurg.isNotBlank() && candidateSurg.length in 2..100) {
                        surgeryOrProcedure = candidateSurg
                    }
                } else if (Regex("""^(?:treatment\s*given|surgery(?:\s*done)?|procedure|operation|operative\s*findings)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(strippedLine)) {
                    if (nextLine != null && !isAdministrativeLine(nextLine) && nextLine.length in 2..100) {
                        surgeryOrProcedure = nextLine.trim()
                    }
                }
            }

            // Follow-up / Suture Removal
            if (followUp == null) {
                val followMatch = Regex(
                    """(?:suture\s*removal(?:\s*on)?|follow\s*up(?:\s*on)?|review\s*(?:on|after)|next\s*visit(?:\s*on)?)\s*[:\-]?\s*([^\n\r]+)""",
                    RegexOption.IGNORE_CASE
                ).find(strippedLine)
                if (followMatch != null) {
                    val candidateFollow = followMatch.groupValues[1].trim()
                    if (candidateFollow.isNotBlank() && candidateFollow.length in 2..60) {
                        followUp = if (lower.contains("suture removal") && !candidateFollow.lowercase(Locale.ROOT).contains("suture")) {
                            "Suture removal on $candidateFollow"
                        } else {
                            candidateFollow
                        }
                    }
                }
            }
        }

        // 2. Identify and parse medicine lines (with multi-line continuation assembly)
        val medicineBlocks = assembleMedicineBlocks(lines)
        for (block in medicineBlocks) {
            val med = parseSingleMedicineLine(block, prescriptionDateMs)
            if (med != null) {
                extractedMedicines.add(med)
            }
        }

        if (extractedMedicines.isEmpty()) {
            warnings.add("No clearly identifiable prescribed medicines found. Please review the document or add a medicine manually if one was prescribed.")
        } else {
            val unconfirmedCount = extractedMedicines.count { it.needsConfirmation }
            if (unconfirmedCount > 0) {
                warnings.add("$unconfirmedCount medicine(s) require manual verification of name, dosage, or frequency.")
            }
        }

        val diagnosisMeaning = PrescriptionDrugKnowledge.getDiagnosisExplanation(diagnosis, surgeryOrProcedure)

        val eyeReport = if (docType == MedicalDocumentType.MEDICAL_EXAMINATION ||
            rawText.contains("visual acuity", ignoreCase = true) ||
            rawText.contains("refraction", ignoreCase = true) ||
            rawText.contains("tonometry", ignoreCase = true) ||
            rawText.contains("slit lamp", ignoreCase = true) ||
            rawText.contains("fundus", ignoreCase = true)
        ) {
            EyeReportParser.parseEyeReport(rawText)
        } else null

        val medicalReport = if (docType == MedicalDocumentType.BLOOD_TEST ||
            docType == MedicalDocumentType.URINE_TEST ||
            docType == MedicalDocumentType.IMAGING_REPORT ||
            docType == MedicalDocumentType.LABORATORY_REPORT ||
            docType == MedicalDocumentType.DISCHARGE_SUMMARY ||
            rawText.contains("hemoglobin", ignoreCase = true) ||
            rawText.contains("blood sugar", ignoreCase = true) ||
            rawText.contains("lipid profile", ignoreCase = true) ||
            rawText.contains("creatinine", ignoreCase = true) ||
            rawText.contains("findings:", ignoreCase = true) ||
            rawText.contains("impression:", ignoreCase = true)
        ) {
            MedicalReportParser.parseMedicalReport(rawText, docType)
        } else null

        return PrescriptionSummary(
            doctorOrClinic = doctorOrClinic,
            patientName = patientName,
            prescriptionDate = prescriptionDateStr,
            prescriptionDateMs = prescriptionDateMs,
            diagnosis = diagnosis,
            rawOcrText = rawText,
            medicines = extractedMedicines,
            warnings = warnings,
            ipNo = ipNo,
            department = department,
            sex = sex,
            age = age,
            surgeryOrProcedure = surgeryOrProcedure,
            admissionDate = admissionDate,
            dischargeDate = dischargeDate,
            followUp = followUp,
            diagnosisMeaning = diagnosisMeaning,
            documentType = docType,
            eyeReport = eyeReport,
            medicalReport = medicalReport
        )
    }

    private fun assembleMedicineBlocks(lines: List<String>): List<String> {
        val blocks = mutableListOf<String>()
        var currentBlock: StringBuilder? = null

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue

            // If administrative header, finish current block
            if (isAdministrativeLine(trimmed)) {
                if (currentBlock != null) {
                    blocks.add(currentBlock.toString())
                    currentBlock = null
                }
                continue
            }

            val isNewMed = startsNewMedicine(trimmed)
            if (isNewMed) {
                if (currentBlock != null) {
                    blocks.add(currentBlock.toString())
                }
                currentBlock = StringBuilder(trimmed)
            } else if (currentBlock != null && isContinuationLine(trimmed)) {
                currentBlock.append(" ").append(trimmed)
            } else if (mightBeMedicineLine(trimmed)) {
                if (currentBlock != null) {
                    blocks.add(currentBlock.toString())
                }
                currentBlock = StringBuilder(trimmed)
            }
        }

        if (currentBlock != null) {
            blocks.add(currentBlock.toString())
        }
        return blocks
    }

    private fun startsNewMedicine(line: String): Boolean {
        val trimmed = line.trim()
        val stripped = stripListPrefix(trimmed)
        if (isAdministrativeLine(stripped)) return false

        val lower = stripped.lowercase(Locale.ROOT)
        val hasListPrefix = Regex("""^\s*(?:\d+[\.\)\-]|[a-zA-Z][\.\)]|[-•*])\s+""").containsMatchIn(trimmed)
        val hasDrugPrefix = COMMON_DRUG_PREFIXES.any {
            lower.startsWith("$it ") || lower.startsWith("$it.") || lower.startsWith("$it:") || lower.startsWith(it)
        }
        val isKnown = PrescriptionDrugKnowledge.isKnownMedicine(lower)
        val hasStrength = STRENGTH_REGEX.containsMatchIn(stripped)
        val hasImplicitStrength = Regex("""\b(?:[A-Za-z\+\s]+)\s+(2\.5|5|10|15|20|25|30|40|50|75|100|125|150|200|250|300|375|400|500|600|625|650|850|1000|1\.5)\b(?!\s*(?:tablets?|tabs?|capsules?|caps?|pills?|puffs?|drops?|spoons?|tsp|tbsp|ml|days?|d|weeks?|wks?|w|months?|mos?|m))""", RegexOption.IGNORE_CASE).containsMatchIn(stripped)
        val hasDose = DOSE_REGEX.containsMatchIn(stripped)
        val hasFrequency = NUMERIC_FREQUENCY_REGEX.containsMatchIn(stripped) ||
                Regex("""\b(od|bd|bid|tds|tid|qid|hs|sos|daily|once daily|twice daily|thrice daily)\b""", RegexOption.IGNORE_CASE).containsMatchIn(stripped)

        if (hasListPrefix && (hasDrugPrefix || isKnown || hasStrength || hasImplicitStrength || hasDose || hasFrequency)) return true
        if (hasDrugPrefix) return true
        if (isKnown && (hasStrength || hasImplicitStrength || mightBeMedicineLine(line))) return true

        return false
    }

    private fun isContinuationLine(line: String): Boolean {
        val trimmed = line.trim()
        if (isAdministrativeLine(trimmed)) return false

        val hasFrequency = NUMERIC_FREQUENCY_REGEX.containsMatchIn(trimmed) ||
                Regex("""\b(od|bd|bid|tds|tid|qid|hs|sos|daily|once daily|twice daily|thrice daily)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        val hasDose = DOSE_REGEX.containsMatchIn(trimmed)
        val hasDuration = DURATION_REGEX.containsMatchIn(trimmed)
        val hasMealInstructions = Regex("""\b(before\s*(?:food|meals?|breakfast|dinner|lunch)|after\s*(?:food|meals?|breakfast|dinner|lunch)|with\s*(?:food|meals?|breakfast|dinner|lunch)|empty\s*stomach|ac|pc)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
        val hasSpecial = Regex("""\b(at bedtime|with warm water|do not crush|after dinner)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)

        return (hasFrequency || hasDose || hasDuration || hasMealInstructions || hasSpecial) && !startsNewMedicine(line)
    }

    private fun stripListPrefix(line: String): String {
        return line.replace(Regex("""^\s*(?:\d+[\.\)\-](?!\d)\s*|[a-zA-Z][\.\)]\s+|[-•*]\s*)"""), "").trim()
    }

    fun isAdministrativeLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.startsWith("---") && trimmed.endsWith("---")) return true

        val stripped = stripListPrefix(trimmed)
        val lower = stripped.lowercase(Locale.ROOT)

        // Empty or single char
        if (lower.length < 2) return true

        // Rx symbol alone
        if (Regex("""^(rx|r/x|r\.x\.)[:\s]*$""", RegexOption.IGNORE_CASE).matches(lower)) return true

        // Check strictly excluded form prefixes first - these are NEVER medicines
        val strictlyExcludedPrefixes = listOf(
            "address", "addr", "sex", "gender", "age", "occupation", "occ", "clinic", "hospital",
            "department", "dept", "ward and unit", "ward", "unit", "i.p. no.", "i.p. no", "ip no.", "ip no", "ip",
            "date of admission", "date of discharge", "doa", "dod", "discharge slip", "discharge summary",
            "suture removal", "dr.", "dr ", "doctor", "physician", "patient", "name:", "signature",
            "phone", "tel", "email", "bp:", "pulse", "weight", "wt:", "height", "ht:", "follow up", "next visit"
        )
        for (p in strictlyExcludedPrefixes) {
            if (lower == p || lower.startsWith("$p:") || lower.startsWith("$p-") || lower.startsWith("$p ") || lower.startsWith("$p/")) {
                return true
            }
        }

        // Check if line starts with or is an excluded form keyword
        for (kw in EXCLUDED_FORM_KEYWORDS) {
            if (lower == kw || lower.startsWith("$kw:") || lower.startsWith("$kw-") || lower.startsWith("$kw ") || lower.startsWith("$kw/")) {
                // If it has strong medicine keywords (e.g. "treatment given: Tab Amoxicillin 500mg"), ensure it's not a mixed label
                if (!containsStrongMedicineSignal(lower)) {
                    return true
                }
            }
        }

        // Specific form line patterns:
        // ADDRESS / SEX / AGE / OCCUPATION / CLINIC / DATE / DIAGNOSIS & TREATMENT
        if (Regex("""^(address|addr)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(sex|gender)\s*[:\-]?\s*(m|f|male|female|other)?$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^age\s*[:\-]?\s*\d+.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(occupation|occ)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(clinic|hospital)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^date\s*[:\-]?\s*\d{1,2}[/\-\.]\d{1,2}[/\-\.]\d{2,4}$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(diagnosis|diagnosis\s*&\s*treatment|diagnosis\s*and\s*treatment|dx)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(vital\s*signs|bp|pulse|weight|wt|height|ht)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(follow\s*up|next\s*visit|review\s*after)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(signature|dr\.?\s+signature)\b.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(i\.?p\.?\s*no\.?|ip\s*no\.?)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(ward\s*(?:&|and)?\s*unit|ward|unit)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(discharge\s*slip|discharge\s*summary).*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(date\s*of\s*admission|admission\s*date|doa)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(date\s*of\s*discharge|discharge\s*date|dod)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(treatment\s*given|surgery|operation|procedure|operative\s*findings)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(suture\s*removal(?:\s*on)?)\s*[:\-]?.*$""", RegexOption.IGNORE_CASE).matches(lower)) return true
        if (Regex("""^(advice)\s*[:\-]?\s*$""", RegexOption.IGNORE_CASE).matches(lower)) return true

        return false
    }

    private fun containsStrongMedicineSignal(lower: String): Boolean {
        val hasPrefix = COMMON_DRUG_PREFIXES.any {
            lower.startsWith("$it ") || lower.startsWith("$it.") || lower.startsWith(it) || lower.contains(" $it ")
        }
        val hasStrength = STRENGTH_REGEX.containsMatchIn(lower)
        val isKnown = PrescriptionDrugKnowledge.isKnownMedicine(lower)
        val hasFrequency = NUMERIC_FREQUENCY_REGEX.containsMatchIn(lower) ||
                Regex("""\b(od|bd|bid|tds|tid|qid|hs|sos|1-0-1|1-1-1|1-0-0|0-0-1|0-1-0|0-1-1)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)
        return (hasPrefix || hasStrength || isKnown || hasFrequency)
    }

    fun mightBeMedicineLine(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.length < 3) return false

        val stripped = stripListPrefix(trimmed)
        if (isAdministrativeLine(stripped)) return false

        val lower = stripped.lowercase(Locale.ROOT)

        // Slogans, courtesy remarks and non-medical greetings MUST NEVER be medicine lines
        if (lower.contains("happiness") || lower.contains("wishing") || lower.contains("compliments") ||
            lower.contains("welcome") || lower.contains("speedy recovery") || lower.contains("thank you")
        ) {
            return false
        }

        // Examination and optical measurements (e.g. visual acuity 6/6, refraction SPH/CYL/AXIS, tonometry IOP)
        if (Regex("""\b(6/\d+|20/\d+|\bsph\b|\bcyl\b|\baxis\b|\bva\b|\bn6\b|\biop\b|\bnct\b|\bat\b|\bv\/a\b)\b""", RegexOption.IGNORE_CASE).containsMatchIn(lower)) {
            if (!containsStrongMedicineSignal(lower)) {
                return false
            }
        }

        val hasCommonPrefix = COMMON_DRUG_PREFIXES.any {
            lower.startsWith("$it ") || lower.startsWith("$it.") || lower.startsWith("$it:") || lower.startsWith(it)
        }
        val hasStrength = STRENGTH_REGEX.containsMatchIn(stripped)
        val hasImplicitStrength = Regex("""\b(?:[A-Za-z\+\s]+)\s+(5|10|15|20|25|30|40|50|75|100|125|150|200|250|300|375|400|500|600|625|650|850|1000|1\.5)\b""").containsMatchIn(stripped)
        val hasFrequency = NUMERIC_FREQUENCY_REGEX.containsMatchIn(stripped) ||
                Regex("""\b(od|bd|bid|tds|tid|qid|hs|sos|daily|once daily|twice daily)\b""", RegexOption.IGNORE_CASE).containsMatchIn(stripped)
        val hasDose = DOSE_REGEX.containsMatchIn(stripped)
        val hasDuration = DURATION_REGEX.containsMatchIn(stripped)
        val isKnown = PrescriptionDrugKnowledge.isKnownMedicine(lower)

        // If line has a list prefix, it MUST also have a drug prefix, strength, frequency, or be a known medicine
        // This stops lines like "1. DIAGNOSIS & TREATMENT" or "2. ADDRESS" from being considered medicine lines!
        val hasListPrefix = Regex("""^\s*(?:\d+[\.\)\-]|[a-zA-Z][\.\)]|[-•*])\s+""").containsMatchIn(trimmed)

        return if (hasListPrefix) {
            hasCommonPrefix || hasStrength || hasImplicitStrength || hasFrequency || hasDose || isKnown
        } else {
            hasCommonPrefix || hasStrength || hasImplicitStrength || (hasFrequency && (hasDose || hasDuration || isKnown)) || isKnown
        }
    }

    fun parseSingleMedicineLine(line: String, defaultStartDateMs: Long?): ExtractedMedicine? {
        val cleanedLine = stripListPrefix(line)
        if (cleanedLine.isBlank()) return null
        if (isAdministrativeLine(cleanedLine)) return null

        var workingText = cleanedLine

        // Extract Strength (e.g. 500mg, 650 mg, compound 120mg/5ml, or implicit mg like Para 500, Pantel 40, Augmentin 625)
        var strength: String? = null
        val compoundMatch = Regex("""\b(\d+(?:\.\d+)?)\s*(mg|mcg|g)\s*/\s*(\d+(?:\.\d+)?)\s*ml\b""", RegexOption.IGNORE_CASE).find(workingText)
        if (compoundMatch != null) {
            val amount = compoundMatch.groupValues[1]
            val unit = compoundMatch.groupValues[2]
            val ml = compoundMatch.groupValues[3]
            strength = "$amount $unit/${ml}ml"
        } else {
            val strengthMatch = STRENGTH_REGEX.find(workingText)
            if (strengthMatch != null) {
                val amount = strengthMatch.groupValues[1]
                val unit = strengthMatch.groupValues[2]
                strength = "$amount $unit"
            } else {
                // Check for standalone numeric strength after drug name (e.g., "Para 500", "Pantel 40", "Augmentin 625", "Dolo 650")
                val implicitMatch = Regex("""\b(?:[A-Za-z\+\s]+)\s+(2\.5|5|10|15|20|25|30|40|50|75|100|125|150|200|250|300|375|400|500|600|625|650|850|1000|1\.5)\b(?!\s*(?:tablets?|tabs?|capsules?|caps?|pills?|puffs?|drops?|spoons?|tsp|tbsp|ml|days?|d|weeks?|wks?|w|months?|mos?|m))""", RegexOption.IGNORE_CASE).find(workingText)
                if (implicitMatch != null) {
                    val amt = implicitMatch.groupValues[1]
                    strength = if (amt == "1.5") "1.5 g" else "$amt mg"
                }
            }
        }

        // Extract Dosage (e.g. 1 tablet, 2 capsules, 5 ml)
        // Mask out the compound concentration (e.g. 120mg/5ml) so DOSE_REGEX does not mistake "5ml" inside the strength for the prescribed dose volume!
        var dosage: String? = null
        var dosageUnit: String? = null
        val textForDose = if (compoundMatch != null) {
            workingText.replaceRange(compoundMatch.range, " [CONCENTRATION] ")
        } else {
            workingText
        }
        val doseMatch = DOSE_REGEX.find(textForDose)
        if (doseMatch != null) {
            val doseAmount = doseMatch.groupValues[1]
            val unit = normalizeDoseUnit(doseMatch.groupValues[2])
            dosage = "$doseAmount $unit"
            dosageUnit = unit
        }

        // Extract Route
        val routeMatch = Regex(
            """\b(oral|po|sublingual|topical|intravenous|iv|intramuscular|im|inhalation|nasal|ophthalmic|rectal|otic)\b""",
            RegexOption.IGNORE_CASE
        ).find(workingText)
        val route: String = if (routeMatch != null) {
            routeMatch.groupValues[1].replaceFirstChar { it.uppercase() }
        } else {
            val lowerLine = workingText.lowercase(Locale.ROOT)
            when {
                lowerLine.contains("inj") || lowerLine.contains("injection") -> "Injectable (IV/IM)"
                lowerLine.contains("oint") || lowerLine.contains("cream") || lowerLine.contains("gel") || lowerLine.contains("gum paint") -> "Topical"
                lowerLine.contains("drops") -> "Ophthalmic/Otic Drops"
                lowerLine.contains("inhaler") -> "Inhalation"
                else -> "Oral"
            }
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

        // Extract Quantity (e.g. Qty: 10, Qty 30, #60, 10 tablets)
        var quantity: String? = null
        val qtyMatch = QUANTITY_REGEX.find(workingText)
        if (qtyMatch != null) {
            val amount = qtyMatch.groupValues[1]
            val unit = qtyMatch.groupValues[2].trim()
            quantity = if (unit.isNotEmpty()) "$amount $unit" else amount
        }

        // Extract Meal Instructions
        var mealInstructions: String? = null
        when {
            Regex("""\b(before\s*(?:food|meals?|breakfast|dinner|lunch)|ac|empty\s*stomach)\b""", RegexOption.IGNORE_CASE).containsMatchIn(workingText) -> {
                mealInstructions = "Before meals"
            }
            Regex("""\b(after\s*(?:food|meals?|breakfast|dinner|lunch)|pc)\b""", RegexOption.IGNORE_CASE).containsMatchIn(workingText) -> {
                mealInstructions = "After meals"
            }
            Regex("""\bwith\s*(?:food|meals?|breakfast|dinner|lunch)\b""", RegexOption.IGNORE_CASE).containsMatchIn(workingText) -> {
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

        // Exclude administrative words from medicine name
        val rawLower = rawName.lowercase(Locale.ROOT).trim()
        if (NON_MEDICINE_EXACT_OR_PREFIX.contains(rawLower) ||
            NON_MEDICINE_EXACT_OR_PREFIX.any { rawLower.startsWith("$it:") || rawLower.startsWith("$it ") }
        ) {
            return null
        }

        // Ground clinical uses and warnings from medical knowledge
        val clinicalInfo = PrescriptionDrugKnowledge.findDrugInfo(rawName)
        val uses = clinicalInfo?.uses ?: PrescriptionDrugKnowledge.getFallbackUses()
        val warnings = clinicalInfo?.warnings ?: PrescriptionDrugKnowledge.getFallbackWarnings()
        val sideEffects = clinicalInfo?.sideEffects?.takeIf { it.isNotBlank() }

        // Brand Name vs Generic Name separation
        val genericName: String?
        val brandName: String?
        val displayMedicineName: String

        if (clinicalInfo != null) {
            val matchesGeneric = rawName.equals(clinicalInfo.genericName, ignoreCase = true) ||
                    PrescriptionDrugKnowledge.matchesWholeWord(rawName, clinicalInfo.genericName)
            if (matchesGeneric) {
                genericName = clinicalInfo.genericName
                brandName = null
                displayMedicineName = clinicalInfo.genericName
            } else {
                val matchedBrand = clinicalInfo.brandNames.firstOrNull { brand ->
                    brand.equals(rawName, ignoreCase = true) ||
                    PrescriptionDrugKnowledge.matchesWholeWord(rawName, brand)
                }
                if (matchedBrand != null) {
                    genericName = clinicalInfo.genericName
                    brandName = matchedBrand
                    displayMedicineName = matchedBrand
                } else {
                    val ocrMatched = clinicalInfo.ocrSpellingVariations.firstOrNull { variation ->
                        variation.equals(rawName, ignoreCase = true) ||
                        PrescriptionDrugKnowledge.matchesWholeWord(rawName, variation)
                    }
                    if (ocrMatched != null) {
                        genericName = clinicalInfo.genericName
                        val candidateBrand = clinicalInfo.brandNames.firstOrNull() ?: rawName
                        brandName = candidateBrand
                        displayMedicineName = candidateBrand
                    } else {
                        genericName = clinicalInfo.genericName
                        brandName = rawName
                        displayMedicineName = rawName
                    }
                }
            }
        } else {
            genericName = null
            brandName = rawName
            displayMedicineName = rawName
        }

        val effectiveRoute = if (route == "Oral" && clinicalInfo?.defaultRoute != null && clinicalInfo.defaultRoute != "Oral") {
            clinicalInfo.defaultRoute
        } else {
            route
        }

        // Field-level Confidence & Missing/Uncertain fields tracking
        val missingFields = mutableListOf<String>()
        val uncertainFields = mutableListOf<String>()
        val uncertaintyFlags = mutableListOf<String>()

        val isHandwritingOrAmbiguous = checkHandwritingOrAmbiguity(rawName)
        val isKnownMed = clinicalInfo != null

        // Strength confidence
        val strengthConfidence = if (strength != null) {
            FieldConfidence.HIGH
        } else {
            missingFields.add("strength")
            uncertaintyFlags.add("Strength not detected in prescription text")
            FieldConfidence.LOW
        }

        // Dosage confidence
        val dosageConfidence = if (dosage != null) {
            FieldConfidence.HIGH
        } else {
            missingFields.add("dosage")
            FieldConfidence.LOW
        }

        // Frequency confidence
        val frequencyConfidence = if (frequency != null) {
            FieldConfidence.HIGH
        } else {
            missingFields.add("frequency")
            uncertaintyFlags.add("Frequency/dosing schedule not detected")
            FieldConfidence.LOW
        }

        // Duration confidence
        val durationConfidence = if (duration != null) {
            FieldConfidence.HIGH
        } else {
            missingFields.add("duration")
            FieldConfidence.LOW
        }

        // Quantity confidence
        val quantityConfidence = if (quantity != null) {
            FieldConfidence.HIGH
        } else {
            missingFields.add("quantity")
            FieldConfidence.LOW
        }

        // Medicine Name & Generic/Brand confidence
        if (isHandwritingOrAmbiguous) {
            uncertainFields.add("medicineName")
            uncertaintyFlags.add("Unclear handwriting or noisy OCR detected in medicine name: '$rawName'")
        }
        if (!isKnownMed) {
            uncertaintyFlags.add("Medicine '$rawName' not matched to verified clinical reference database")
        }

        val nameConfidence = when {
            isHandwritingOrAmbiguous -> FieldConfidence.LOW
            !isKnownMed -> FieldConfidence.MEDIUM
            else -> FieldConfidence.HIGH
        }

        val genericConfidence = when {
            genericName != null -> FieldConfidence.HIGH
            !isKnownMed -> FieldConfidence.LOW
            else -> FieldConfidence.MEDIUM
        }

        val brandConfidence = when {
            brandName != null && isKnownMed -> FieldConfidence.HIGH
            brandName != null -> FieldConfidence.MEDIUM
            else -> FieldConfidence.HIGH
        }

        val fieldConfidence = FieldLevelConfidence(
            medicineName = nameConfidence,
            genericName = genericConfidence,
            brandName = brandConfidence,
            strength = strengthConfidence,
            dosage = dosageConfidence,
            frequency = frequencyConfidence,
            duration = durationConfidence,
            quantity = quantityConfidence,
            route = FieldConfidence.HIGH,
            specialInstructions = if (specialInstructions != null || mealInstructions != null) FieldConfidence.HIGH else FieldConfidence.MEDIUM
        )

        val isUncertain = isHandwritingOrAmbiguous || uncertainFields.isNotEmpty()
        val missingCrucialInfo = strength == null || frequency == null || dosage == null
        val needsManualReview = isUncertain || missingCrucialInfo || !isKnownMed

        val overallConfidence = when {
            isHandwritingOrAmbiguous || !isKnownMed -> FieldConfidence.LOW
            missingFields.isNotEmpty() -> FieldConfidence.MEDIUM
            else -> FieldConfidence.HIGH
        }

        return ExtractedMedicine(
            id = UUID.randomUUID().toString(),
            medicineName = displayMedicineName,
            genericName = genericName,
            brandName = brandName,
            strength = strength,
            dosage = dosage,
            dosageUnit = dosageUnit,
            route = effectiveRoute,
            frequency = frequency,
            duration = duration,
            quantity = quantity,
            startDate = startDateMs,
            endDate = endDateMs,
            mealInstructions = mealInstructions,
            specialInstructions = specialInstructions,
            uses = uses,
            warnings = warnings,
            sideEffects = sideEffects,
            reminderTimes = mutableListOf(), // Safety-First: NEVER invent reminder times!
            confidence = overallConfidence,
            fieldConfidence = fieldConfidence,
            sourceText = line,
            needsConfirmation = needsManualReview,
            isSelectedForReminder = true,
            needsManualReview = needsManualReview,
            isUncertain = isUncertain,
            uncertainFields = uncertainFields,
            uncertaintyFlags = uncertaintyFlags,
            missingFields = missingFields
        )
    }

    private fun extractMedicineName(line: String, strength: String?): String {
        var text = stripListPrefix(line)

        // Remove common prefixes
        for (prefix in COMMON_DRUG_PREFIXES) {
            val regex = Regex("""^$prefix[\.\s:]+""", RegexOption.IGNORE_CASE)
            text = text.replace(regex, "")
        }

        // If strength was found, name is typically before or around the strength
        if (strength != null) {
            val strengthValue = strength.split(" ")[0].split("/")[0]
            val strengthIdx = text.indexOf(strengthValue, ignoreCase = true)
            if (strengthIdx > 0) {
                text = text.substring(0, strengthIdx).trim()
            }
        } else {
            // Check if dosage appears in text (e.g. "SpecialCompoundX 1 tablet")
            val doseMatch = DOSE_REGEX.find(text)
            if (doseMatch != null && doseMatch.range.first > 2) {
                text = text.substring(0, doseMatch.range.first).trim()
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
        }

        // Clean trailing punctuation and unwanted symbols
        text = text.replace(Regex("""[,\-:\(\)]+$"""), "").trim()

        // Remove leading non-letters only if letters exist afterwards
        if (text.any { it.isLetter() }) {
            text = text.replace(Regex("""^[^a-zA-Z]+"""), "").trim()
        }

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
            "OD", "QD" -> "Once daily ($upper)"
            "BD", "BID" -> "Twice daily ($upper)"
            "TDS", "TID" -> "Three times daily ($upper)"
            "QID", "QDS" -> "Four times daily ($upper)"
            "HS", "BT" -> "At bedtime ($upper)"
            "SOS", "PRN" -> "As needed ($upper)"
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
