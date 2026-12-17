package com.mediguard.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mediguard.app.data.remote.SupabaseService
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Dedicated exported BroadcastReceiver strictly for trusted system lifecycle broadcasts
 * (boot completion, package upgrade, manual time changes, and timezone changes).
 *
 * Internal dose actions (Taken, Snooze, Skip, Missed, Alarm) are isolated inside the
 * non-exported [ReminderReceiver] to prevent third-party broadcast spoofing.
 */
class BootReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (!isSystemRescheduleAction(action)) {
            android.util.Log.w(TAG, "Ignored non-system broadcast action: $action")
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val reminderManager = ReminderManager(context)
                val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
                if (!currentUserId.isNullOrBlank()) {
                    reminderManager.rescheduleUserActiveReminders(currentUserId)
                } else {
                    reminderManager.rescheduleAllActiveRemindersSuspend()
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Error restoring reminders on system event ($action): ${e.message}")
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootReminderReceiver"

        val SYSTEM_RESCHEDULE_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            "android.intent.action.TIME_SET",
            Intent.ACTION_TIMEZONE_CHANGED
        )

        fun isSystemRescheduleAction(action: String?): Boolean {
            return action != null && action in SYSTEM_RESCHEDULE_ACTIONS
        }
    }
}
