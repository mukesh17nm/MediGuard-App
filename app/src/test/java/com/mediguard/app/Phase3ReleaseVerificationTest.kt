package com.mediguard.app

import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.domain.model.AdherenceCalculator
import com.mediguard.app.notifications.NotificationSoundManager
import com.mediguard.app.util.LocaleHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class Phase3ReleaseVerificationTest {

    @Test
    fun testAdherenceCalculatorZeroDosesSafe() {
        val stats = AdherenceCalculator.calculate(emptyList())
        assertEquals(0, stats.adherenceScore)
        assertEquals(0, stats.takenCount)
        assertEquals(0, stats.pendingCount)
        assertEquals(0, stats.missedCount)
        assertEquals(0, stats.totalScheduled)
        assertEquals(0, stats.eligibleCount)
        assertEquals(0, stats.skippedCount)
    }

    @Test
    fun testAdherenceCalculatorCalculationAccuracy() {
        val now = 1000000L
        val doses = listOf(
            DoseHistoryEntity(
                id = UUID.randomUUID().toString(),
                userId = "user1",
                medicineId = "med1",
                scheduleId = "sch1",
                scheduledTimeMs = now - 10000,
                actualActionTimeMs = now - 9000,
                status = "Taken",
                syncStatus = "SYNCED",
                createdAt = now,
                updatedAt = now
            ),
            DoseHistoryEntity(
                id = UUID.randomUUID().toString(),
                userId = "user1",
                medicineId = "med1",
                scheduleId = "sch1",
                scheduledTimeMs = now - 5000,
                actualActionTimeMs = null,
                status = "Missed",
                syncStatus = "SYNCED",
                createdAt = now,
                updatedAt = now
            ),
            DoseHistoryEntity(
                id = UUID.randomUUID().toString(),
                userId = "user1",
                medicineId = "med1",
                scheduleId = "sch1",
                scheduledTimeMs = now + 50000,
                actualActionTimeMs = null,
                status = "Pending",
                syncStatus = "SYNCED",
                createdAt = now,
                updatedAt = now
            )
        )

        val stats = AdherenceCalculator.calculate(doses, now = now)
        assertEquals(1, stats.takenCount)
        assertEquals(1, stats.missedCount)
        assertEquals(1, stats.pendingCount)
        assertEquals(3, stats.totalScheduled)
        assertEquals(2, stats.eligibleCount)
        // 1 taken out of 2 eligible = 50%
        assertEquals(50, stats.adherenceScore)
    }

    @Test
    fun testAdherenceCalculatorExcludesSkippedDosesFromDenominator() {
        val now = 1000000L
        val dosesWithSkip = listOf(
            DoseHistoryEntity(
                id = UUID.randomUUID().toString(),
                userId = "user1",
                medicineId = "med1",
                scheduleId = "sch1",
                scheduledTimeMs = now - 10000,
                actualActionTimeMs = now - 9000,
                status = "Taken",
                syncStatus = "SYNCED",
                createdAt = now,
                updatedAt = now
            ),
            DoseHistoryEntity(
                id = UUID.randomUUID().toString(),
                userId = "user1",
                medicineId = "med1",
                scheduleId = "sch1",
                scheduledTimeMs = now - 5000,
                actualActionTimeMs = now - 4000,
                status = "Skipped",
                syncStatus = "SYNCED",
                createdAt = now,
                updatedAt = now
            )
        )

        val stats = AdherenceCalculator.calculate(dosesWithSkip, now = now)
        assertEquals(1, stats.takenCount)
        assertEquals(1, stats.skippedCount)
        assertEquals(0, stats.missedCount)
        assertEquals(0, stats.pendingCount)
        assertEquals(2, stats.totalScheduled)
        // Skipped is NOT in eligible denominator: eligible = 1 taken + 0 missed = 1
        assertEquals(1, stats.eligibleCount)
        // Score: 1 taken / 1 eligible = 100% adherence (intentionally skipped doses do not penalize user)
        assertEquals(100, stats.adherenceScore)
    }

    @Test
    fun testAdherenceCalculatorAllSkippedDosesReturnsFullScore() {
        val now = 1000000L
        val onlySkipped = listOf(
            DoseHistoryEntity(
                id = UUID.randomUUID().toString(),
                userId = "user1",
                medicineId = "med1",
                scheduleId = "sch1",
                scheduledTimeMs = now - 5000,
                actualActionTimeMs = now - 4000,
                status = "Skipped",
                syncStatus = "SYNCED",
                createdAt = now,
                updatedAt = now
            )
        )

        val stats = AdherenceCalculator.calculate(onlySkipped, now = now)
        assertEquals(0, stats.takenCount)
        assertEquals(1, stats.skippedCount)
        assertEquals(0, stats.missedCount)
        assertEquals(0, stats.eligibleCount)
        assertEquals(1, stats.totalScheduled)
        // With only intentional skips and 0 missed, score stays 100%
        assertEquals(100, stats.adherenceScore)
    }

    @Test
    fun testNotificationSoundChannelsAndModesIntegrity() {
        // Modern 3-mode channels
        assertEquals("mediguard_reminders_sound_only", NotificationSoundManager.CHANNEL_ID_SOUND_ONLY)
        assertEquals("mediguard_reminders_sound_vibrate", NotificationSoundManager.CHANNEL_ID_SOUND_VIBRATE)
        assertEquals("mediguard_reminders_silent", NotificationSoundManager.CHANNEL_ID_SILENT)

        // Modern modes
        assertEquals(0, NotificationSoundManager.SOUND_ONLY)
        assertEquals(1, NotificationSoundManager.SOUND_AND_VIBRATION)
        assertEquals(2, NotificationSoundManager.SILENT)

        // Compatibility aliases
        assertEquals("mediguard_reminders_default", NotificationSoundManager.CHANNEL_ID_DEFAULT)
        assertEquals("mediguard_reminders_alarm", NotificationSoundManager.CHANNEL_ID_ALARM)
        assertEquals(0, NotificationSoundManager.SOUND_DEFAULT)
        assertEquals(1, NotificationSoundManager.SOUND_ALARM)
        assertEquals(2, NotificationSoundManager.SOUND_SILENT)
    }

    @Test
    fun testSupportedLanguagesOnlyThree() {
        val supported = setOf(
            LocaleHelper.LANGUAGE_ENGLISH,
            LocaleHelper.LANGUAGE_TAMIL,
            LocaleHelper.LANGUAGE_HINDI
        )
        assertEquals(3, supported.size)
        assertTrue(supported.contains("en"))
        assertTrue(supported.contains("ta"))
        assertTrue(supported.contains("hi"))
    }
}
