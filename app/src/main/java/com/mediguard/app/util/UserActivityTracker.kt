package com.mediguard.app.util

import android.util.Log
import com.mediguard.app.data.remote.SupabaseService
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant
import java.util.UUID

@Serializable
data class UserActivityRecord(
    @SerialName("id") val id: String = UUID.randomUUID().toString(),
    @SerialName("user_id") val userId: String,
    @SerialName("event_type") val eventType: String,
    @SerialName("title") val title: String,
    @SerialName("details") val details: String? = null,
    @SerialName("created_at") val createdAt: String = Instant.now().toString()
)

object UserActivityTracker {
    private const val TAG = "UserActivityTracker"

    suspend fun recordEvent(
        userId: String,
        eventType: String,
        title: String,
        details: String? = null
    ) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || userId == "guest") return@withContext
        try {
            val record = UserActivityRecord(
                userId = userId,
                eventType = eventType,
                title = title,
                details = details
            )
            SupabaseService.client.postgrest["user_activity_logs"].insert(record)
            Log.d(TAG, "Recorded $eventType for user $userId: $title")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to record $eventType: ${e.message}")
        }
    }
}
