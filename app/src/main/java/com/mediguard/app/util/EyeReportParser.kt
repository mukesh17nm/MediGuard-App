package com.mediguard.app.util

import com.mediguard.app.domain.model.EyeMeasurement
import com.mediguard.app.domain.model.EyePressure
import com.mediguard.app.domain.model.EyeRefractionPower
import com.mediguard.app.domain.model.EyeReportDetails
import java.util.Locale

object EyeReportParser {

    private val SNELLEN_REGEX = Regex("""\b(6/\d{1,2}|20/\d{2,3}|6/6p|6/9p)\b""", RegexOption.IGNORE_CASE)
    private val NEAR_VISION_REGEX = Regex("""\b(N\s*[-.]?\s*\d{1,2}|J\s*[-.]?\s*\d{1,2})\b""", RegexOption.IGNORE_CASE)
    private val POWER_REGEX = Regex("""([+-]?\d+(?:\.\d{1,2})?|Plano)\b""", RegexOption.IGNORE_CASE)

    fun parseEyeReport(rawText: String): EyeReportDetails {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }

        val visualAcuityList = mutableListOf<EyeMeasurement>()
        val refractionList = mutableListOf<EyeRefractionPower>()
        var iopPressure: EyePressure? = null
        var anteriorFindings: String? = null
        var posteriorFindings: String? = null
        var clinicalImpression: String? = null
        val recommendations = mutableListOf<String>()

        var rightEyeVa: EyeMeasurement? = null
        var leftEyeVa: EyeMeasurement? = null
        var rightEyeRef: EyeRefractionPower? = null
        var leftEyeRef: EyeRefractionPower? = null

        var rightIop: String? = null
        var leftIop: String? = null
        var tonometerMethod: String? = null

