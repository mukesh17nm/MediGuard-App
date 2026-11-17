package com.mediguard.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import com.mediguard.app.R

object NotificationSoundManager {
    private const val PREFS_NAME = "mediguard_notif_sound_prefs"
    private const val KEY_SOUND_MODE = "sound_mode"
    private const val KEY_CUSTOM_SOUND_URI = "custom_sound_uri"
    private const val KEY_CUSTOM_SOUND_NAME = "custom_sound_name"

    const val DEFAULT_SOUND_NAME = "MediGuard Signature (Default)"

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
    const val CHANNEL_ID_BROADCASTS = "mediguard_broadcasts_channel"

    // Legacy fallbacks for compatibility
    const val CHANNEL_ID_DEFAULT = "mediguard_reminders_default"
    const val CHANNEL_ID_ALARM = "mediguard_reminders_alarm"

    fun getSoundMode(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_SOUND_MODE, SOUND_AND_VIBRATION)
    }

    fun setSoundMode(context: Context, mode: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SOUND_MODE, mode).apply()
        setupNotificationChannels(context)
    }

    /**
     * Unique default MediGuard notification chime packaged in res/raw.
     * Guaranteed 100% offline, royalty-free, and always accessible.
     */
    fun getDefaultSoundUri(context: Context): Uri {
        return Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/${R.raw.mediguard_default_notification}")
    }

    /**
     * Returns the user-chosen custom sound URI, or null if using the MediGuard default.
     */
    fun getCustomSoundUri(context: Context): Uri? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uriStr = prefs.getString(KEY_CUSTOM_SOUND_URI, null)
        return if (!uriStr.isNullOrBlank()) Uri.parse(uriStr) else null
    }

    /**
     * Returns true if a user-chosen custom sound is configured.
     */
    fun isCustomSoundActive(context: Context): Boolean {
        return getCustomSoundUri(context) != null
    }

    /**
     * Resolves the active reminder sound URI.
     * If a custom sound is set and verified accessible, returns that URI.
     * Otherwise falls back gracefully to the MediGuard unique default chime.
     */
    fun getActiveSoundUri(context: Context): Uri {
        val customUri = getCustomSoundUri(context)
        if (customUri != null && isUriAccessible(context, customUri)) {
            return customUri
        }
        return getDefaultSoundUri(context)
    }

    /**
     * Safe accessibility check for content or resource URIs.
     */
    fun isUriAccessible(context: Context, uri: Uri): Boolean {
        return try {
            if (uri.scheme == ContentResolver.SCHEME_ANDROID_RESOURCE) {
                true
            } else {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true }
                    ?: (RingtoneManager.getRingtone(context, uri) != null)
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns the human-readable display name of the active sound.
     * Returns "MediGuard Signature (Default)" if default, or the title of the custom tone.
     */
    fun getSoundDisplayName(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val customUriStr = prefs.getString(KEY_CUSTOM_SOUND_URI, null)
        if (customUriStr.isNullOrBlank()) {
            return DEFAULT_SOUND_NAME
        }

        val cachedName = prefs.getString(KEY_CUSTOM_SOUND_NAME, null)
        if (!cachedName.isNullOrBlank()) {
            return cachedName
        }

        return try {
            val uri = Uri.parse(customUriStr)
            val ringtone = RingtoneManager.getRingtone(context, uri)
            val title = ringtone?.getTitle(context)
            if (!title.isNullOrBlank()) title else "Custom Sound"
        } catch (_: Exception) {
            "Custom Sound"
        }
    }

    /**
     * Updates or clears the custom sound URI.
     * Passing null resets to the MediGuard default sound.
     */
    fun setCustomSoundUri(context: Context, uri: Uri?, name: String? = null) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        if (uri == null) {
            editor.remove(KEY_CUSTOM_SOUND_URI)
            editor.remove(KEY_CUSTOM_SOUND_NAME)
        } else {
            val resolvedName = name ?: try {
                RingtoneManager.getRingtone(context, uri)?.getTitle(context) ?: "Custom Sound"
            } catch (_: Exception) {
                "Custom Sound"
            }
            editor.putString(KEY_CUSTOM_SOUND_URI, uri.toString())
            editor.putString(KEY_CUSTOM_SOUND_NAME, resolvedName)
        }
        editor.apply()
        setupNotificationChannels(context)
    }

    /**
     * Resets the reminder sound back to MediGuard's signature default.
     */
    fun resetToDefaultSound(context: Context) {
        setCustomSoundUri(context, null, null)
    }

    fun getActiveChannelId(context: Context): String {
        val mode = getSoundMode(context)
        if (mode == SILENT) {
            return CHANNEL_ID_SILENT
        }

        val customUri = getCustomSoundUri(context)
        if (customUri != null && isUriAccessible(context, customUri)) {
            val soundHash = Math.abs(customUri.toString().hashCode())
            return if (mode == SOUND_AND_VIBRATION) {
                "mediguard_reminders_custom_${soundHash}_vibrate"
            } else {
                "mediguard_reminders_custom_${soundHash}_sound"
            }
        }

        return if (mode == SOUND_AND_VIBRATION) {
            CHANNEL_ID_SOUND_VIBRATE
        } else {
            CHANNEL_ID_SOUND_ONLY
        }
    }

    fun setupNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val defaultSoundUri = getDefaultSoundUri(context)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // 1. Base Sound Only Channel (Default MediGuard Signature Chime)
        val soundOnlyChannel = NotificationChannel(
            CHANNEL_ID_SOUND_ONLY,
            "Medicine Reminders (Sound)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Daily medication reminders with audible sound"
            setSound(defaultSoundUri, audioAttributes)
            enableVibration(false)
            enableLights(true)
            lightColor = android.graphics.Color.CYAN
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }
        notificationManager.createNotificationChannel(soundOnlyChannel)

        // 2. Base Sound + Vibration Channel (Default MediGuard Signature Chime)
        val soundVibrateChannel = NotificationChannel(
            CHANNEL_ID_SOUND_VIBRATE,
            "Medicine Reminders (Sound + Vibration)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "High-priority medication reminders with sound and vibration"
            setSound(defaultSoundUri, audioAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 500, 250, 500)
            enableLights(true)
            lightColor = android.graphics.Color.CYAN
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }
        notificationManager.createNotificationChannel(soundVibrateChannel)

        // 3. Silent Channel
        val silentChannel = NotificationChannel(
            CHANNEL_ID_SILENT,
            "Medicine Reminders (Silent)",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Visual medicine reminders without sound or vibration"
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(silentChannel)

        // 3b. Broadcasts & Announcements Channel
        val broadcastChannel = NotificationChannel(
            CHANNEL_ID_BROADCASTS,
            "MediGuard Notices & Announcements",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Important updates, system notices, and doctor direct messages"
            setSound(defaultSoundUri, audioAttributes)
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 400, 200, 400)
            enableLights(true)
            lightColor = android.graphics.Color.GREEN
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(broadcastChannel)

        // 4. Custom sound channels if configured
        val customUri = getCustomSoundUri(context)
        if (customUri != null && isUriAccessible(context, customUri)) {
            val soundHash = Math.abs(customUri.toString().hashCode())
            val soundTitle = getSoundDisplayName(context)

            val customSoundChannel = NotificationChannel(
                "mediguard_reminders_custom_${soundHash}_sound",
                "Medicine Reminders ($soundTitle - Sound)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Medication reminders with custom sound: $soundTitle"
                setSound(customUri, audioAttributes)
                enableVibration(false)
                enableLights(true)
                lightColor = android.graphics.Color.CYAN
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            }
            notificationManager.createNotificationChannel(customSoundChannel)

            val customVibrateChannel = NotificationChannel(
                "mediguard_reminders_custom_${soundHash}_vibrate",
                "Medicine Reminders ($soundTitle - Sound + Vibration)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority medication reminders with custom sound: $soundTitle"
                setSound(customUri, audioAttributes)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 250, 500)
                enableLights(true)
                lightColor = android.graphics.Color.CYAN
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            }
            notificationManager.createNotificationChannel(customVibrateChannel)
        }

        // Clean up previous inactive custom channels
        try {
            val activeChannelId = getActiveChannelId(context)
            notificationManager.notificationChannels.forEach { channel ->
                if (channel.id.startsWith("mediguard_reminders_custom_") && channel.id != activeChannelId) {
                    notificationManager.deleteNotificationChannel(channel.id)
                }
            }
        } catch (_: Exception) {}
    }
}
