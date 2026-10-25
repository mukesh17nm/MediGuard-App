package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import com.mediguard.app.data.local.entity.MessageEntity

@Serializable
data class MessageDto(
    @SerialName("id") val id: String = java.util.UUID.randomUUID().toString(),
    @SerialName("user_id") val userId: String,
    @SerialName("content") val content: String,
    @SerialName("is_from_user") val isFromUser: Boolean,
    @SerialName("created_at") val createdAt: String? = null,
    @Transient val timestamp: Long? = null
)

fun MessageEntity.toDto() = MessageDto(
    id = java.util.UUID.nameUUIDFromBytes("${userId}_${timestamp}_${isFromUser}".toByteArray()).toString(),
    userId = userId,
    content = content,
    isFromUser = isFromUser,
    createdAt = java.time.Instant.ofEpochMilli(timestamp).toString(),
    timestamp = timestamp
)

fun MessageDto.toEntity(syncStatus: String = "SYNCED") = MessageEntity(
    id = 0, // Auto-generated in Room
    userId = userId,
    content = content,
    isFromUser = isFromUser,
    timestamp = timestamp ?: (createdAt?.let { 
        try { java.time.Instant.parse(it).toEpochMilli() } catch (_: Exception) { null } 
    } ?: System.currentTimeMillis()),
    syncStatus = syncStatus
)
