package com.mediguard.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.domain.medicine.MedicineStatusHelper
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

class ReminderManager(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    /**
     * Checks if the app has system permission to schedule exact alarms.
     * On Android 12+ (API 31+), this requires SCHEDULE_EXACT_ALARM or USE_EXACT_ALARM.
     */
    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    /**
     * Checks if battery optimization is disabled for this app.
     */
    fun isBatteryOptimizationExempt(): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        return powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    /**
     * Directs the user to the system "Alarms & reminders" settings screen to allow exact alarms.
     */
    fun openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(intent)
            } catch (_: Exception) {
                try {
                    val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(appDetailsIntent)
                } catch (_: Exception) {
                    // Ignore fallback failure
                }
            }
        }
    }

    /**
     * Schedules a medicine reminder alarm with strict account isolation.
     */
    fun scheduleReminder(
        medicineId: String,
        timeOfDay: String,
        medicineName: String? = null,
        doseInfo: String? = null,
        forceTomorrow: Boolean = false,
        allowImmediateCatchUp: Boolean = false,
        userId: String? = null
    ): Boolean {
        val effectiveUserId = if (!userId.isNullOrBlank()) {
            userId
        } else {
            SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
        }

        val normalizedTime = com.mediguard.app.util.TimeParser.normalizeTime12H(timeOfDay)
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
            flags = Intent.FLAG_RECEIVER_FOREGROUND
            putExtra(EXTRA_MEDICINE_ID, medicineId)
            putExtra(EXTRA_TIME_OF_DAY, normalizedTime)
            putExtra(EXTRA_USER_ID, effectiveUserId)
            if (!medicineName.isNullOrBlank()) putExtra(EXTRA_MEDICINE_NAME, medicineName)
            if (!doseInfo.isNullOrBlank()) putExtra(EXTRA_DOSE_INFO, doseInfo)
        }

        val requestCode = getRequestCode(medicineId, normalizedTime, effectiveUserId)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val calendar = getCalendarForTime(timeOfDay)
        val now = System.currentTimeMillis()
        val scheduledMs = calendar.timeInMillis
        val diffFromNow = now - scheduledMs

        val triggerTimeMs = when {
            forceTomorrow -> {
                calendar.add(Calendar.DAY_OF_YEAR, 1)
                calendar.timeInMillis
            }
            allowImmediateCatchUp && diffFromNow in 0..(2 * 60 * 1000L) -> {
                now + 2000L
            }
            scheduledMs <= now -> {
                calendar.add(Calendar.DAY_OF_YEAR, 1)
                calendar.timeInMillis
            }
            else -> {
                scheduledMs
            }
        }

        // 1. Primary: AlarmClockInfo
        try {
            val showIntent = Intent(context, com.mediguard.app.ui.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra(EXTRA_MEDICINE_ID, medicineId)
                putExtra(EXTRA_USER_ID, effectiveUserId)
                putExtra(EXTRA_TIME_OF_DAY, normalizedTime)
            }
            val showPendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val clockInfo = AlarmManager.AlarmClockInfo(triggerTimeMs, showPendingIntent)
            alarmManager.setAlarmClock(clockInfo, pendingIntent)
            return true
        } catch (e: Exception) {
            android.util.Log.w("ReminderManager", "setAlarmClock failed, falling back to setExactAndAllowWhileIdle", e)
        }

        // 2. Fallback: setExactAndAllowWhileIdle
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            } else {
                alarmManager.setExact(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
            }
            true
        } catch (_: SecurityException) {
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerTimeMs,
                    pendingIntent
                )
                true
            } catch (_: Exception) {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun cancelReminder(medicineId: String, timeOfDay: String? = null, userId: String? = null) {
        val effectiveUserId = userId ?: SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: ""
        if (timeOfDay != null) {
            cancelSingleReminder(medicineId, timeOfDay, effectiveUserId)
        } else {
            // Cancel any active schedules for this medicine from Room asynchronously
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = AppDatabase.getDatabase(context)
                    val schedules = if (effectiveUserId.isNotBlank()) {
                        db.medicineDao().getSchedulesForMedicine(medicineId, effectiveUserId)
                    } else {
                        db.medicineDao().getSchedulesForMedicineLegacy(medicineId)
                    }
                    for (sched in schedules) {
                        cancelSingleReminder(medicineId, sched.timeOfDay, effectiveUserId)
                    }
                } catch (_: Exception) {}
            }

            // Also cancel standard common slots synchronously as immediate safety net
            val commonSlots = listOf(
                "08:00 AM", "01:00 PM", "08:00 PM",
                "08:00", "13:00", "20:00",
                "Morning", "Afternoon", "Night"
            )
            commonSlots.forEach { slot -> cancelSingleReminder(medicineId, slot, effectiveUserId) }

            // Also cancel legacy request code
            val legacyIntent = Intent(context, ReminderReceiver::class.java)
            val legacyPendingIntent = PendingIntent.getBroadcast(
                context,
                medicineId.hashCode() and 0x7FFFFFFF,
                legacyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(legacyPendingIntent)
        }
    }

    private fun cancelSingleReminder(medicineId: String, timeOfDay: String, userId: String = "") {
        val requestCodes = mutableListOf(
            getRequestCode(medicineId, timeOfDay, userId)
        )
        // Also cancel legacy request code without userId
        if (userId.isNotBlank()) {
            requestCodes.add(getRequestCode(medicineId, timeOfDay, ""))
        }

        for (requestCode in requestCodes) {
            // Cancel with explicit action
            val intentWithAction = Intent(context, ReminderReceiver::class.java).apply {
                action = ACTION_REMINDER_ALARM
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                intentWithAction,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()

            // Cancel show intent
            val showIntent = Intent(context, com.mediguard.app.ui.MainActivity::class.java)
            val showPendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                showIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (showPendingIntent != null) {
                alarmManager.cancel(showPendingIntent)
                showPendingIntent.cancel()
            }

            // Cancel legacy intent without action
            val legacyIntent = Intent(context, ReminderReceiver::class.java)
            val legacyPendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode,
                legacyIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (legacyPendingIntent != null) {
                alarmManager.cancel(legacyPendingIntent)
                legacyPendingIntent.cancel()
            }
        }

        // Cancel any pending smart follow-up alarms for this medicine & slot
        cancelFollowUpReminders(medicineId, timeOfDay, userId)
    }

    suspend fun cancelRemindersForUser(userId: String) {
        try {
            val db = AppDatabase.getDatabase(context)
            val medicines = db.medicineDao().getAllMedicinesForUser(userId)
            for (med in medicines) {
                cancelReminder(med.id, userId = userId)
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.cancelAll()
        } catch (e: Exception) {
            android.util.Log.w("ReminderManager", "Error cancelling reminders for user $userId: ${e.message}")
        }
    }

    fun cancelAllReminders() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val medicines = db.medicineDao().getAllActiveMedicinesWithReminders()
                for (med in medicines) {
                    cancelReminder(med.id, userId = med.userId)
                }
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
                nm.cancelAll()
            } catch (_: Exception) {
                // Ignore cancel error on logout
            }
        }
    }

    fun rescheduleAllActiveReminders() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                rescheduleAllActiveRemindersSuspend()
            } catch (e: Exception) {
                android.util.Log.e("ReminderManager", "Failed to reschedule active reminders: ${e.message}")
            }
        }
    }

    suspend fun rescheduleUserActiveReminders(userId: String) {
        val db = AppDatabase.getDatabase(context)
        val medicines = db.medicineDao().getActiveMedicinesWithRemindersForUser(userId)
        val today = java.time.LocalDate.now(java.time.ZoneId.systemDefault())

        for (med in medicines) {
            // Strictly enforce calendar rules: do NOT schedule completed or expired medicines!
            if (!MedicineStatusHelper.isMedicineActive(med, today)) {
                continue
            }

            var schedules = db.medicineDao().getSchedulesForMedicine(med.id, userId)
            if (schedules.isEmpty()) {
                schedules = db.medicineDao().getSchedulesForMedicineLegacy(med.id)
            }
            if (schedules.isEmpty() && med.remindersEnabled) {
                schedules = reconcileMissingSchedules(med)
            }
            for (sched in schedules) {
                val doseInfo = med.dose.ifEmpty { med.strength }
                scheduleReminder(
                    medicineId = med.id,
                    timeOfDay = sched.timeOfDay,
                    medicineName = med.name,
                    doseInfo = doseInfo,
                    userId = userId
                )
            }
        }
    }

    suspend fun rescheduleAllActiveRemindersSuspend() {
        val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
        if (!currentUserId.isNullOrBlank()) {
            rescheduleUserActiveReminders(currentUserId)
            return
        }

        val db = AppDatabase.getDatabase(context)
        val medicines = db.medicineDao().getAllActiveMedicinesWithReminders()
        val today = java.time.LocalDate.now(java.time.ZoneId.systemDefault())

        for (med in medicines) {
            if (!MedicineStatusHelper.isMedicineActive(med, today)) {
                continue
            }
            var schedules = db.medicineDao().getSchedulesForMedicine(med.id, med.userId)
            if (schedules.isEmpty()) {
                schedules = db.medicineDao().getSchedulesForMedicineLegacy(med.id)
            }
            if (schedules.isEmpty() && med.remindersEnabled) {
                schedules = reconcileMissingSchedules(med)
            }
            for (sched in schedules) {
                val doseInfo = med.dose.ifEmpty { med.strength }
                scheduleReminder(
                    medicineId = med.id,
                    timeOfDay = sched.timeOfDay,
                    medicineName = med.name,
                    doseInfo = doseInfo,
                    userId = med.userId
                )
            }
        }
    }

    suspend fun reconcileMissingSchedules(med: com.mediguard.app.data.local.entity.MedicineEntity): List<com.mediguard.app.data.local.entity.ScheduleEntity> {
        val db = AppDatabase.getDatabase(context)
        val times = inferDefaultTimesFromFrequency(med.frequency)
        val newSchedules = times.map { time ->
            com.mediguard.app.data.local.entity.ScheduleEntity(
                id = java.util.UUID.randomUUID().toString(),
                userId = med.userId,
                medicineId = med.id,
                timeOfDay = time,
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                deletedAt = null
            )
        }
        db.medicineDao().insertSchedules(newSchedules)
        return newSchedules
    }

    fun inferDefaultTimesFromFrequency(frequency: String?): List<String> {
        return Companion.inferDefaultTimesFromFrequency(frequency)
    }

    fun scheduleFollowUpReminder(
        medicineId: String,
        timeOfDay: String,
        medicineName: String? = null,
        doseInfo: String? = null,
        followUpIndex: Int,
        delayMinutes: Long = 15L,
        userId: String? = null
    ): Boolean {
        val effectiveUserId = if (!userId.isNullOrBlank()) {
            userId
        } else {
            SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
        }

        val normalizedTime = com.mediguard.app.util.TimeParser.normalizeTime12H(timeOfDay)
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
            flags = Intent.FLAG_RECEIVER_FOREGROUND
            putExtra(EXTRA_MEDICINE_ID, medicineId)
            putExtra(EXTRA_TIME_OF_DAY, normalizedTime)
            putExtra(EXTRA_USER_ID, effectiveUserId)
            putExtra(EXTRA_FOLLOW_UP_INDEX, followUpIndex)
            if (!medicineName.isNullOrBlank()) putExtra(EXTRA_MEDICINE_NAME, medicineName)
            if (!doseInfo.isNullOrBlank()) putExtra(EXTRA_DOSE_INFO, doseInfo)
        }

        val requestCode = getFollowUpRequestCode(medicineId, normalizedTime, followUpIndex, effectiveUserId)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val triggerTimeMs = System.currentTimeMillis() + (delayMinutes * 60 * 1000L)

        try {
            val showIntent = Intent(context, com.mediguard.app.ui.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra(EXTRA_MEDICINE_ID, medicineId)
                putExtra(EXTRA_USER_ID, effectiveUserId)
                putExtra(EXTRA_TIME_OF_DAY, normalizedTime)
            }
            val showPendingIntent = PendingIntent.getActivity(
                context,
                requestCode,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val clockInfo = AlarmManager.AlarmClockInfo(triggerTimeMs, showPendingIntent)
            alarmManager.setAlarmClock(clockInfo, pendingIntent)
            return true
        } catch (_: Exception) {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        triggerTimeMs,
                        pendingIntent
                    )
                }
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun cancelFollowUpReminders(medicineId: String, timeOfDay: String? = null, userId: String = "") {
        val times = if (timeOfDay != null) {
            listOf(timeOfDay)
        } else {
            listOf("Morning", "Afternoon", "Evening", "Night", "08:00", "12:00", "18:00", "20:00", "21:00")
        }
        for (t in times) {
            for (idx in 1..4) {
                val reqCodes = mutableListOf(
                    getFollowUpRequestCode(medicineId, t, idx, userId)
                )
                if (userId.isNotBlank()) {
                    reqCodes.add(getFollowUpRequestCode(medicineId, t, idx, ""))
                }
                for (reqCode in reqCodes) {
                    val intent = Intent(context, ReminderReceiver::class.java).apply {
                        action = ACTION_REMINDER_ALARM
                    }
                    val pi = PendingIntent.getBroadcast(
                        context,
                        reqCode,
                        intent,
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                    )
                    if (pi != null) {
                        try {
                            alarmManager.cancel(pi)
                            pi.cancel()
                        } catch (_: Exception) {
                            // Ignore
                        }
                    }
                }
            }
        }
    }

    private fun getFollowUpRequestCode(medicineId: String, timeOfDay: String, followUpIndex: Int, userId: String = ""): Int {
        val base = getRequestCode(medicineId, timeOfDay, userId)
        val raw = (base * 31) + (followUpIndex * 1009)
        return raw and 0x7FFFFFFF
    }

    fun getRequestCode(medicineId: String, timeOfDay: String, userId: String = ""): Int {
        return Companion.getRequestCode(medicineId, timeOfDay, userId)
    }

    fun getCalendarForTime(timeOfDay: String): Calendar {
        val calendar = Calendar.getInstance()
        val parsed = com.mediguard.app.util.TimeParser.parseTimeToHourMinute(timeOfDay)
        calendar.set(Calendar.HOUR_OF_DAY, parsed.hour24)
        calendar.set(Calendar.MINUTE, parsed.minute)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar
    }

    companion object {
        const val ACTION_REMINDER_ALARM = "com.mediguard.app.ACTION_REMINDER_ALARM"
        const val EXTRA_MEDICINE_ID = "MEDICINE_ID"
        const val EXTRA_USER_ID = "USER_ID"
        const val EXTRA_TIME_OF_DAY = "TIME_OF_DAY"
        const val EXTRA_MEDICINE_NAME = "MEDICINE_NAME"
        const val EXTRA_DOSE_INFO = "DOSE_INFO"
        const val EXTRA_FOLLOW_UP_INDEX = "EXTRA_FOLLOW_UP_INDEX"

        fun getRequestCode(medicineId: String, timeOfDay: String, userId: String = ""): Int {
            val normalized = com.mediguard.app.util.TimeParser.normalizeTime12H(timeOfDay)
            val userHash = if (userId.isNotBlank()) (userId.hashCode() * 961) else 0
            val raw = userHash + (medicineId.hashCode() * 31) + normalized.hashCode()
            return raw and 0x7FFFFFFF
        }

        fun inferDefaultTimesFromFrequency(frequency: String?): List<String> {
            val freq = frequency?.lowercase(Locale.ROOT).orEmpty()
            return when {
                freq.contains("3") || freq.contains("three") || freq.contains("thrice") || freq.contains("tid") ->
                    listOf("08:00 AM", "01:00 PM", "08:00 PM")
                freq.contains("4") || freq.contains("four") || freq.contains("qid") ->
                    listOf("08:00 AM", "12:00 PM", "04:00 PM", "08:00 PM")
                freq.contains("2") || freq.contains("two") || freq.contains("twice") || freq.contains("bid") ->
                    listOf("08:00 AM", "08:00 PM")
                else ->
                    listOf("08:00 AM")
            }
        }
    }
}
