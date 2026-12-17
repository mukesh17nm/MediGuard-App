package com.mediguard.app.notifications

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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

    fun showMedicineReminder(
        medicineId: String,
        title: String,
        message: String,
        timeOfDay: String = "",
        userId: String = ""
    ) {
        val notificationId = if (userId.isNotBlank()) {
            (userId.hashCode() * 31) + medicineId.hashCode()
        } else {
            medicineId.hashCode()
        }

        // Content intent: Opens MainActivity and presents Reminder Action Dialog
        val intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_REMINDER_DIALOG
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
            putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
            putExtra(ReminderManager.EXTRA_USER_ID, userId)
        }
        val contentRequestCode = ((notificationId * 31) + 100) and 0x7FFFFFFF
        val pendingIntent: PendingIntent = PendingIntent.getActivity(
            context,
            contentRequestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 1. Taken Action
        val takenIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = "ACTION_TAKEN"
            putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
            putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
            putExtra(ReminderManager.EXTRA_USER_ID, userId)
        }
        val takenPendingIntent = PendingIntent.getBroadcast(
            context,
            ((notificationId * 31) + 1000) and 0x7FFFFFFF,
            takenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 2. Snooze 15m Action (Exact 15 min reminder)
        val snoozeIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = "ACTION_SNOOZE"
            putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
            putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
            putExtra(ReminderManager.EXTRA_USER_ID, userId)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            ((notificationId * 31) + 2000) and 0x7FFFFFFF,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 3. Skip Action
        val skipIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = "ACTION_SKIP"
            putExtra(ReminderManager.EXTRA_MEDICINE_ID, medicineId)
            putExtra(ReminderManager.EXTRA_TIME_OF_DAY, timeOfDay)
            putExtra(ReminderManager.EXTRA_USER_ID, userId)
        }
        val skipPendingIntent = PendingIntent.getBroadcast(
            context,
            ((notificationId * 31) + 3000) and 0x7FFFFFFF,
            skipIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = NotificationSoundManager.getActiveChannelId(context)

        val takenLabel = runCatching { context.getString(R.string.action_taken) }.getOrDefault("Taken")
        val snoozeLabel = "Snooze 15 min"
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
        val channelId = NotificationSoundManager.getActiveChannelId(context)
        val activeSoundUri = NotificationSoundManager.getActiveSoundUri(context)
        val soundMode = NotificationSoundManager.getSoundMode(context)
        val isSilent = soundMode == NotificationSoundManager.SILENT

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            9999,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val logoBitmap = getNotificationLogo()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setColor(ContextCompat.getColor(context, R.color.brand_teal))
            .setSubText("Medicine Reminder")
            .setContentTitle("🔔 Test Reminder")
            .setContentText("This is how your medicine reminders will sound and look.")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("This is how your medicine reminders will sound and look.\n\nYour alarm volume and sound are working properly.")
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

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

        notificationManager.notify(9999, builder.build())
    }

    fun showBroadcastNotification(title: String, message: String, category: String = "GENERAL", notifId: Int = (System.currentTimeMillis() % 100000).toInt()) {
        val channelId = NotificationSoundManager.getActiveChannelId(context)
        val activeSoundUri = NotificationSoundManager.getActiveSoundUri(context)
        val soundMode = NotificationSoundManager.getSoundMode(context)
        val isSilent = soundMode == NotificationSoundManager.SILENT

        val detectedUrl = extractUrl(message)
        val isUpdate = category.equals("NEW_FEATURE", ignoreCase = true) ||
            category.equals("APP_UPDATE", ignoreCase = true) ||
            title.contains("Update", ignoreCase = true)

        // If this is an update notification containing a download link, clicking the notification
        // immediately opens the browser to download and install the update!
        val pendingIntent = if (isUpdate && detectedUrl != null) {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(detectedUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            PendingIntent.getActivity(
                context,
                notifId,
                browserIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra("OPEN_ANNOUNCEMENT", true)
            }
            PendingIntent.getActivity(
                context,
                notifId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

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

        // Add a prominent "Download & Update" action button directly in the notification tray
        if (detectedUrl != null) {
            val browserActionIntent = Intent(Intent.ACTION_VIEW, Uri.parse(detectedUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val browserActionPendingIntent = PendingIntent.getActivity(
                context,
                notifId + 50000,
                browserActionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.stat_sys_download,
                "Download & Update",
                browserActionPendingIntent
            )
        }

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

    private fun extractUrl(text: String): String? {
        val regex = "(https://[\\w\\d:#@%/;$()~_?\\+-=\\\\.&]+)".toRegex(RegexOption.IGNORE_CASE)
        val matched = regex.find(text)?.value ?: return null
        val parsed = runCatching { Uri.parse(matched) }.getOrNull() ?: return null
        return if (parsed.scheme.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()) {
            matched
        } else {
            null
        }
    }

    companion object {
        const val CHANNEL_ID = NotificationSoundManager.CHANNEL_ID_DEFAULT
        const val ACTION_OPEN_REMINDER_DIALOG = "com.mediguard.app.ACTION_OPEN_REMINDER_DIALOG"
    }
}
