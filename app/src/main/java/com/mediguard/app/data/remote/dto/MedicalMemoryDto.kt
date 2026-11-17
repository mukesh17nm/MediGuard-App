package com.mediguard.app.data.remote.dto

import com.mediguard.app.data.local.entity.MedicalMemoryEntity
import com.mediguard.app.data.local.entity.MedicalMemorySummaryEntity
import com.mediguard.app.domain.medicalmemory.MedicalMemoryCategory
import com.mediguard.app.domain.medicalmemory.MedicalMemoryItem
import com.mediguard.app.domain.medicalmemory.MedicalMemorySourceType
import com.mediguard.app.domain.medicalmemory.MedicalMemoryVerificationStatus
import com.mediguard.app.domain.medicalmemory.PatientMedicalMemorySummary
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val json = Json { ignoreUnknownKeys = true; isLenient = true }

@Serializable
data class MedicalMemoryDto(
    val id: String,
    @SerialName("user_id") val userId: String,
    val category: String,
    val title: String,
    @SerialName("memory_content") val memoryContent: Map<String, String> = emptyMap(),
    @SerialName("source_type") val sourceType: String,
    @SerialName("source_id") val sourceId: String? = null,
    val confidence: Float = 1.0f,
    @SerialName("verification_status") val verificationStatus: String,
    @SerialName("recorded_at") val recordedAt: String? = null,
    @SerialName("effective_date") val effectiveDate: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
data class MedicalMemorySummaryDto(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("summary_content") val summaryContent: Map<String, String> = emptyMap(),
    @SerialName("summary_markdown") val summaryMarkdown: String,
    @SerialName("summary_version") val summaryVersion: Int = 1,
    @SerialName("generated_at") val generatedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

// --- MAPPERS ---

fun MedicalMemoryEntity.toDomain(): MedicalMemoryItem {
    val contentMap = runCatching {
        json.decodeFromString<Map<String, String>>(contentJson)
    }.getOrDefault(emptyMap())

    val cat = runCatching { MedicalMemoryCategory.valueOf(category) }.getOrDefault(MedicalMemoryCategory.OTHER)
    val src = runCatching { MedicalMemorySourceType.valueOf(sourceType) }.getOrDefault(MedicalMemorySourceType.CHAT_CONVERSATION)
    val ver = runCatching { MedicalMemoryVerificationStatus.valueOf(verificationStatus) }.getOrDefault(MedicalMemoryVerificationStatus.USER_REPORTED)

    return MedicalMemoryItem(
        id = id,
        userId = userId,
        category = cat,
        title = title,
        content = contentMap,
        sourceType = src,
        sourceId = sourceId,
        confidence = confidence,
        verificationStatus = ver,
        recordedAt = recordedAt,
        effectiveDate = effectiveDate,
        updatedAt = updatedAt,
        isActive = isActive,
        deletedAt = deletedAt,
        syncStatus = syncStatus
    )
}

fun MedicalMemoryItem.toEntity(syncStatusOverride: String? = null): MedicalMemoryEntity {
    val jsonContent = json.encodeToString(kotlinx.serialization.serializer(), content)
    return MedicalMemoryEntity(
        id = id,
        userId = userId,
        category = category.name,
        title = title,
        contentJson = jsonContent,
        sourceType = sourceType.name,
        sourceId = sourceId,
        confidence = confidence,
        verificationStatus = verificationStatus.name,
        recordedAt = recordedAt,
        effectiveDate = effectiveDate,
        updatedAt = updatedAt,
        isActive = isActive,
        deletedAt = deletedAt,
        syncStatus = syncStatusOverride ?: syncStatus
    )
}

fun MedicalMemoryItem.toDto(): MedicalMemoryDto {
    return MedicalMemoryDto(
        id = id,
        userId = userId,
        category = category.name,
        title = title,
        memoryContent = content,
        sourceType = sourceType.name,
        sourceId = sourceId,
        confidence = confidence,
        verificationStatus = verificationStatus.name,
        recordedAt = java.time.Instant.ofEpochMilli(recordedAt).toString(),
        effectiveDate = effectiveDate,
        updatedAt = java.time.Instant.ofEpochMilli(updatedAt).toString(),
        isActive = isActive,
        deletedAt = deletedAt?.let { java.time.Instant.ofEpochMilli(it).toString() }
    )
}

fun MedicalMemoryDto.toDomain(syncStatus: String = "SYNCED"): MedicalMemoryItem {
    val cat = runCatching { MedicalMemoryCategory.valueOf(category) }.getOrDefault(MedicalMemoryCategory.OTHER)
    val src = runCatching { MedicalMemorySourceType.valueOf(sourceType) }.getOrDefault(MedicalMemorySourceType.CHAT_CONVERSATION)
    val ver = runCatching { MedicalMemoryVerificationStatus.valueOf(verificationStatus) }.getOrDefault(MedicalMemoryVerificationStatus.USER_REPORTED)
    val recMs = recordedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: System.currentTimeMillis()
    val updMs = updatedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: System.currentTimeMillis()
    val delMs = deletedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() }

    return MedicalMemoryItem(
        id = id,
        userId = userId,
        category = cat,
        title = title,
        content = memoryContent,
        sourceType = src,
        sourceId = sourceId,
        confidence = confidence,
        verificationStatus = ver,
        recordedAt = recMs,
        effectiveDate = effectiveDate ?: java.time.LocalDate.now().toString(),
        updatedAt = updMs,
        isActive = isActive,
        deletedAt = delMs,
        syncStatus = syncStatus
    )
}

fun MedicalMemorySummaryDto.toDomain(syncStatus: String = "SYNCED"): PatientMedicalMemorySummary {
    val genMs = generatedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: System.currentTimeMillis()
    val updMs = updatedAt?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull() } ?: System.currentTimeMillis()

    return PatientMedicalMemorySummary(
        id = id,
        userId = userId,
        summaryMarkdown = summaryMarkdown,
        structuredContent = summaryContent,
        version = summaryVersion,
        generatedAt = genMs,
        updatedAt = updMs,
        syncStatus = syncStatus
    )
}

fun MedicalMemorySummaryEntity.toDomain(): PatientMedicalMemorySummary {
    val contentMap = runCatching {
        json.decodeFromString<Map<String, String>>(summaryJson)
    }.getOrDefault(emptyMap())

    return PatientMedicalMemorySummary(
        id = id,
        userId = userId,
        summaryMarkdown = summaryMarkdown,
        structuredContent = contentMap,
        version = version,
        generatedAt = generatedAt,
        updatedAt = updatedAt,
        syncStatus = syncStatus
    )
}

fun PatientMedicalMemorySummary.toEntity(syncStatusOverride: String? = null): MedicalMemorySummaryEntity {
    val jsonContent = json.encodeToString(kotlinx.serialization.serializer(), structuredContent)
    return MedicalMemorySummaryEntity(
        id = id,
        userId = userId,
        summaryMarkdown = summaryMarkdown,
        summaryJson = jsonContent,
        version = version,
        generatedAt = generatedAt,
        updatedAt = updatedAt,
        syncStatus = syncStatusOverride ?: syncStatus
    )
}

fun PatientMedicalMemorySummary.toDto(): MedicalMemorySummaryDto {
    return MedicalMemorySummaryDto(
        id = id,
        userId = userId,
        summaryContent = structuredContent,
        summaryMarkdown = summaryMarkdown,
        summaryVersion = version,
        generatedAt = java.time.Instant.ofEpochMilli(generatedAt).toString(),
        updatedAt = java.time.Instant.ofEpochMilli(updatedAt).toString()
    )
}
