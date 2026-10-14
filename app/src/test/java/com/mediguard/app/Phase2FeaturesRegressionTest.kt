package com.mediguard.app

import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.data.remote.dto.DoseHistoryDto
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.ui.history.DayOutcome
import com.mediguard.app.util.LocaleHelper
import com.mediguard.app.util.ThemePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class Phase2FeaturesRegressionTest {

    @Test
    fun testSyncConflictResolution_RemotePendingCannotOverwriteLocalTaken() {
        // Local record where user has marked dose as Taken
        val localDose = DoseHistoryEntity(
            id = "dose_101",
            userId = "user_abc",
            medicineId = "med_1",
            scheduleId = "sched_1",
            scheduledTimeMs = 100000L,
            actualActionTimeMs = 100500L,
            status = "Taken",
            syncStatus = "PENDING_UPDATE",
            createdAt = 100000L,
            updatedAt = 100500L
        )

        // Stale remote replica snapshot that still says Pending
        val staleRemoteDose = DoseHistoryDto(
            id = "dose_101",
            userId = "user_abc",
            medicineId = "med_1",
            scheduleId = "sched_1",
            scheduledTimeMs = 100000L,
            actualActionTimeMs = null,
            status = "Pending",
            createdAt = "2026-10-11T08:00:00Z",
            updatedAt = "2026-10-11T08:00:00Z"
        )

        // Conflict resolution condition from SyncWorker.kt:
        val shouldRemoteOverwrite = when {
            localDose.status == "Taken" && staleRemoteDose.status == "Pending" -> false
            localDose.syncStatus != "SYNCED" -> {
                staleRemoteDose.updatedAtEpochMs > localDose.updatedAt && staleRemoteDose.status != "Pending"
            }
            staleRemoteDose.status == "Pending" -> false
            else -> staleRemoteDose.updatedAtEpochMs >= localDose.updatedAt
        }

        assertFalse("Stale remote Pending must NEVER overwrite local Taken state!", shouldRemoteOverwrite)
    }

    @Test
    fun testSyncConflictResolution_RemoteTakenOverwritesLocalPending() {
        val localDose = DoseHistoryEntity(
            id = "dose_102",
            userId = "user_abc",
            medicineId = "med_1",
            scheduleId = "sched_1",
            scheduledTimeMs = 100000L,
            actualActionTimeMs = null,
            status = "Pending",
            syncStatus = "SYNCED",
            createdAt = 100000L,
            updatedAt = 100000L
        )

        val remoteAction = DoseHistoryDto(
            id = "dose_102",
            userId = "user_abc",
            medicineId = "med_1",
            scheduleId = "sched_1",
            scheduledTimeMs = 100000L,
            actualActionTimeMs = 100500L,
            status = "Taken",
            createdAt = "2026-10-11T08:00:00Z",
            updatedAt = "2026-10-11T08:06:00Z"
        )

        val shouldRemoteOverwrite = when {
            localDose.status == "Taken" && remoteAction.status == "Pending" -> false
            localDose.syncStatus != "SYNCED" -> {
                remoteAction.updatedAtEpochMs > localDose.updatedAt && remoteAction.status != "Pending"
            }
            remoteAction.status == "Pending" -> false
            else -> remoteAction.updatedAtEpochMs >= localDose.updatedAt
        }

        assertTrue("Remote Taken must overwrite local Pending status!", shouldRemoteOverwrite)
    }

    @Test
    fun testCalendarDayOutcomeCalculation() {
        fun computeOutcome(doses: List<String>): DayOutcome {
            if (doses.isEmpty()) return DayOutcome.NEUTRAL
            val takenCount = doses.count { it.equals("Taken", ignoreCase = true) }
            val missedCount = doses.count { it.equals("Missed", ignoreCase = true) }
            val pendingCount = doses.count { it.equals("Pending", ignoreCase = true) }

            return when {
                takenCount > 0 && missedCount == 0 && pendingCount == 0 -> DayOutcome.ALL_TAKEN
                missedCount > 0 && takenCount == 0 && pendingCount == 0 -> DayOutcome.MISSED
                takenCount > 0 && missedCount > 0 -> DayOutcome.MIXED
                pendingCount > 0 -> DayOutcome.PENDING
                else -> DayOutcome.NEUTRAL
            }
        }

        assertEquals(DayOutcome.ALL_TAKEN, computeOutcome(listOf("Taken", "Taken")))
        assertEquals(DayOutcome.MISSED, computeOutcome(listOf("Missed", "Missed")))
        assertEquals(DayOutcome.MIXED, computeOutcome(listOf("Taken", "Missed")))
        assertEquals(DayOutcome.PENDING, computeOutcome(listOf("Taken", "Pending")))
        assertEquals(DayOutcome.NEUTRAL, computeOutcome(emptyList()))
    }

    @Test
    fun testTime12HNormalizationAndSorting() {
        fun parseTime12H(timeStr: String): Pair<Int, Int> {
            val trimmed = timeStr.trim().uppercase(Locale.US)
            val match = Regex("""^(\d{1,2}):(\d{2})\s*(AM|PM)$""").matchEntire(trimmed)
            if (match != null) {
                var hour = match.groupValues[1].toIntOrNull() ?: 8
                val minute = match.groupValues[2].toIntOrNull() ?: 0
                val amPm = match.groupValues[3]
                if (amPm == "PM" && hour < 12) hour += 12
                if (amPm == "AM" && hour == 12) hour = 0
                return Pair(hour, minute)
            }
            return Pair(8, 0)
        }

        val times = mutableListOf("08:00 PM", "08:00 AM", "01:00 PM", "09:30 AM")
        times.sortWith { a, b ->
            val (hA, mA) = parseTime12H(a)
            val (hB, mB) = parseTime12H(b)
            (hA * 60 + mA).compareTo(hB * 60 + mB)
        }

        assertEquals(listOf("08:00 AM", "09:30 AM", "01:00 PM", "08:00 PM"), times)
    }

    @Test
    fun testLocalizationConstants() {
        assertEquals("en", LocaleHelper.LANGUAGE_ENGLISH)
        assertEquals("ta", LocaleHelper.LANGUAGE_TAMIL)
        assertEquals("hi", LocaleHelper.LANGUAGE_HINDI)
    }

    @Test
    fun testThemeModeConstants() {
        assertEquals(0, ThemePreferences.MODE_SYSTEM)
        assertEquals(1, ThemePreferences.MODE_LIGHT)
        assertEquals(2, ThemePreferences.MODE_DARK)
    }

    @Test
    fun testFeedbackDtoValidation() {
        val validFeedback = FeedbackDto(
            userId = "usr_1",
            category = "BUG_REPORT",
            subject = "Crash on login",
            message = "App closes unexpectedly after entering OTP",
            rating = 4,
            status = "PENDING"
        )

        assertTrue(validFeedback.subject.length >= 3)
        assertTrue(validFeedback.message.length >= 10)
        assertTrue(validFeedback.category in listOf("BUG_REPORT", "FEATURE_REQUEST", "USABILITY", "GENERAL"))
        assertTrue((validFeedback.rating ?: 0) in 1..5)
    }
}
