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
import com.mediguard.app.domain.medicine.MedicineStatusHelper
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
        val targetUserId = intent.getStringExtra(ReminderManager.EXTRA_USER_ID)
            ?: intent.getStringExtra("USER_ID") ?: ""
        val timeOfDay = intent.getStringExtra(ReminderManager.EXTRA_TIME_OF_DAY)
            ?: intent.getStringExtra("TIME_OF_DAY") ?: ""
        val fallbackName = intent.getStringExtra(ReminderManager.EXTRA_MEDICINE_NAME)
        val fallbackDose = intent.getStringExtra(ReminderManager.EXTRA_DOSE_INFO)

        // System reboots or timezone changes: restore alarms safely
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
                    val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
                    if (!currentUserId.isNullOrBlank()) {
                        reminderManager.rescheduleUserActiveReminders(currentUserId)
                    } else {
                        reminderManager.rescheduleAllActiveRemindersSuspend()
                    }
                } catch (e: Exception) {
                    android.util.Log.e("ReminderReceiver", "Error restoring reminders on system event: ${e.message}")
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        // Account-isolation safety check:
        // If this alarm was scheduled for user A, but user B or no one is logged in, silently suppress action
        val activeSessionUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
        if (targetUserId.isNotBlank() && activeSessionUserId != null && targetUserId != activeSessionUserId) {
            android.util.Log.w("ReminderReceiver", "Cross-account reminder action suppressed: target=$targetUserId, active=$activeSessionUserId")
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())
            if (targetUserId.isNotBlank()) {
                nm.cancel((targetUserId.hashCode() * 31) + medicineId.hashCode())
            }
            ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null }, targetUserId)
            return
        }

        val effectiveUserId = targetUserId.ifBlank { activeSessionUserId ?: "guest" }

        if (action == ACTION_TAKEN) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())
            if (targetUserId.isNotBlank()) {
                nm.cancel((targetUserId.hashCode() * 31) + medicineId.hashCode())
            }

            if (medicineId.isNotEmpty()) {
                ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null }, effectiveUserId)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = AppDatabase.getDatabase(context)
                        val now = System.currentTimeMillis()

                        val cal = Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        }
                        val startOfDay = cal.timeInMillis
                        val endOfDay = startOfDay + 24L * 60 * 60 * 1000

                        val med = if (effectiveUserId != "guest") {
                            db.medicineDao().getMedicineById(medicineId, effectiveUserId)
                        } else {
                            db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                        } ?: db.medicineDao().getMedicineByIdWithoutUser(medicineId)

                        if (med != null) {
                            val todayDoses = db.doseHistoryDao().getTodayDosesForMedicine(med.userId, medicineId, startOfDay, endOfDay)
                            val pendingDose = todayDoses.firstOrNull { it.status.equals("Pending", ignoreCase = true) }
                            if (pendingDose != null) {
                                val updated = pendingDose.copy(
                                    status = "Taken",
                                    actualActionTimeMs = now,
                                    updatedAt = now,
                                    syncStatus = if (effectiveUserId == "guest") "LOCAL_ONLY" else "PENDING_UPDATE"
                                )
                                db.doseHistoryDao().update(updated)
                            } else if (todayDoses.none { it.status.equals("Taken", ignoreCase = true) }) {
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
                                    syncStatus = if (effectiveUserId == "guest") "LOCAL_ONLY" else "PENDING_INSERT",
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

        if (action == ACTION_SKIP || action == "ACTION_MISSED") {
            val isSkip = (action == ACTION_SKIP)
            val targetStatus = if (isSkip) "Skipped" else "Missed"
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())
            if (targetUserId.isNotBlank()) {
                nm.cancel((targetUserId.hashCode() * 31) + medicineId.hashCode())
            }

            if (medicineId.isNotEmpty()) {
                // Permanently cancel follow-up alarms for this occurrence. Skip != Snooze!
                ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null }, effectiveUserId)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = AppDatabase.getDatabase(context)
                        val now = System.currentTimeMillis()

                        val cal = Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        }
                        val startOfDay = cal.timeInMillis
                        val endOfDay = startOfDay + 24L * 60 * 60 * 1000

                        val med = if (effectiveUserId != "guest") {
                            db.medicineDao().getMedicineById(medicineId, effectiveUserId)
                        } else {
                            db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                        } ?: db.medicineDao().getMedicineByIdWithoutUser(medicineId)

                        if (med != null) {
                            val todayDoses = db.doseHistoryDao().getTodayDosesForMedicine(med.userId, medicineId, startOfDay, endOfDay)
                            val pendingDose = todayDoses.firstOrNull { it.status.equals("Pending", ignoreCase = true) }
                            if (pendingDose != null) {
                                val updated = pendingDose.copy(
                                    status = targetStatus,
                                    actualActionTimeMs = now,
                                    updatedAt = now,
                                    syncStatus = if (effectiveUserId == "guest") "LOCAL_ONLY" else "PENDING_UPDATE"
                                )
                                db.doseHistoryDao().update(updated)
                            } else if (todayDoses.none { it.status.equals(targetStatus, ignoreCase = true) || it.status.equals("Taken", ignoreCase = true) }) {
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
                                    syncStatus = if (effectiveUserId == "guest") "LOCAL_ONLY" else "PENDING_INSERT",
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

        if (action == ACTION_SNOOZE) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(medicineId.hashCode())
            if (targetUserId.isNotBlank()) {
                nm.cancel((targetUserId.hashCode() * 31) + medicineId.hashCode())
            }

            if (medicineId.isNotEmpty()) {
                // Cancel existing follow-ups and schedule a new snooze alarm for exactly 15 minutes
                ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null }, effectiveUserId)
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
                    setAction(ReminderManager.ACTION_REMINDER_ALARM)
                    putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
                    putExtra(ReminderManager.EXTRA_USER_ID, effectiveUserId)
                    putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
                    putExtra(ReminderManager.EXTRA_FOLLOW_UP_INDEX, 1) // Treats snooze as first follow-up (+15m)
                }
                val requestCode = (((effectiveUserId.hashCode() * 961) + (medicineId.hashCode() * 31) + 9999) and 0x7FFFFFFF)
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    requestCode,
                    snoozeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val fifteenMinutesMs = 15 * 60 * 1000L
                try {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + fifteenMinutesMs,
                        pendingIntent
                    )
                } catch (_: Exception) {
                    alarmManager.set(
                        AlarmManager.RTC_WAKEUP,
                        System.currentTimeMillis() + fifteenMinutesMs,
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
                        if (effectiveUserId != "guest") {
                            db.medicineDao().getMedicineById(medicineId, effectiveUserId)
                        } else {
                            db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                        } ?: db.medicineDao().getMedicineByIdWithoutUser(medicineId)
                    } else null

                    // Verify active status dynamically taking into account end date and expiry date
                    val todayLocalDate = java.time.LocalDate.now(java.time.ZoneId.systemDefault())
                    val isMedicineGenuinelyActive = medicine?.let {
                        MedicineStatusHelper.isMedicineActive(it, todayLocalDate) && it.remindersEnabled
                    } ?: !fallbackName.isNullOrBlank()

                    if (!isMedicineGenuinelyActive) {
                        ReminderManager(context).cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null }, effectiveUserId)
                        return@launch
                    }

                    // Check if dose for today was already Taken or Skipped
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
                        reminderManager.cancelFollowUpReminders(medicineId, timeOfDay.ifEmpty { null }, effectiveUserId)
                        return@launch
                    }

                    val notificationHelper = NotificationHelper(context)
                    val medName = medicine?.name ?: fallbackName ?: "Medication"
                    val doseInfo = medicine?.let { it.dose.ifEmpty { it.strength } } ?: fallbackDose ?: ""

                    when (followUpIndex) {
                        0 -> {
                            // Primary Scheduled Reminder
                            val title = medName
                            val message = if (doseInfo.isNotBlank()) "Take $doseInfo • $timeOfDay" else "Time to take your scheduled dose at $timeOfDay"
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay, effectiveUserId)

                            // Re-schedule for tomorrow
                            reminderManager.scheduleReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                forceTomorrow = true,
                                userId = effectiveUserId
                            )

                            // Follow-up #1 in 15 minutes
                            reminderManager.scheduleFollowUpReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                followUpIndex = 1,
                                delayMinutes = 15L,
                                userId = effectiveUserId
                            )
                        }
                        1 -> {
                            // Follow-up #1 (+15 min)
                            val title = "Reminder (+15m): $medName"
                            val message = if (doseInfo.isNotBlank()) {
                                "You haven't marked your $timeOfDay dose ($doseInfo) as taken yet. Please take your medicine now."
                            } else {
                                "You haven't marked your $timeOfDay dose as taken yet. Please take your medicine now."
                            }
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay, effectiveUserId)

                            // Follow-up #2 in 15 minutes (+30m)
                            reminderManager.scheduleFollowUpReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                followUpIndex = 2,
                                delayMinutes = 15L,
                                userId = effectiveUserId
                            )
                        }
                        2 -> {
                            // Follow-up #2 (+30 min)
                            val title = "Important (+30m): $medName"
                            val message = if (doseInfo.isNotBlank()) {
                                "Your $timeOfDay dose ($doseInfo) is still pending. Tap Taken to confirm."
                            } else {
                                "Your $timeOfDay scheduled dose is still pending. Tap Taken to confirm."
                            }
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay, effectiveUserId)

                            // Follow-up #3 in 15 minutes (+45m)
                            reminderManager.scheduleFollowUpReminder(
                                medicineId = medicineId,
                                timeOfDay = timeOfDay,
                                medicineName = medName,
                                doseInfo = doseInfo,
                                followUpIndex = 3,
                                delayMinutes = 15L,
                                userId = effectiveUserId
                            )
                        }
                        3 -> {
                            // Follow-up #3 (+45 min) - Final reminder
                            val title = "Final Reminder (+45m): $medName"
                            val message = if (doseInfo.isNotBlank()) {
                                "Urgent: Your $timeOfDay dose ($doseInfo) is still pending. Please take your medicine."
                            } else {
                                "Urgent: Your $timeOfDay scheduled dose is still pending. Please take your medicine."
                            }
                            notificationHelper.showMedicineReminder(medicineId, title, message, timeOfDay, effectiveUserId)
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

    companion object {
        const val ACTION_TAKEN = "ACTION_TAKEN"
        const val ACTION_SKIP = "ACTION_SKIP"
        const val ACTION_SNOOZE = "ACTION_SNOOZE"
    }
}
