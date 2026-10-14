package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.mediguard.app.data.local.entity.DoseHistoryEntity

@Serializable
data class DoseHistoryDto(
    @SerialName("id") val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("medicine_id") val medicineId: String,
    @SerialName("schedule_id") val scheduleId: String?,
    @SerialName("scheduled_time_ms") val scheduledTimeMs: Long,
    @SerialName("actual_action_time_ms") val actualActionTimeMs: Long?,
    @SerialName("status") val status: String,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
) {
    val createdAtEpochMs: Long get() = parseIsoToEpochMs(createdAt)
    val updatedAtEpochMs: Long get() = parseIsoToEpochMs(updatedAt)

    companion object {
        private fun parseIsoToEpochMs(iso: String?): Long {
            if (iso.isNullOrBlank()) return System.currentTimeMillis()
            return try {
                java.time.Instant.parse(iso).toEpochMilli()
            } catch (_: Exception) {
                iso.toLongOrNull() ?: System.currentTimeMillis()
            }
        }
    }
}

fun DoseHistoryEntity.toDto() = DoseHistoryDto(
    id = id,
    userId = userId,
    medicineId = medicineId,
    scheduleId = scheduleId,
    scheduledTimeMs = scheduledTimeMs,
    actualActionTimeMs = actualActionTimeMs,
    status = status,
    createdAt = java.time.Instant.ofEpochMilli(createdAt).toString(),
    updatedAt = java.time.Instant.ofEpochMilli(updatedAt).toString()
)

fun DoseHistoryDto.toEntity(syncStatus: String = "SYNCED") = DoseHistoryEntity(
    id = id,
    userId = userId,
    medicineId = medicineId,
    scheduleId = scheduleId,
    scheduledTimeMs = scheduledTimeMs,
    actualActionTimeMs = actualActionTimeMs,
    status = status,
    syncStatus = syncStatus,
    createdAt = createdAtEpochMs,
    updatedAt = updatedAtEpochMs
)
