package com.mediguard.app.data.remote

import android.content.Context
import android.os.Build
import android.util.Log
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.TimeZone
import java.util.UUID

object LoginActivityTracker {
    private const val TAG = "LoginActivityTracker"
    private const val PREFS_NAME = "mediguard_session_prefs"
    private const val KEY_SESSION_ID = "active_session_id"

    fun getOrCreateSessionId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        var sessionId = prefs.getString(KEY_SESSION_ID, null)
        if (sessionId.isNullOrBlank()) {
            sessionId = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_SESSION_ID, sessionId).apply()
        }
        return sessionId
    }

    fun rotateSessionId(context: Context): String {
        val newSessionId = UUID.randomUUID().toString()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SESSION_ID, newSessionId)
            .apply()
        return newSessionId
    }

    suspend fun recordLogin(context: Context) = withContext(Dispatchers.IO) {
        try {
            val sessionUser = SupabaseService.client.auth.currentSessionOrNull()?.user ?: return@withContext
            val sessionId = getOrCreateSessionId(context)

            val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})".take(100)
            val city = TimeZone.getDefault().id.take(100)

            val params = buildJsonObject {
                put("p_session_id", sessionId)
                put("p_event_type", "LOGIN")
                put("p_platform", "Android")
                put("p_device_info", deviceInfo)
                put("p_city", city)
            }

            SupabaseService.client.postgrest.rpc("record_login_activity", params)
            Log.d(TAG, "Recorded LOGIN for user ${sessionUser.id}, session $sessionId")
            try {
                com.mediguard.app.util.UserActivityTracker.recordEvent(
                    userId = sessionUser.id,
                    eventType = "LOGIN",
                    title = "User Logged In",
                    details = "$deviceInfo • $city"
                )
            } catch (_: Exception) {}
        } catch (e: Exception) {
            Log.w(TAG, "Failed to record login event: ${e.message}")
        }
    }

    suspend fun recordLogout(context: Context) = withContext(Dispatchers.IO) {
        try {
            val sessionUser = SupabaseService.client.auth.currentSessionOrNull()?.user ?: return@withContext
            val sessionId = getOrCreateSessionId(context)

            val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})".take(100)
            val city = TimeZone.getDefault().id.take(100)

            val params = buildJsonObject {
                put("p_session_id", sessionId)
                put("p_event_type", "LOGOUT")
                put("p_platform", "Android")
                put("p_device_info", deviceInfo)
                put("p_city", city)
            }

            SupabaseService.client.postgrest.rpc("record_login_activity", params)
            Log.d(TAG, "Recorded LOGOUT for user ${sessionUser.id}, session $sessionId")
            try {
                com.mediguard.app.util.UserActivityTracker.recordEvent(
                    userId = sessionUser.id,
                    eventType = "LOGOUT",
                    title = "User Logged Out",
                    details = "$deviceInfo • $city"
                )
            } catch (_: Exception) {}
        } catch (e: Exception) {
            Log.w(TAG, "Failed to record logout event: ${e.message}")
        } finally {
            rotateSessionId(context)
        }
    }
}
