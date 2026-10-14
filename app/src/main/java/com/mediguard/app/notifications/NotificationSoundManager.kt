package com.mediguard.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

object NotificationSoundManager {
    private const val PREFS_NAME = "mediguard_notif_sound_prefs"
    private const val KEY_SOUND_MODE = "sound_mode"

    const val SOUND_ONLY = 0
    const val SOUND_AND_VIBRATION = 1
    const val SILENT = 2

    // Compatibility aliases
    const val SOUND_DEFAULT = SOUND_ONLY
    const val SOUND_ALARM = SOUND_AND_VIBRATION
    const val SOUND_SILENT = SILENT

    const val CHANNEL_ID_SOUND_ONLY = "mediguard_reminders_sound_only"
    const val CHANNEL_ID_SOUND_VIBRATE = "mediguard_reminders_sound_vibrate"
    const val CHANNEL_ID_SILENT = "mediguard_reminders_silent"

    // Legacy fallbacks for compatibility
    const val CHANNEL_ID_DEFAULT = "mediguard_reminders_default"
    const val CHANNEL_ID_ALARM = "mediguard_reminders_alarm"

    fun getSoundMode(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_SOUND_MODE, SOUND_ONLY)
    }

    fun setSoundMode(context: Context, mode: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SOUND_MODE, mode).apply()
        setupNotificationChannels(context)
    }

    fun getActiveChannelId(context: Context): String {
        return when (getSoundMode(context)) {
            SOUND_AND_VIBRATION -> CHANNEL_ID_SOUND_VIBRATE
            SILENT -> CHANNEL_ID_SILENT
            else -> CHANNEL_ID_SOUND_ONLY
        }
    }

    fun setupNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val notificationSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // 1. Sound Only Channel (Sound enabled, Vibration disabled)
        val soundOnlyChannel = NotificationChannel(
            CHANNEL_ID_SOUND_ONLY,
            "Medicine Reminders (Sound)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Daily medication reminders with sound only"
            setSound(notificationSound, audioAttributes)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(soundOnlyChannel)

        // 2. Sound + Vibration Channel (Sound enabled, Vibration enabled)
        val soundVibrateChannel = NotificationChannel(
            CHANNEL_ID_SOUND_VIBRATE,
            "Medicine Reminders (Sound + Vibration)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority medication reminders with sound and vibration"
            setSound(notificationSound, audioAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 200, 400)
        }
        notificationManager.createNotificationChannel(soundVibrateChannel)

        // 3. Silent Channel (No sound, No vibration)
        val silentChannel = NotificationChannel(
            CHANNEL_ID_SILENT,
            "Medicine Reminders (Silent)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Visual medicine reminders without sound or vibration"
            setSound(null, null)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(silentChannel)
    }
}