        for (line in lines) {
            val lower = line.lowercase(Locale.ROOT)

            // Skip slogans or courtesy tokens
            if (lower.contains("happiness") || lower.contains("wishing you") || lower.contains("speedy recovery")) {
                continue
            }

            // 1. Visual Acuity (VA)
            if (lower.contains("visual acuity") || lower.contains("va:") || lower.contains("v/a") ||
                lower.startsWith("re:") || lower.startsWith("le:") || lower.startsWith("od:") || lower.startsWith("os:")
            ) {
                // Check for inline Right / Left readings
                val reMatch = Regex("""(?:re|od|right(?:\s*eye)?)\s*[:\-]?\s*([62]0?/\d{1,3}[A-Za-z0-9\s/]*)""", RegexOption.IGNORE_CASE).find(line)
                val leMatch = Regex("""(?:le|os|left(?:\s*eye)?)\s*[:\-]?\s*([62]0?/\d{1,3}[A-Za-z0-9\s/]*)""", RegexOption.IGNORE_CASE).find(line)

                if (reMatch != null) {
                    val rawVal = reMatch.groupValues[1].trim()
                    val dist = SNELLEN_REGEX.find(rawVal)?.value
                    val near = NEAR_VISION_REGEX.find(rawVal)?.value ?: NEAR_VISION_REGEX.find(line)?.value
                    rightEyeVa = EyeMeasurement("Right Eye (OD)", distanceVision = dist, nearVision = near)
                }

                if (leMatch != null) {
                    val rawVal = leMatch.groupValues[1].trim()
                    val dist = SNELLEN_REGEX.find(rawVal)?.value
                    val near = NEAR_VISION_REGEX.find(rawVal)?.value ?: NEAR_VISION_REGEX.find(line)?.value
                    leftEyeVa = EyeMeasurement("Left Eye (OS)", distanceVision = dist, nearVision = near)
                }
            }

            // Standalone Visual Acuity Line without explicit VA header (e.g. "RE: 6/6  LE: 6/9")
            if (rightEyeVa == null && (lower.contains("re:") || lower.contains("re ")) && SNELLEN_REGEX.containsMatchIn(line)) {
                val dist = SNELLEN_REGEX.find(line)?.value
                val near = NEAR_VISION_REGEX.find(line)?.value
                rightEyeVa = EyeMeasurement("Right Eye (OD)", distanceVision = dist, nearVision = near)
            }
            if (leftEyeVa == null && (lower.contains("le:") || lower.contains("le ")) && SNELLEN_REGEX.containsMatchIn(line)) {
                val matches = SNELLEN_REGEX.findAll(line).toList()
                val dist = if (matches.size > 1) matches[1].value else matches.firstOrNull()?.value
                val nearMatches = NEAR_VISION_REGEX.findAll(line).toList()
                val near = if (nearMatches.size > 1) nearMatches[1].value else nearMatches.firstOrNull()?.value
                leftEyeVa = EyeMeasurement("Left Eye (OS)", distanceVision = dist, nearVision = near)
            }

            // 2. Refraction / Spectacle Power (SPH, CYL, AXIS, ADD)
            if (lower.contains("sph") || lower.contains("cyl") || lower.contains("axis") || lower.contains("refraction")) {
                val sphMatch = Regex("""sph\s*[:\-]?\s*([+-]?\d+(?:\.\d{1,2})?|plano)""", RegexOption.IGNORE_CASE).find(line)
                val cylMatch = Regex("""cyl\s*[:\-]?\s*([+-]?\d+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE).find(line)
                val axisMatch = Regex("""axis\s*[:\-]?\s*(\d{1,3})""", RegexOption.IGNORE_CASE).find(line)
                val addMatch = Regex("""add\s*[:\-]?\s*([+-]?\d+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE).find(line)

                val sph = sphMatch?.groupValues?.get(1)
                val cyl = cylMatch?.groupValues?.get(1)
                val axis = axisMatch?.groupValues?.get(1)?.let { "$it°" }
                val add = addMatch?.groupValues?.get(1)

                if (sph != null || cyl != null || axis != null) {
                    val isLe = lower.contains("le") || lower.contains("os") || lower.contains("left")
                    val isRe = lower.contains("re") || lower.contains("od") || lower.contains("right")

                    if (isLe) {
                        leftEyeRef = EyeRefractionPower("Left Eye (OS)", sph, cyl, axis, add)
                    } else if (isRe) {
                        rightEyeRef = EyeRefractionPower("Right Eye (OD)", sph, cyl, axis, add)
                    } else {
                        // General refraction applicable to both or detected eye
                        if (rightEyeRef == null) {
                            rightEyeRef = EyeRefractionPower("Right Eye (OD)", sph, cyl, axis, add)
                        } else if (leftEyeRef == null) {
                            leftEyeRef = EyeRefractionPower("Left Eye (OS)", sph, cyl, axis, add)
                        }
                    }
                }
            }

            // 3. Intraocular Pressure (IOP) / Tonometry
            if (lower.contains("tonometry") || lower.contains("iop") || lower.contains("intraocular pressure") || lower.contains("nct")) {
                tonometerMethod = when {
                    lower.contains("nct") -> "Non-Contact Tonometry (NCT)"
                    lower.contains("applanation") || lower.contains("at") -> "Goldmann Applanation Tonometry"
                    else -> "Tonometry"
                }

                val iopMatches = Regex("""(\d{1,2})\s*(?:mm\s*hg)?""", RegexOption.IGNORE_CASE).findAll(line).map { "${it.groupValues[1]} mmHg" }.toList()
                if (iopMatches.size >= 2) {
                    rightIop = iopMatches[0]
                    leftIop = iopMatches[1]
                } else if (iopMatches.size == 1) {
                    val valStr = iopMatches[0]
                    if (lower.contains("le") || lower.contains("os")) {
                        leftIop = valStr
                    } else {
                        rightIop = valStr
                    }
                }
            }

            // 4. Slit Lamp Examination (Anterior Segment)
            if (lower.contains("slit lamp") || lower.contains("anterior segment") || lower.contains("cornea:") || lower.contains("lens:")) {
                val content = line.replace(Regex("""^(?:slit\s*lamp(?:\s*examination)?|anterior\s*segment)\s*[:\-]?\s*""", RegexOption.IGNORE_CASE), "").trim()
                if (content.isNotBlank() && content.length > 3) {
                    anteriorFindings = content
                }
            }

            // 5. Fundus Examination (Posterior Segment)
            if (lower.contains("fundus") || lower.contains("posterior segment") || lower.contains("retina:") || lower.contains("optic disc")) {
                val content = line.replace(Regex("""^(?:fundus(?:\s*examination)?|posterior\s*segment)\s*[:\-]?\s*""", RegexOption.IGNORE_CASE), "").trim()
                if (content.isNotBlank() && content.length > 3) {
                    posteriorFindings = content
                }
            }

            // 6. Clinical Impression / Diagnosis
            if (lower.startsWith("impression:") || lower.startsWith("diagnosis:") || lower.startsWith("dx:") ||
                lower.startsWith("clinical impression:")
            ) {
                val diag = line.substringAfter(":").trim()
                if (diag.isNotBlank()) {
                    clinicalImpression = diag
                }
            }

            // 7. Advice / Recommendations
            if (lower.startsWith("advice:") || lower.startsWith("plan:") || lower.contains("spectacles prescribed") ||
                lower.contains("review after") || lower.contains("review on") || lower.contains("follow up")
            ) {
                val advice = line.replace(Regex("""^(?:advice|plan|recommendations?)\s*[:\-]?\s*""", RegexOption.IGNORE_CASE), "").trim()
                if (advice.isNotBlank() && advice.length > 3 && !advice.contains("suture removal")) {
                    recommendations.add(advice)
                }
            }
        }

        rightEyeVa?.let { visualAcuityList.add(it) }
        leftEyeVa?.let { visualAcuityList.add(it) }

        rightEyeRef?.let { refractionList.add(it) }
        leftEyeRef?.let { refractionList.add(it) }

        if (rightIop != null || leftIop != null) {
            iopPressure = EyePressure(rightIop, leftIop, tonometerMethod)
        }

        return EyeReportDetails(
            visualAcuity = visualAcuityList,
            refraction = refractionList,
            intraocularPressure = iopPressure,
            anteriorSegmentFindings = anteriorFindings,
            posteriorSegmentFindings = posteriorFindings,
            clinicalImpression = clinicalImpression,
            recommendations = recommendations,
            rawTextSnippet = rawText.take(1500)
        )
    }
}
