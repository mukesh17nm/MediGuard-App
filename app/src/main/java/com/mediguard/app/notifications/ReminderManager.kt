package com.mediguard.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.mediguard.app.data.local.AppDatabase
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

class ReminderManager(private val context: Context) {

    private val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun scheduleReminder(medicineId: String, timeOfDay: String): Boolean {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra("MEDICINE_ID", medicineId)
            putExtra("TIME_OF_DAY", timeOfDay)
        }

        val requestCode = getRequestCode(medicineId, timeOfDay)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val calendar = getCalendarForTime(timeOfDay)

        // If the scheduled time has already passed today, schedule for tomorrow
        if (calendar.timeInMillis <= System.currentTimeMillis()) {
            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        calendar.timeInMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        calendar.timeInMillis,
                        pendingIntent
                    )
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    calendar.timeInMillis,
                    pendingIntent
                )
            } else {
                alarmManager.setExact(
                    AlarmManager.RTC_WAKEUP,
                    calendar.timeInMillis,
                    pendingIntent
                )
            }
            true
        } catch (_: SecurityException) {
            try {
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    calendar.timeInMillis,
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
            val intent = Intent(context, ReminderReceiver::class.java)
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                medicineId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            alarmManager.cancel(pendingIntent)
        }
    }

    private fun cancelSingleReminder(medicineId: String, timeOfDay: String) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val requestCode = getRequestCode(medicineId, timeOfDay)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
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
                        scheduleReminder(med.id, sched.timeOfDay)
                    }
                }
            } catch (_: Exception) {
                // Ignore reschedule error on boot
            }
        }
    }

    private fun getRequestCode(medicineId: String, timeOfDay: String): Int {
        return (medicineId.hashCode() * 31) + timeOfDay.trim().lowercase(Locale.ROOT).hashCode()
    }

    private fun getCalendarForTime(timeOfDay: String): Calendar {
        val calendar = Calendar.getInstance()
        val trimmed = timeOfDay.trim().uppercase(Locale.US)

        // Try 12-hour AM/PM format (e.g. "08:00 AM", "1:30 PM")
        val amPmRegex = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""")
        val matchAmPm = amPmRegex.matchEntire(trimmed)
        if (matchAmPm != null) {
            var hour = matchAmPm.groupValues[1].toIntOrNull() ?: 8
            val minute = matchAmPm.groupValues[2].toIntOrNull() ?: 0
            val amPm = matchAmPm.groupValues[3]
            if (amPm == "PM" && hour < 12) hour += 12
            if (amPm == "AM" && hour == 12) hour = 0
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, minute)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return calendar
        }

        // Try 24-hour format (e.g. "08:00", "20:00")
        val h24Regex = Regex("""^(\d{1,2}):(\d{2})$""")
        val matchH24 = h24Regex.matchEntire(trimmed)
        if (matchH24 != null) {
            val hour = matchH24.groupValues[1].toIntOrNull() ?: 8
            val minute = matchH24.groupValues[2].toIntOrNull() ?: 0
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, minute)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return calendar
        }

        // Fallback for names
        when {
            trimmed.contains("MORNING") -> calendar.set(Calendar.HOUR_OF_DAY, 8)
            trimmed.contains("AFTERNOON") -> calendar.set(Calendar.HOUR_OF_DAY, 13)
            trimmed.contains("NIGHT") -> calendar.set(Calendar.HOUR_OF_DAY, 20)
            else -> calendar.set(Calendar.HOUR_OF_DAY, 8)
        }
        calendar.set(Calendar.MINUTE, 0)
        calendar.set(Calendar.SECOND, 0)
        calendar.set(Calendar.MILLISECOND, 0)
        return calendar
    }
}
