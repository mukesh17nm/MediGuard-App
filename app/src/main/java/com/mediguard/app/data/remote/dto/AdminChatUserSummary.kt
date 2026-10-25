package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AdminChatUserSummary(
    @SerialName("user_id") val userId: String,
    @SerialName("message_count") val messageCount: Long = 0,
    @SerialName("last_message_at") val lastMessageAt: String? = null,
    @SerialName("last_message_preview") val lastMessagePreview: String? = null,
    var userDisplayName: String? = null,
    var userEmail: String? = null
)
