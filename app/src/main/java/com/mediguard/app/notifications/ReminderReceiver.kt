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
        val medicineId = intent.getStringExtra(ReminderManager.EXTRA_MEDICINE_ID)
            ?: intent.getStringExtra("MEDICINE_ID") ?: ""
        val timeOfDay = intent.getStringExtra(ReminderManager.EXTRA_TIME_OF_DAY)
            ?: intent.getStringExtra("TIME_OF_DAY") ?: ""
        val fallbackName = intent.getStringExtra(ReminderManager.EXTRA_MEDICINE_NAME)
        val fallbackDose = intent.getStringExtra(ReminderManager.EXTRA_DOSE_INFO)

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == "android.intent.action.TIME_SET" ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        ) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val reminderManager = ReminderManager(context)
                    reminderManager.rescheduleAllActiveRemindersSuspend()
                } catch (e: Exception) {
                    android.util.Log.e("ReminderReceiver", "Error restoring reminders on system event: ${e.message}")
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (action == "ACTION_TAKEN") {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())

            if (medicineId.isNotEmpty()) {
                ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null })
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
                ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null })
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
                ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null })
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

        // Standard alarm trigger (Initial or Smart Follow-Up)
        if (action == ReminderManager.ACTION_REMINDER_ALARM || medicineId.isNotEmpty()) {
            val pendingResult = goAsync()
            val followUpIndex = intent.getIntExtra(ReminderManager.EXTRA_FOLLOW_UP_INDEX, 0)
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = AppDatabase.getDatabase(context)
                    val medicine = if (medicineId.isNotEmpty()) {
                        db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                    } else null

                    // Only notify if medicine is active and has reminders enabled (or if fallback name is provided)
                    val shouldNotify = if (medicine != null) {
                        medicine.status == "Active" && medicine.remindersEnabled
                    } else {
                        !fallbackName.isNullOrBlank()
                    }

                    if (!shouldNotify) {
                        ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null })
                        return@launch
                    }

                    // Check if THIS SPECIFIC dose for today was already marked as Taken or Skipped
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }
                    val startOfDay = cal.timeInMillis
                    val endOfDay = startOfDay + 24L * 60 * 60 * 1000
                    val todayDoses = if (medicine != null) {
                        val userDoses = db.doseHistoryDao().getTodayDosesForMedicine(medicine.userId, medicineId, startOfDay, endOfDay)
                        if (userDoses.isNotEmpty()) userDoses else db.doseHistoryDao().getTodayDosesForMedicineAny(medicineId, startOfDay, endOfDay)
                    } else {
                        db.doseHistoryDao().getTodayDosesForMedicineAny(medicineId, startOfDay, endOfDay)
                    }

                    val reminderManager = ReminderManager(context)
                    val isAlreadyTakenOrSkipped = if (timeOfDay.isNotBlank()) {
                        val targetCal = reminderManager.getCalendarForTime(timeOfDay).timeInMillis
                        todayDoses.any { dose ->
                            val isMatchingSlot = Math.abs(dose.scheduledTimeMs - targetCal) < 90 * 60 * 1000L
                            isMatchingSlot && (dose.status.equals("Taken", ignoreCase = true) || dose.status.equals("Skipped", ignoreCase = true))
                        }
                    } else {
                        false
                    }

                    if (isAlreadyTakenOrSkipped) {
                        // User already took or skipped THIS dose - cancel follow-ups and do not disturb
                        reminderManager.cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null })
                        return@launch
                    }

                    val notificationHelper = NotificationHelper(context)
                    val medName = medicine?.name ?: fallbackName ?: "Medication"
                    val doseInfo = medicine?.let { it.dose.ifEmpty { it.strength } } ?: fallbackDose ?: ""

                    when (followUpIndex) {
                        0 -> {
                            // Primary Scheduled Reminder (e.g. 8:00 PM)
                            val title = medName
                            val message = if (doseInfo.isNotBlank()) "Take $doseInfo • $timeOfDay" else "Time to take your scheduled dose at $timeOfDay"
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay)

                            // Re-schedule for the next day
                            reminderManager.scheduleReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                forceTomorrow = true
                            )

                            // Schedule Follow-up #1 in 15 minutes (e.g. 8:15 PM)
                            reminderManager.scheduleFollowUpReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                followUpIndex = 1,
                                delayMinutes = 15L
                            )
                        }
                        1 -> {
                            // Follow-up #1 (+15 minutes, e.g. 8:15 PM)
                            val title = "Reminder (+15m): $medName"
                            val message = if (doseInfo.isNotBlank()) {
                                "You haven't marked your $timeOfDay dose ($doseInfo) as taken yet. Please take your medicine now."
                            } else {
                                "You haven't marked your $timeOfDay dose as taken yet. Please take your medicine now."
                            }
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay)

                            // Schedule Follow-up #2 in 15 minutes (+30m, e.g. 8:30 PM)
                            reminderManager.scheduleFollowUpReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                followUpIndex = 2,
                                delayMinutes = 15L
                            )
                        }
                        2 -> {
                            // Follow-up #2 (+30 minutes, e.g. 8:30 PM)
                            val title = "Important (+30m): $medName"
                            val message = if (doseInfo.isNotBlank()) {
                                "Your $timeOfDay dose ($doseInfo) is still pending. Tap Taken to confirm."
                            } else {
                                "Your $timeOfDay scheduled dose is still pending. Tap Taken to confirm."
                            }
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay)

                            // Schedule Follow-up #3 in 15 minutes (+45m, e.g. 8:45 PM)
                            reminderManager.scheduleFollowUpReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                followUpIndex = 3,
                                delayMinutes = 15L
                            )
                        }
                        3 -> {
                            // Follow-up #3 (+45 minutes, e.g. 8:45 PM) - Final reminder
                            val title = "Final Reminder (+45m): $medName"
                            val message = if (doseInfo.isNotBlank()) {
                                "Urgent: Your $timeOfDay dose ($doseInfo) is still pending. Please take your medicine."
                            } else {
                                "Urgent: Your $timeOfDay scheduled dose is still pending. Please take your medicine."
                            }
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay)
                            // Follow-up cycle completes after 3 retries (at +15m, +30m, +45m)
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("ReminderReceiver", "Error processing reminder alarm", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
