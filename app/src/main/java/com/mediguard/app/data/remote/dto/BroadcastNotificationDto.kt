package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class BroadcastNotificationDto(
    @SerialName("id") val id: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("title") val title: String,
    @SerialName("message") val message: String,
    @SerialName("category") val category: String = "GENERAL", // IMPORTANT, MAINTENANCE, NEW_FEATURE, REMINDER, GENERAL
    @SerialName("target_audience") val targetAudience: String = "ALL", // ALL, PATIENTS, ADMINS
    @SerialName("scheduled_at") val scheduledAt: String? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("status") val status: String = "SENT", // SENT, SCHEDULED, DRAFT
    @SerialName("created_at") val createdAt: String? = null,
    var isRead: Boolean = false
)
