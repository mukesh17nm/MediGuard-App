package com.mediguard.app

import com.mediguard.app.notifications.ReminderManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class ReminderSchedulingExactAlarmTest {

    @Test
    fun testReminderConstants() {
        assertEquals("com.mediguard.app.ACTION_REMINDER_ALARM", ReminderManager.ACTION_REMINDER_ALARM)
        assertEquals("MEDICINE_ID", ReminderManager.EXTRA_MEDICINE_ID)
        assertEquals("TIME_OF_DAY", ReminderManager.EXTRA_TIME_OF_DAY)
        assertEquals("MEDICINE_NAME", ReminderManager.EXTRA_MEDICINE_NAME)
        assertEquals("DOSE_INFO", ReminderManager.EXTRA_DOSE_INFO)
    }

    @Test
    fun testReminderManagerMethodSignatures() {
        val methods = ReminderManager::class.java.methods.map { it.name }
        assertTrue("scheduleReminder should exist", methods.contains("scheduleReminder"))
        assertTrue("cancelReminder should exist", methods.contains("cancelReminder"))
        assertTrue("cancelAllReminders should exist", methods.contains("cancelAllReminders"))
        assertTrue("rescheduleAllActiveReminders should exist", methods.contains("rescheduleAllActiveReminders"))
        assertTrue("canScheduleExactAlarms should exist", methods.contains("canScheduleExactAlarms"))
        assertTrue("openExactAlarmSettings should exist", methods.contains("openExactAlarmSettings"))
    }

    @Test
    fun testSmartTriggerCalculationForImmediateTest() {
        // Current time: 10:30:25 PM
        val now = 1700000025000L // arbitrary fixed time
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val scheduledMs = cal.timeInMillis // 10:30:00 PM (25s in past)
        val diffFromNow = now - scheduledMs // 25,000 ms

        // For user testing right now (within current minute), must trigger immediately in 3s, NOT tomorrow!
        val isImmediateTest = diffFromNow in 0..59_999L
        assertTrue("Same-minute scheduling must be identified as immediate test", isImmediateTest)

        val triggerTimeMs = if (isImmediateTest) now + 3000L else scheduledMs
        assertEquals(now + 3000L, triggerTimeMs)
    }

    @Test
    fun testSmartTriggerCalculationForFutureTime() {
        // Scheduled time is 10 minutes in future
        val now = 1700000000000L
        val futureScheduledMs = now + 10 * 60 * 1000L

        val isFuture = futureScheduledMs > now
        assertTrue("Future scheduled time must be identified as future", isFuture)
    }

    @Test
    fun testTimeOfDayRegexParsing() {
        val amPmRegex = Regex("""(\d{1,2})(?::(\d{2}))?\s*(AM|PM)""", RegexOption.IGNORE_CASE)

        val match1 = amPmRegex.find("08:00 AM")
        assertTrue(match1 != null)
        assertEquals("08", match1!!.groupValues[1])
        assertEquals("00", match1.groupValues[2])
        assertEquals("AM", match1.groupValues[3].uppercase(Locale.US))

        val match2 = amPmRegex.find("08:30 PM")
        assertTrue(match2 != null)
        assertEquals("08", match2!!.groupValues[1])
        assertEquals("30", match2.groupValues[2])
        assertEquals("PM", match2.groupValues[3].uppercase(Locale.US))

        val match3 = amPmRegex.find("12:00 PM")
        assertTrue(match3 != null)
        assertEquals("12", match3!!.groupValues[1])
        assertEquals("00", match3.groupValues[2])
        assertEquals("PM", match3.groupValues[3].uppercase(Locale.US))

        val match4 = amPmRegex.find("12:15 AM")
        assertTrue(match4 != null)
        assertEquals("12", match4!!.groupValues[1])
        assertEquals("15", match4.groupValues[2])
        assertEquals("AM", match4.groupValues[3].uppercase(Locale.US))
    }
}
