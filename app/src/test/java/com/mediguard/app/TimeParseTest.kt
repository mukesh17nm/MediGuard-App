package com.mediguard.app

import com.mediguard.app.util.TimeParser
import org.junit.Assert.assertEquals
import org.junit.Test

class TimeParseTest {

    @Test
    fun testTimeParserComprehensive() {
        // Standard 12H formats
        val t1 = TimeParser.parseTimeToHourMinute("5:00 PM")
        assertEquals(17, t1.hour24)
        assertEquals(0, t1.minute)
        assertEquals("05:00 PM", t1.format12H())

        // Dot separator (e.g. 5.00 PM)
        val t2 = TimeParser.parseTimeToHourMinute("5.00 PM")
        assertEquals(17, t2.hour24)
        assertEquals(0, t2.minute)
        assertEquals("05:00 PM", t2.format12H())

        // Dot with lowercase p.m. (user request: "5.00 p.m")
        val t3 = TimeParser.parseTimeToHourMinute("5.00 p.m")
        assertEquals(17, t3.hour24)
        assertEquals(0, t3.minute)
        assertEquals("05:00 PM", t3.format12H())

        val t4 = TimeParser.parseTimeToHourMinute("5:00 p.m.")
        assertEquals(17, t4.hour24)
        assertEquals(0, t4.minute)

        // 24H formats
        val t5 = TimeParser.parseTimeToHourMinute("17:00")
        assertEquals(17, t5.hour24)
        assertEquals(0, t5.minute)
        assertEquals("05:00 PM", t5.format12H())

        val t6 = TimeParser.parseTimeToHourMinute("08:30")
        assertEquals(8, t6.hour24)
        assertEquals(30, t6.minute)
        assertEquals("08:30 AM", t6.format12H())

        // Morning / Night Presets
        val t7 = TimeParser.parseTimeToHourMinute("Morning")
        assertEquals(8, t7.hour24)
        assertEquals(0, t7.minute)
        assertEquals("08:00 AM", t7.format12H())

        val t8 = TimeParser.parseTimeToHourMinute("Night")
        assertEquals(20, t8.hour24)
        assertEquals(0, t8.minute)
        assertEquals("08:00 PM", t8.format12H())

        // Non-breaking space
        val t9 = TimeParser.parseTimeToHourMinute("05:00\u202FPM")
        assertEquals(17, t9.hour24)
        assertEquals(0, t9.minute)
        assertEquals("05:00 PM", t9.format12H())
    }
}
