package com.mediguard.app.domain.model

import java.io.Serializable

enum class FieldConfidence {
    HIGH,
    MEDIUM,
    LOW
}

data class ExtractedMedicine(
    val id: String = java.util.UUID.randomUUID().toString(),
    var medicineName: String,
    var strength: String? = null,
    var dosage: String? = null,
    var dosageUnit: String? = null,
    var route: String? = null,
    var frequency: String? = null,
    var duration: String? = null,
    var startDate: Long? = null,
    var endDate: Long? = null,
    var mealInstructions: String? = null,
    var specialInstructions: String? = null,
    var uses: String? = null,
    var warnings: String? = null,
    var reminderTimes: MutableList<String> = mutableListOf(),
    var confidence: FieldConfidence = FieldConfidence.HIGH,
    var sourceText: String = "",
    var needsConfirmation: Boolean = false,
    var isSelectedForReminder: Boolean = true
) : Serializable

data class PrescriptionSummary(
    val doctorOrClinic: String? = null,
    val patientName: String? = null,
    val prescriptionDate: String? = null,
    val prescriptionDateMs: Long? = null,
    val diagnosis: String? = null,
    val rawOcrText: String = "",
    val medicines: List<ExtractedMedicine> = emptyList(),
    val warnings: List<String> = emptyList(),
    val ipNo: String? = null,
    val department: String? = null,
    val sex: String? = null,
    val age: String? = null,
    val surgeryOrProcedure: String? = null,
    val admissionDate: String? = null,
    val dischargeDate: String? = null,
    val followUp: String? = null,
    val diagnosisMeaning: String? = null
) : Serializable
