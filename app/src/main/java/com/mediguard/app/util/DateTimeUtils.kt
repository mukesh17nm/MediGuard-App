package com.mediguard.app.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object DateTimeUtils {
    private val DISPLAY_FORMATTER = DateTimeFormatter.ofPattern("MMM d, yyyy, h:mm a", Locale.getDefault())
    private val DATE_ONLY_FORMATTER = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

    /**
     * Formats various backend timestamp formats (PostgreSQL space-separated, ISO-8601,
     * epoch numbers, date-only) into a readable string in the user's local timezone.
     * Example: "Oct 11, 2026, 1:16 PM"
     */
    fun formatToLocalDisplay(raw: String?, fallback: String = "Recent"): String {
        if (raw.isNullOrBlank()) return fallback
        val trimmed = raw.trim()

        // 1. Check if raw is an epoch timestamp (millis or seconds)
        val asNumber = trimmed.toLongOrNull()
        if (asNumber != null) {
            val instant = if (trimmed.length > 11) {
                Instant.ofEpochMilli(asNumber)
            } else {
                Instant.ofEpochSecond(asNumber)
            }
            return instant.atZone(ZoneId.systemDefault()).format(DISPLAY_FORMATTER)
        }

        // 2. Normalize PostgreSQL space-separated timestamps:
        // "2026-10-11 13:16:30+00" -> "2026-10-11T13:16:30+00"
        val normalized = if (trimmed.contains(' ') && trimmed.length >= 19 && trimmed[10] == ' ') {
            trimmed.substring(0, 10) + 'T' + trimmed.substring(11)
        } else {
            trimmed
        }

        // 3. Try parsing OffsetDateTime / Instant (handles +00, +00:00, Z)
        try {
            val offsetDt = OffsetDateTime.parse(normalized)
            return offsetDt.atZoneSameInstant(ZoneId.systemDefault()).format(DISPLAY_FORMATTER)
        } catch (_: Exception) {}

        try {
            val instant = Instant.parse(normalized)
            return instant.atZone(ZoneId.systemDefault()).format(DISPLAY_FORMATTER)
        } catch (_: Exception) {}

        // 4. Try LocalDateTime (no offset)
        try {
            val localDt = LocalDateTime.parse(normalized)
            return localDt.atZone(ZoneId.systemDefault()).format(DISPLAY_FORMATTER)
        } catch (_: Exception) {}

        // 5. Try LocalDate (date-only: "2026-10-11")
        try {
            val localDate = LocalDate.parse(trimmed.take(10))
            return localDate.format(DATE_ONLY_FORMATTER)
        } catch (_: Exception) {}

        return trimmed
    }
}
