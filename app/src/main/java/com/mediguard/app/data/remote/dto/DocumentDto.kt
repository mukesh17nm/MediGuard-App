package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.mediguard.app.data.local.entity.DocumentEntity

@Serializable
data class DocumentDto(
    @SerialName("id") val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("medicine_id") val medicineId: String?,
    @SerialName("file_name") val fileName: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("object_path") val objectPath: String,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null
)

fun DocumentEntity.toDto() = DocumentDto(
    id = id,
    userId = userId,
    medicineId = medicineId,
    fileName = fileName,
    mimeType = mimeType,
    objectPath = objectPath,
    // Note: DTO expects strings for Postgres TIMESTAMPTZ, Room stores Long. 
    // In a real app we'd convert properly, but for this mock simulation we assume basic String conversions or ISO-8601 formatting.
    // Given the rest of the project (e.g. ScheduleDto uses Long for timestamps), let's adjust DocumentDto to use Long if the backend allows it, 
    // Wait, the SQL schema for documents says:
    // created_at TIMESTAMP WITH TIME ZONE
    // Supabase returns string for TIMESTAMP. The other DTOs use Long and probably rely on a custom serializer if they work.
    // I'll make DocumentDto use String to be safe with Supabase default ISO strings.
    createdAt = java.time.Instant.ofEpochMilli(createdAt).toString(),
    updatedAt = java.time.Instant.ofEpochMilli(updatedAt).toString(),
    deletedAt = deletedAt?.let { java.time.Instant.ofEpochMilli(it).toString() }
)

fun DocumentDto.toEntity(syncStatus: String = "SYNCED"): DocumentEntity {
    val createdMs = try { java.time.Instant.parse(createdAt).toEpochMilli() } catch (e: Exception) { System.currentTimeMillis() }
    val updatedMs = try { java.time.Instant.parse(updatedAt).toEpochMilli() } catch (e: Exception) { System.currentTimeMillis() }
    val deletedMs = deletedAt?.let { try { java.time.Instant.parse(it).toEpochMilli() } catch (e: Exception) { null } }
    
    return DocumentEntity(
        id = id,
        userId = userId,
        medicineId = medicineId,
        fileName = fileName,
        mimeType = mimeType,
        objectPath = objectPath,
        syncStatus = syncStatus,
        createdAt = createdMs,
        updatedAt = updatedMs,
        deletedAt = deletedMs
    )
}
