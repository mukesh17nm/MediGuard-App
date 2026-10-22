package com.mediguard.app

import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.text.SimpleDateFormat

class TimeParseTest {
    @Test
    fun testTimeParse() {
        println("Result: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(getCalendarForTime("10:55 PM").time))
        println("Result: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(getCalendarForTime("02:00 PM").time))
        println("Result: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(getCalendarForTime("12:00 AM").time))
        println("Result: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(getCalendarForTime("12:00 PM").time))
    }

    private fun getCalendarForTime(timeOfDay: String): Calendar {
        val calendar = Calendar.getInstance()
        val trimmed = timeOfDay.trim().uppercase(Locale.US)

        val amPmRegex = Regex("""(\d{1,2})(?::(\d{2}))?\s*(AM|PM)""", RegexOption.IGNORE_CASE)
        val matchAmPm = amPmRegex.find(trimmed)
        if (matchAmPm != null) {
            var hour = matchAmPm.groupValues[1].toIntOrNull() ?: 8
            val minute = matchAmPm.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val amPm = matchAmPm.groupValues[3].uppercase(Locale.US)
            if (amPm == "PM" && hour < 12) hour += 12
            if (amPm == "AM" && hour == 12) hour = 0
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, minute)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return calendar
        }
        return calendar
    }
}
