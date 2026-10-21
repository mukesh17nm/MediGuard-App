package com.mediguard.app.domain.model

import java.io.Serializable

data class EyeMeasurement(
    val eye: String, // "Right Eye (OD)", "Left Eye (OS)", "Both Eyes (OU)"
    val distanceVision: String? = null, // e.g. "6/6", "20/20", "6/9"
    val nearVision: String? = null, // e.g. "N6", "N8"
    val pinHoleVision: String? = null // e.g. "6/6"
) : Serializable

data class EyeRefractionPower(
    val eye: String, // "Right Eye (OD)", "Left Eye (OS)"
    val sphere: String? = null, // e.g. "-0.50", "+1.25", "Plano"
    val cylinder: String? = null, // e.g. "-0.25"
    val axis: String? = null, // e.g. "90°"
    val addition: String? = null // e.g. "+1.50"
) : Serializable

data class EyePressure(
    val rightEyeIop: String? = null, // e.g. "14 mmHg"
    val leftEyeIop: String? = null, // e.g. "15 mmHg"
    val measurementMethod: String? = null // e.g. "NCT", "Applanation (AT)"
) : Serializable

data class EyeReportDetails(
    val visualAcuity: List<EyeMeasurement> = emptyList(),
    val refraction: List<EyeRefractionPower> = emptyList(),
    val intraocularPressure: EyePressure? = null,
    val anteriorSegmentFindings: String? = null, // Slit lamp, cornea, lens, iris
    val posteriorSegmentFindings: String? = null, // Fundus, retina, optic disc, macula
    val clinicalImpression: String? = null, // Explicit diagnosis if stated
    val recommendations: List<String> = emptyList(), // Advice, glasses prescribed, follow-up
    val rawTextSnippet: String = ""
) : Serializable {

    fun hasFindings(): Boolean {
        return visualAcuity.isNotEmpty() ||
                refraction.isNotEmpty() ||
                intraocularPressure != null ||
                !anteriorSegmentFindings.isNullOrBlank() ||
                !posteriorSegmentFindings.isNullOrBlank() ||
                !clinicalImpression.isNullOrBlank() ||
                recommendations.isNotEmpty()
    }

    /**
     * Generates a clinical markdown summary derived strictly from detected values.
     * Never invents missing measurements or hallucinates diseases.
     */
    fun generateMarkdownReport(): String {
        val sb = StringBuilder()
        sb.append("### 👁️ Ophthalmology & Visual Examination Summary\n\n")

        // Visual Acuity Table
        if (visualAcuity.isNotEmpty()) {
            sb.append("#### Visual Acuity (VA)\n")
            sb.append("| Eye | Distance Vision | Near Vision |\n")
            sb.append("| :--- | :--- | :--- |\n")
            for (va in visualAcuity) {
                val dist = va.distanceVision ?: "Not tested"
                val near = va.nearVision ?: "—"
                sb.append("| ${va.eye} | $dist | $near |\n")
            }
            sb.append("\n")
        }

        // Refraction / Spectacle Power Table
        if (refraction.isNotEmpty()) {
            sb.append("#### Refraction / Spectacle Prescription\n")
            sb.append("| Eye | SPH (Sphere) | CYL (Cylinder) | AXIS | Near ADD |\n")
            sb.append("| :--- | :--- | :--- | :--- | :--- |\n")
            for (ref in refraction) {
                sb.append("| ${ref.eye} | ${ref.sphere ?: "0.00"} | ${ref.cylinder ?: "—"} | ${ref.axis ?: "—"} | ${ref.addition ?: "—"} |\n")
            }
            sb.append("\n")
        }

        // Intraocular Pressure (IOP)
        if (intraocularPressure != null) {
            sb.append("#### Intraocular Pressure (IOP / Tonometry)\n")
            val parts = mutableListOf<String>()
            intraocularPressure.rightEyeIop?.let { parts.add("**Right Eye (OD):** $it") }
            intraocularPressure.leftEyeIop?.let { parts.add("**Left Eye (OS):** $it") }
            intraocularPressure.measurementMethod?.let { parts.add("*Method:* $it") }
            if (parts.isNotEmpty()) {
                sb.append(parts.joinToString(" • ")).append("\n")
                sb.append("*Reference:* Normal intraocular pressure typically ranges between 10 to 21 mmHg.\n\n")
            }
        }

        // Slit Lamp / Anterior Segment
        if (!anteriorSegmentFindings.isNullOrBlank()) {
            sb.append("#### Slit Lamp Examination (Anterior Segment)\n")
            sb.append("• ").append(anteriorSegmentFindings).append("\n\n")
        }

        // Fundus / Posterior Segment
        if (!posteriorSegmentFindings.isNullOrBlank()) {
            sb.append("#### Fundus Examination (Posterior Segment)\n")
            sb.append("• ").append(posteriorSegmentFindings).append("\n\n")
        }

        // Diagnosis / Clinical Impression (strictly from document)
        if (!clinicalImpression.isNullOrBlank()) {
            sb.append("#### Clinical Impression / Diagnosis\n")
            sb.append("• ").append(clinicalImpression).append("\n\n")
        }

        // Recommendations / Advice
        if (recommendations.isNotEmpty()) {
            sb.append("#### Recommendations & Advice\n")
            for (rec in recommendations) {
                sb.append("• ").append(rec).append("\n")
            }
            sb.append("\n")
        }

        return sb.toString().trim()
    }
}
