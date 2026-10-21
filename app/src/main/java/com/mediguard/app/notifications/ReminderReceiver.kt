package com.mediguard.app.notifications

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.data.remote.SupabaseService
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val medicineId = intent.getStringExtra("MEDICINE_ID") ?: ""
        val timeOfDay = intent.getStringExtra("TIME_OF_DAY") ?: ""

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            val reminderManager = ReminderManager(context)
            reminderManager.rescheduleAllActiveReminders()
            return
        }

        if (action == "ACTION_TAKEN") {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())

            if (medicineId.isNotEmpty()) {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = AppDatabase.getDatabase(context)
                        val user = SupabaseService.client.auth.currentSessionOrNull()?.user
                        val userId = user?.id ?: "guest"
                        val now = System.currentTimeMillis()

                        val cal = Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        }
                        val startOfDay = cal.timeInMillis
                        val endOfDay = startOfDay + 24L * 60 * 60 * 1000

                        val med = db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                        if (med != null) {
                            val todayDoses = db.doseHistoryDao().getTodayDosesForMedicine(med.userId, medicineId, startOfDay, endOfDay)
                            // Look for pending or unrecorded doses
                            val pendingDose = todayDoses.firstOrNull { it.status.equals("Pending", ignoreCase = true) }
                            if (pendingDose != null) {
                                val updated = pendingDose.copy(
                                    status = "Taken",
                                    actualActionTimeMs = now,
                                    updatedAt = now,
                                    syncStatus = if (userId == "guest") "LOCAL_ONLY" else "PENDING_UPDATE"
                                )
                                db.doseHistoryDao().update(updated)
                            } else if (todayDoses.none { it.status.equals("Taken", ignoreCase = true) }) {
                                // Idempotent: Only insert if not already taken today
                                val schedules = db.medicineDao().getSchedulesForMedicine(medicineId, med.userId)
                                val schedId = schedules.firstOrNull()?.id
                                val newHistory = DoseHistoryEntity(
                                    id = UUID.randomUUID().toString(),
                                    userId = med.userId,
                                    medicineId = medicineId,
                                    scheduleId = schedId,
                                    scheduledTimeMs = now,
                                    actualActionTimeMs = now,
                                    status = "Taken",
                                    syncStatus = if (userId == "guest") "LOCAL_ONLY" else "PENDING_INSERT",
                                    createdAt = now,
                                    updatedAt = now
                                )
                                db.doseHistoryDao().insert(newHistory)
                            }
                            com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(context)
                            com.mediguard.app.util.UserActivityTracker.recordEvent(
                                userId = med.userId,
                                eventType = "DOSE_TAKEN",
                                title = "Dose Taken: ${med.name}",
                                details = "Scheduled dose marked as taken"
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            return
        }

        if (action == "ACTION_SKIP" || action == "ACTION_MISSED") {
            val isSkip = (action == "ACTION_SKIP")
            val targetStatus = if (isSkip) "Skipped" else "Missed"
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())

            if (medicineId.isNotEmpty()) {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = AppDatabase.getDatabase(context)
                        val user = SupabaseService.client.auth.currentSessionOrNull()?.user
                        val userId = user?.id ?: "guest"
                        val now = System.currentTimeMillis()

                        val cal = Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        }
                        val startOfDay = cal.timeInMillis
                        val endOfDay = startOfDay + 24L * 60 * 60 * 1000

                        val med = db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                        if (med != null) {
                            val todayDoses = db.doseHistoryDao().getTodayDosesForMedicine(med.userId, medicineId, startOfDay, endOfDay)
                            val pendingDose = todayDoses.firstOrNull { it.status.equals("Pending", ignoreCase = true) }
                            if (pendingDose != null) {
                                val updated = pendingDose.copy(
                                    status = targetStatus,
                                    actualActionTimeMs = now,
                                    updatedAt = now,
                                    syncStatus = if (userId == "guest") "LOCAL_ONLY" else "PENDING_UPDATE"
                                )
                                db.doseHistoryDao().update(updated)
                            } else if (todayDoses.none { it.status.equals(targetStatus, ignoreCase = true) || it.status.equals("Taken", ignoreCase = true) }) {
                                // Idempotent: Only insert if not already resolved today
                                val schedules = db.medicineDao().getSchedulesForMedicine(medicineId, med.userId)
                                val schedId = schedules.firstOrNull()?.id
                                val newHistory = DoseHistoryEntity(
                                    id = UUID.randomUUID().toString(),
                                    userId = med.userId,
                                    medicineId = medicineId,
                                    scheduleId = schedId,
                                    scheduledTimeMs = now,
                                    actualActionTimeMs = now,
                                    status = targetStatus,
                                    syncStatus = if (userId == "guest") "LOCAL_ONLY" else "PENDING_INSERT",
                                    createdAt = now,
                                    updatedAt = now
                                )
                                db.doseHistoryDao().insert(newHistory)
                            }
                            com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(context)

                            val eventType = if (isSkip) "DOSE_SKIPPED" else "DOSE_MISSED"
                            val eventTitle = if (isSkip) "Dose Skipped: ${med.name}" else "Dose Missed: ${med.name}"
                            val eventDetails = if (isSkip) "Dose skipped by user" else "Dose elapsed without confirmation"
                            com.mediguard.app.util.UserActivityTracker.recordEvent(
                                userId = med.userId,
                                eventType = eventType,
                                title = eventTitle,
                                details = eventDetails
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            return
        }

        if (action == "ACTION_SNOOZE") {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())

            if (medicineId.isNotEmpty()) {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
                    putExtra("MEDICINE_ID", medicineId)
                    putExtra("TIME_OF_DAY", timeOfDay)
                }
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    (medicineId.hashCode() * 31) + 9999,
                    snoozeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val tenMinutesMs = 10 * 60 * 1000L
                try {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + tenMinutesMs,
                        pendingIntent
                    )
                } catch (_: Exception) {
                    alarmManager.set(
                        AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + tenMinutesMs,
                        pendingIntent
                    )
                }
            }
            return
        }

        // Standard alarm trigger
        if (medicineId.isNotEmpty()) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = AppDatabase.getDatabase(context)
                    val medicine = db.medicineDao().getMedicineByIdWithoutUser(medicineId)

                    // Only notify if medicine is active and has reminders enabled
                    if (medicine != null && medicine.status == "Active" && medicine.remindersEnabled) {
                        val title = medicine.name
                        val doseInfo = medicine.dose.ifEmpty { medicine.strength }
                        val message = if (doseInfo.isNotBlank()) "Take $doseInfo • $timeOfDay" else "Time to take your scheduled dose at $timeOfDay"

                        val notificationHelper = NotificationHelper(context)
                        notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay)

                        // Re-schedule for the next day
                        val reminderManager = ReminderManager(context)
                        reminderManager.scheduleReminder(medicineId, timeOfDay)
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
