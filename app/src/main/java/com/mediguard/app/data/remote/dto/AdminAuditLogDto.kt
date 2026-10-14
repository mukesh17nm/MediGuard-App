package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class AdminAuditLogDto(
    @SerialName("id") val id: String? = null,
    @SerialName("admin_id") val adminId: String? = null,
    @SerialName("action") val action: String, // ROLE_CHANGE, SUSPENSION, REACTIVATION, BROADCAST_SENT, FEEDBACK_STATUS_CHANGE
    @SerialName("target_user_id") val targetUserId: String? = null,
    @SerialName("details") val details: JsonElement? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("admin_email") val adminEmail: String? = null,
    @SerialName("target_email") val targetEmail: String? = null
) {
    val detailsFormatted: String?
        get() = when (val d = details) {
            null -> null
            is JsonPrimitive -> d.contentOrNull
            is JsonObject -> d.entries.joinToString(", ") { entry ->
                val valueStr = runCatching { entry.value.jsonPrimitive.contentOrNull }.getOrNull() ?: entry.value.toString()
                "${entry.key}: $valueStr"
            }
            else -> d.toString()
        }
}
