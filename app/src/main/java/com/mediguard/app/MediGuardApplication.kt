package com.mediguard.app

import android.app.Application

import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch


class MediGuardApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Initialize theme and locale from user preferences
        com.mediguard.app.util.ThemePreferences.initTheme(this)
        com.mediguard.app.util.LocaleHelper.initLocale(this)

        // Initialize high-priority notification channels immediately
        com.mediguard.app.notifications.NotificationSoundManager.setupNotificationChannels(this)
        
        // Schedule periodic sync
        com.mediguard.app.data.sync.SyncManager.schedulePeriodicSync(this)

        // Seed mock data for the premium showcase
        GlobalScope.launch {

        }
    }
}
