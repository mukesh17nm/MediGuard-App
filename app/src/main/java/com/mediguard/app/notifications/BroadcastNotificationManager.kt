package com.mediguard.app.notifications

import android.content.Context
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object BroadcastNotificationManager {
    private const val PREFS_NAME = "mediguard_broadcast_prefs"
    private const val KEY_ALERTED_IDS = "alerted_broadcast_ids"

    suspend fun checkAndDeliverBroadcasts(context: Context) = withContext(Dispatchers.IO) {
        try {
            val session = SupabaseService.client.auth.currentSessionOrNull() ?: return@withContext
            val userId = session.user?.id ?: return@withContext

            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val userKeyAlerted = "alerted_broadcast_ids_$userId"
            val alertedIds = prefs.getStringSet(userKeyAlerted, emptySet())?.toMutableSet() ?: mutableSetOf()

            val broadcasts = SupabaseService.client.postgrest["broadcast_notifications"]
                .select {
                    filter {
                        eq("status", "SENT")
                    }
                    order("created_at", order = Order.DESCENDING)
                    limit(15)
                }
                .decodeList<BroadcastNotificationDto>()

            val helper = NotificationHelper(context)
            var newAlertDelivered = false

            // If a broadcast was deleted by an admin or expired, dismiss its system notification immediately
            val activeNotifIds = broadcasts.mapNotNull { it.id }.toSet()
            val notifManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            val staleIds = alertedIds.filter { !activeNotifIds.contains(it) }
            if (staleIds.isNotEmpty()) {
                for (staleId in staleIds) {
                    notifManager?.cancel(Math.abs(staleId.hashCode()))
                    alertedIds.remove(staleId)
                }
                prefs.edit().putStringSet(userKeyAlerted, alertedIds).apply()
            }

            // Check for expired broadcasts and dismiss from tray
            val expiredBroadcastIds = broadcasts.filter { isNotificationExpired(it.expiresAt) }.mapNotNull { it.id }.toSet()
            if (expiredBroadcastIds.isNotEmpty()) {
                for (expId in expiredBroadcastIds) {
                    if (alertedIds.contains(expId)) {
                        notifManager?.cancel(Math.abs(expId.hashCode()))
                        alertedIds.remove(expId)
                    }
                }
                prefs.edit().putStringSet(userKeyAlerted, alertedIds).apply()
            }

            for (b in broadcasts) {
                val notifId = b.id ?: continue
                if (alertedIds.contains(notifId)) continue
                if (b.createdBy == userId) continue
                if (isNotificationExpired(b.expiresAt)) continue

                val audience = b.targetAudience.trim()
                // Alert if broadcast is for ALL, PATIENTS, or targeted specifically to this individual user
                val isTargetedToThisUser = audience.equals("ALL", ignoreCase = true) ||
                    audience.equals("PATIENTS", ignoreCase = true) ||
                    audience.equals(userId, ignoreCase = true) ||
                    audience.equals("USER:$userId", ignoreCase = true) ||
                    audience.contains(userId, ignoreCase = true)

                if (isTargetedToThisUser) {
                    withContext(Dispatchers.Main) {
                        helper.showBroadcastNotification(
                            title = b.title,
                            message = b.message,
                            category = b.category,
                            notifId = Math.abs(notifId.hashCode())
                        )
                    }
                    alertedIds.add(notifId)
                    newAlertDelivered = true
                }
            }

            if (newAlertDelivered) {
                prefs.edit().putStringSet(userKeyAlerted, alertedIds).apply()
            }
        } catch (e: Exception) {
            android.util.Log.e("BroadcastNotifManager", "Error checking broadcast notifications: ${e.message}")
        }
    }

    fun isNotificationExpired(expiresAt: String?): Boolean {
        if (expiresAt.isNullOrBlank()) return false
        return try {
            val expiryMillis = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                java.time.Instant.parse(expiresAt).toEpochMilli()
            } else {
                java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).parse(expiresAt)?.time ?: return false
            }
            System.currentTimeMillis() > expiryMillis
        } catch (_: Exception) {
            false
        }
    }
}
