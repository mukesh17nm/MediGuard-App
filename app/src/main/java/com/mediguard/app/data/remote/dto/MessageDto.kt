package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import com.mediguard.app.data.local.entity.MessageEntity

@Serializable
data class MessageDto(
    @SerialName("id") val id: String? = null,
    @SerialName("user_id") val userId: String,
    @SerialName("content") val content: String,
    @SerialName("is_from_user") val isFromUser: Boolean,
    @SerialName("timestamp") val timestamp: Long? = null,
    @SerialName("created_at") val createdAt: String? = null
)

fun MessageEntity.toDto() = MessageDto(
    userId = userId,
    content = content,
    isFromUser = isFromUser,
    timestamp = timestamp,
    createdAt = java.time.Instant.ofEpochMilli(timestamp).toString()
)

fun MessageDto.toEntity() = MessageEntity(
    id = 0, // Auto-generated in Room
    userId = userId,
    content = content,
    isFromUser = isFromUser,
    timestamp = timestamp ?: (createdAt?.let { 
        try { java.time.Instant.parse(it).toEpochMilli() } catch (_: Exception) { null } 
    } ?: System.currentTimeMillis())
)
