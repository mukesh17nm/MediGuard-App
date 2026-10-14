package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.mediguard.app.data.local.entity.MedicineEntity

@Serializable
data class MedicineDto(
    @SerialName("id") val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("name") val name: String,
    @SerialName("strength") val strength: String,
    @SerialName("dose") val dose: String,
    @SerialName("unit") val unit: String,
    @SerialName("frequency") val frequency: String,
    @SerialName("start_date") val startDate: Long,
    @SerialName("end_date") val endDate: Long? = null,
    @SerialName("instructions") val instructions: String,
    @SerialName("notes") val notes: String? = null,
    @SerialName("reminders_enabled") val remindersEnabled: Boolean,
    @SerialName("status") val status: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null
) {
    val createdAtEpochMs: Long get() = parseIsoToEpochMs(createdAt)
    val updatedAtEpochMs: Long get() = parseIsoToEpochMs(updatedAt)
    val deletedAtEpochMs: Long? get() = deletedAt?.let { parseIsoToEpochMs(it) }

    companion object {
        private fun parseIsoToEpochMs(iso: String): Long {
            return try {
                java.time.Instant.parse(iso).toEpochMilli()
            } catch (_: Exception) {
                // In case already epoch millis as string or malformed
                iso.toLongOrNull() ?: System.currentTimeMillis()
            }
        }
    }
}

fun MedicineEntity.toDto() = MedicineDto(
    id = id,
    userId = userId,
    name = name,
    strength = strength,
    dose = dose,
    unit = unit,
    frequency = frequency,
    startDate = startDate,
    endDate = endDate,
    instructions = instructions,
    notes = notes,
    remindersEnabled = remindersEnabled,
    status = status,
    createdAt = java.time.Instant.ofEpochMilli(createdAt).toString(),
    updatedAt = java.time.Instant.ofEpochMilli(updatedAt).toString(),
    deletedAt = deletedAt?.let { java.time.Instant.ofEpochMilli(it).toString() }
)

fun MedicineDto.toEntity(syncStatus: String = "SYNCED") = MedicineEntity(
    id = id,
    userId = userId,
    name = name,
    strength = strength,
    dose = dose,
    unit = unit,
    frequency = frequency,
    startDate = startDate,
    endDate = endDate,
    instructions = instructions,
    notes = notes,
    remindersEnabled = remindersEnabled,
    status = status,
    syncStatus = syncStatus,
    createdAt = createdAtEpochMs,
    updatedAt = updatedAtEpochMs,
    deletedAt = deletedAtEpochMs
)
