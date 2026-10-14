package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LoginActivityDto(
    @SerialName("id") val id: String? = null,
    @SerialName("session_id") val sessionId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("event_type") val eventType: String, // LOGIN, LOGOUT
    @SerialName("platform") val platform: String = "Android",
    @SerialName("device_info") val deviceInfo: String? = null,
    @SerialName("city") val city: String? = null,
    @SerialName("session_status") val sessionStatus: String = "ACTIVE", // ACTIVE, ENDED, EXPIRED
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("user_email") val userEmail: String? = null,
    @SerialName("user_name") val userName: String? = null
)
