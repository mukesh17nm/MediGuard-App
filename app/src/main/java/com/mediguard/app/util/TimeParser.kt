package com.mediguard.app.util

import java.util.Calendar
import java.util.Locale

object TimeParser {

    data class ParsedTime(val hour24: Int, val minute: Int) {
        val hour12: Int get() = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val isPm: Boolean get() = hour24 >= 12
        val amPm: String get() = if (isPm) "PM" else "AM"

        fun format12H(): String = String.format(Locale.US, "%02d:%02d %s", hour12, minute, amPm)
        fun format24H(): String = String.format(Locale.US, "%02d:%02d", hour24, minute)
    }

    /**
     * Parses any time string robustly into (hour24, minute).
     *
     * Supports:
     * - "5:00 PM", "05:00 PM", "5:00 pm", "5:00pm", "5:00 p.m.", "5:00 a.m."
     * - "5.00 PM", "05.00 PM", "5.00 pm", "5.00pm", "5.00 p.m.", "5.00 a.m."
     * - "5 PM", "5PM", "5 pm", "5pm"
     * - "17:00", "08:30", "17.00", "8.00"
     * - "Morning", "Breakfast" -> 08:00
     * - "Afternoon", "Lunch" -> 13:00
     * - "Evening" -> 18:00
     * - "Night", "Dinner", "Bed" -> 20:00
     * - Handles non-breaking spaces (\u00A0, \u202F) produced by Android time pickers.
     */
    fun parseTimeToHourMinute(raw: String, defaultHour: Int = 8, defaultMinute: Int = 0): ParsedTime {
        if (raw.isBlank()) return ParsedTime(defaultHour, defaultMinute)

        val clean = raw.trim()
            .replace("\u00A0", " ")
            .replace("\u202F", " ")
            .uppercase(Locale.US)
            .replace("P.M.", "PM")
            .replace("A.M.", "AM")
            .replace("P.M", "PM")
            .replace("A.M", "AM")

        // 1. 12-hour format with AM/PM (separators : or .) e.g. "05:00 PM", "5.00 PM", "5 PM"
        val amPmRegex = Regex("""(\d{1,2})(?:[:.](\d{2}))?\s*(AM|PM)""", RegexOption.IGNORE_CASE)
        val amPmMatch = amPmRegex.find(clean)
        if (amPmMatch != null) {
            var hour = amPmMatch.groupValues[1].toIntOrNull() ?: defaultHour
            val minute = amPmMatch.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val amPm = amPmMatch.groupValues[3].uppercase(Locale.US)
            if (amPm == "PM" && hour < 12) hour += 12
            if (amPm == "AM" && hour == 12) hour = 0
            return ParsedTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        }

        // 2. 24-hour format (separators : or .) e.g. "17:00", "08:30", "17.00"
        val h24Regex = Regex("""\b([01]?\d|2[0-3])[:.]([0-5]\d)\b""")
        val h24Match = h24Regex.find(clean)
        if (h24Match != null) {
            val hour = h24Match.groupValues[1].toIntOrNull() ?: defaultHour
            val minute = h24Match.groupValues[2].toIntOrNull() ?: 0
            return ParsedTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        }

        // 3. Named presets
        when {
            clean.contains("MORNING") || clean.contains("BREAKFAST") -> return ParsedTime(8, 0)
            clean.contains("AFTERNOON") || clean.contains("LUNCH") -> return ParsedTime(13, 0)
            clean.contains("EVENING") -> return ParsedTime(18, 0)
            clean.contains("NIGHT") || clean.contains("DINNER") || clean.contains("BED") -> return ParsedTime(20, 0)
        }

        return ParsedTime(defaultHour, defaultMinute)
    }

    /**
     * Resolves a timeOfDay string to epoch milliseconds on the specified day.
     */
    fun parseScheduleTimeToDayMs(timeStr: String, dayStartMs: Long): Long {
        val (hour, minute) = parseTimeToHourMinute(timeStr)
        val cal = Calendar.getInstance().apply { timeInMillis = dayStartMs }
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /**
     * Resolves a timeOfDay string to epoch milliseconds on today.
     */
    fun parseScheduleTimeToTodayMs(timeStr: String): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return parseScheduleTimeToDayMs(timeStr, cal.timeInMillis)
    }

    /**
     * Standardizes any valid time string into 12-hour "hh:mm a" format (e.g. "05:00 PM").
     */
    fun normalizeTime12H(raw: String): String {
        return parseTimeToHourMinute(raw).format12H()
    }
}
