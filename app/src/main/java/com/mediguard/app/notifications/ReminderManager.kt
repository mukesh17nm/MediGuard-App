package com.mediguard.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.mediguard.app.data.local.AppDatabase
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
     * Schedules a medicine reminder alarm.
     * Uses AlarmManager.setAlarmClock as primary for 100% exact delivery that is:
     * - Exempt from Android 14's SCHEDULE_EXACT_ALARM restriction.
     * - Able to wake up devices even under deep Doze / Battery Saver.
     * - Protected against OEM background task killers (Oppo ColorOS, Xiaomi, Samsung).
     */
    fun scheduleReminder(
        medicineId: String,
        timeOfDay: String,
        medicineName: String? = null,
        doseInfo: String? = null,
        forceTomorrow: Boolean = false
    ): Boolean {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
            flags = Intent.FLAG_RECEIVER_FOREGROUND
            putExtra(EXTRA_MEDICINE_ID, medicineId)
            putExtra(EXTRA_TIME_OF_DAY, timeOfDay)
            if (!medicineName.isNullOrBlank()) putExtra(EXTRA_MEDICINE_NAME, medicineName)
            if (!doseInfo.isNullOrBlank()) putExtra(EXTRA_DOSE_INFO, doseInfo)
        }

        val requestCode = getRequestCode(medicineId, timeOfDay)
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
            diffFromNow in 0..59_999L -> {
                // The user scheduled for the current minute (e.g. testing right now).
                // Trigger in 3 seconds so the test notification appears immediately!
                now + 3000L
            }
            scheduledMs <= now -> {
                // Past time today (more than 1 minute ago). Schedule for tomorrow.
                calendar.add(Calendar.DAY_OF_YEAR, 1)
                calendar.timeInMillis
            }
            else -> {
                // Future time today
                scheduledMs
            }
        }

        // 1. Primary: AlarmClockInfo (exact, wakes device, exempt from Android 14 restrictions & ColorOS freeze)
        try {
            val showIntent = Intent(context, com.mediguard.app.ui.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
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

    fun cancelReminder(medicineId: String, timeOfDay: String? = null) {
        if (timeOfDay != null) {
            cancelSingleReminder(medicineId, timeOfDay)
        } else {
            // Cancel standard slots
            val commonSlots = listOf("08:00 AM", "01:00 PM", "08:00 PM", "Morning", "Afternoon", "Night")
            commonSlots.forEach { slot -> cancelSingleReminder(medicineId, slot) }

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

    private fun cancelSingleReminder(medicineId: String, timeOfDay: String) {
        val requestCode = getRequestCode(medicineId, timeOfDay)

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

        // Cancel legacy intent without action
        val legacyIntent = Intent(context, ReminderReceiver::class.java)
        val legacyPendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            legacyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(legacyPendingIntent)

        // Cancel any pending smart follow-up alarms for this medicine & slot
        cancelFollowUpReminders(medicineId, timeOfDay)
    }

    fun cancelAllReminders() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val medicines = db.medicineDao().getAllActiveMedicinesWithReminders()
                for (med in medicines) {
                    cancelReminder(med.id)
                }
            } catch (_: Exception) {
                // Ignore cancel error on logout
            }
        }
    }

    fun rescheduleAllActiveReminders() {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getDatabase(context)
                val medicines = db.medicineDao().getAllActiveMedicinesWithReminders()
                for (med in medicines) {
                    val schedules = db.medicineDao().getSchedulesForMedicineLegacy(med.id)
                    for (sched in schedules) {
                        val doseInfo = med.dose.ifEmpty { med.strength }
                        scheduleReminder(
                            medicineId = med.id,
                            timeOfDay = sched.timeOfDay,
                            medicineName = med.name,
                            doseInfo = doseInfo
                        )
                    }
                }
            } catch (_: Exception) {
                // Ignore reschedule error on boot
            }
        }
    }

    fun scheduleFollowUpReminder(
        medicineId: String,
        timeOfDay: String,
        medicineName: String? = null,
        doseInfo: String? = null,
        followUpIndex: Int,
        delayMinutes: Long = 30L
    ): Boolean {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER_ALARM
            flags = Intent.FLAG_RECEIVER_FOREGROUND
            putExtra(EXTRA_MEDICINE_ID, medicineId)
            putExtra(EXTRA_TIME_OF_DAY, timeOfDay)
            putExtra(EXTRA_FOLLOW_UP_INDEX, followUpIndex)
            if (!medicineName.isNullOrBlank()) putExtra(EXTRA_MEDICINE_NAME, medicineName)
            if (!doseInfo.isNullOrBlank()) putExtra(EXTRA_DOSE_INFO, doseInfo)
        }

        val requestCode = getFollowUpRequestCode(medicineId, timeOfDay, followUpIndex)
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

    fun cancelFollowUpReminders(medicineId: String, timeOfDay: String? = null) {
        val times = if (timeOfDay != null) {
            listOf(timeOfDay)
        } else {
            listOf("Morning", "Afternoon", "Evening", "Night", "08:00", "12:00", "18:00", "20:00", "21:00")
        }
        for (t in times) {
            for (idx in 1..2) {
                val reqCode = getFollowUpRequestCode(medicineId, t, idx)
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

    private fun getFollowUpRequestCode(medicineId: String, timeOfDay: String, followUpIndex: Int): Int {
        val base = getRequestCode(medicineId, timeOfDay)
        val raw = (base * 31) + (followUpIndex * 1009)
        return raw and 0x7FFFFFFF
    }

    private fun getRequestCode(medicineId: String, timeOfDay: String): Int {
        val raw = (medicineId.hashCode() * 31) + timeOfDay.trim().lowercase(Locale.ROOT).hashCode()
        return raw and 0x7FFFFFFF
    }

    private fun getCalendarForTime(timeOfDay: String): Calendar {
        val calendar = Calendar.getInstance()
        val trimmed = timeOfDay.trim().uppercase(Locale.US)

        // 1. Try 12-hour AM/PM format (e.g. "08:00 AM", "8:30 PM", "8 AM", "Take at 08:00 AM")
        val amPmRegex = Regex("""(\d{1,2})(?::(\d{2}))?\s*(AM|PM)""", RegexOption.IGNORE_CASE)
        val matchAmPm = amPmRegex.find(trimmed)
        if (matchAmPm != null) {
            var hour = matchAmPm.groupValues[1].toIntOrNull() ?: 8
            val minute = matchAmPm.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val amPm = matchAmPm.groupValues[3].uppercase(Locale.US)
            if (amPm == "PM" && hour < 12) hour += 12
            if (amPm == "AM" && hour == 12) hour = 0
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, minute)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return calendar
        }

        // 2. Try 24-hour format (e.g. "08:00", "20:00")
        val h24Regex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
        val matchH24 = h24Regex.find(trimmed)
        if (matchH24 != null) {
            val hour = matchH24.groupValues[1].toIntOrNull() ?: 8
            val minute = matchH24.groupValues[2].toIntOrNull() ?: 0
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, minute)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return calendar
        }

        // 3. Fallback for named slots
        when {
            trimmed.contains("MORNING") || trimmed.contains("BREAKFAST") -> calendar.set(Calendar.HOUR_OF_DAY, 8)
            trimmed.contains("AFTERNOON") || trimmed.contains("LUNCH") -> calendar.set(Calendar.HOUR_OF_DAY, 13)
            trimmed.contains("EVENING") -> calendar.set(Calendar.HOUR_OF_DAY, 18)
            trimmed.contains("NIGHT") || trimmed.contains("DINNER") || trimmed.contains("BED") -> calendar.set(Calendar.HOUR_OF_DAY, 20)
            else -> calendar.set(Calendar.HOUR_OF_DAY, 8)
        }
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar
    }

    companion object {
        const val ACTION_REMINDER_ALARM = "com.mediguard.app.ACTION_REMINDER_ALARM"
        const val EXTRA_MEDICINE_ID = "MEDICINE_ID"
        const val EXTRA_TIME_OF_DAY = "TIME_OF_DAY"
        const val EXTRA_MEDICINE_NAME = "MEDICINE_NAME"
        const val EXTRA_DOSE_INFO = "DOSE_INFO"
        const val EXTRA_FOLLOW_UP_INDEX = "EXTRA_FOLLOW_UP_INDEX"
    }
}
