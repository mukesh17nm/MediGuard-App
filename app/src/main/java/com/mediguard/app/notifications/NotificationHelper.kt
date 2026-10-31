package com.mediguard.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mediguard.app.R
import com.mediguard.app.ui.MainActivity

class NotificationHelper(private val context: Context) {

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        NotificationSoundManager.setupNotificationChannels(context)
    }

    private fun getNotificationLogo(): Bitmap? {
        return runCatching {
            BitmapFactory.decodeResource(context.resources, R.drawable.ic_mediguard_notif_logo)
        }.getOrNull()
    }

    fun showMedicineReminder(medicineId: String, title: String, message: String, timeOfDay: String = "") {
        val notificationId = medicineId.hashCode()

        // Content intent: Opens MainActivity -> Medicines
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 1. Taken Action
        val takenIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = "ACTION_TAKEN"
            putExtra("MEDICINE_ID", medicineId)
            putExtra("TIME_OF_DAY", timeOfDay)
        }
        val takenPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 1000,
            takenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 2. Snooze 10m Action
        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = "ACTION_SNOOZE"
            putExtra("MEDICINE_ID", medicineId)
            putExtra("TIME_OF_DAY", timeOfDay)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 2000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 3. Skip Action
        val skipIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = "ACTION_SKIP"
            putExtra("MEDICINE_ID", medicineId)
            putExtra("TIME_OF_DAY", timeOfDay)
        }
        val skipPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 3000,
            skipIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = NotificationSoundManager.getActiveChannelId(context)

        val takenLabel = runCatching { context.getString(R.string.action_taken) }.getOrDefault("Taken")
        val snoozeLabel = runCatching { context.getString(R.string.action_snooze_10m) }.getOrDefault("Snooze 10 min")
        val skipLabel = runCatching { context.getString(R.string.action_skip) }.getOrDefault("Skip")

        val activeSoundUri = NotificationSoundManager.getActiveSoundUri(context)
        val soundMode = NotificationSoundManager.getSoundMode(context)
        val isSilent = soundMode == NotificationSoundManager.SILENT

        val logoBitmap = getNotificationLogo()
        val displayTime = if (timeOfDay.isNotBlank()) timeOfDay else "Now"
        val reminderBody = "It's $displayTime. Please take your scheduled medicine and stay on track with your health."

        val formattedBigText = buildString {
            append(reminderBody)
            append("\n\n💊 ")
            append(title)
            if (message.isNotBlank() && message != title) {
                append("\n📋 ")
                append(message)
            }
            append("\n⏰ Scheduled for: ")
            append(displayTime)
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setColor(ContextCompat.getColor(context, R.color.brand_teal))
            .setSubText("Medicine Reminder")
            .setContentTitle("🔔 Time to Take Your Medicine!")
            .setContentText(reminderBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(formattedBigText))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .addAction(R.drawable.ic_check_circle_teal, takenLabel, takenPendingIntent)
            .addAction(android.R.drawable.ic_popup_sync, snoozeLabel, snoozePendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, skipLabel, skipPendingIntent)

        if (logoBitmap != null) {
            builder.setLargeIcon(logoBitmap)
        }

        if (!isSilent) {
            builder.setSound(activeSoundUri)
            if (soundMode == NotificationSoundManager.SOUND_AND_VIBRATION) {
                builder.setVibrate(longArrayOf(0, 500, 250, 500))
            } else {
                builder.setVibrate(longArrayOf(0))
            }
            builder.setDefaults(NotificationCompat.DEFAULT_LIGHTS)
        }

        notificationManager.notify(notificationId, builder.build())
    }

    fun showTestReminder() {
        showMedicineReminder(
            medicineId = "test_reminder_notification",
            title = "Test Reminder",
            message = "Your medication reminder alarms and notification sounds are active!",
            timeOfDay = "Now"
        )
    }

    fun showBroadcastNotification(title: String, message: String, category: String = "GENERAL", notifId: Int = (System.currentTimeMillis() % 100000).toInt()) {
        val channelId = NotificationSoundManager.getActiveChannelId(context)
        val activeSoundUri = NotificationSoundManager.getActiveSoundUri(context)
        val soundMode = NotificationSoundManager.getSoundMode(context)
        val isSilent = soundMode == NotificationSoundManager.SILENT

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra("OPEN_ANNOUNCEMENT", true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prefix = when (category.uppercase()) {
            "IMPORTANT", "ALERT" -> "⚠️ MediGuard Alert"
            "MAINTENANCE" -> "🛠️ MediGuard Notice"
            "NEW_FEATURE" -> "✨ MediGuard Update"
            else -> "📢 MediGuard"
        }

        val logoBitmap = getNotificationLogo()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setColor(ContextCompat.getColor(context, R.color.brand_teal))
            .setSubText("MediGuard Notice")
            .setContentTitle("$prefix: $title")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (logoBitmap != null) {
            builder.setLargeIcon(logoBitmap)
        }

        if (!isSilent) {
            builder.setSound(activeSoundUri)
            builder.setVibrate(longArrayOf(0, 400, 200, 400))
            builder.setDefaults(NotificationCompat.DEFAULT_LIGHTS)
        }

        notificationManager.notify(notifId, builder.build())
    }

    companion object {
        const val CHANNEL_ID = NotificationSoundManager.CHANNEL_ID_DEFAULT
    }
}
