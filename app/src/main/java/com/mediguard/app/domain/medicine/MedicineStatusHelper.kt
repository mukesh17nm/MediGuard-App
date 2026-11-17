package com.mediguard.app.domain.medicine

import com.mediguard.app.data.local.entity.MedicineEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Real-time calculated status of a medication course.
 */
enum class CalculatedMedicineStatus(val displayName: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    EXPIRED("Expired")
}

/**
 * Authoritative dynamic status calculator for MediGuard medicines.
 *
 * Enforces calendar-day boundary rules:
 * - A medicine is valid through its specified end date / expiry date (inclusive).
 * - A medicine transitions to Completed or Expired beginning on the NEXT calendar day (today > endDate / expiryDate).
 * - Uses dynamic local calendar dates via LocalDate.now(zoneId), never hardcoding dates.
 * - Paused status remains distinguishable.
 */
object MedicineStatusHelper {

    private const val EXPIRY_TAG = "EXPIRY:"

    /**
     * Extracts expiryDateMs from notes if present.
     */
    fun extractExpiryDateMs(notes: String?): Long? {
        if (notes.isNullOrBlank()) return null
        val tagIndex = notes.indexOf(EXPIRY_TAG)
        if (tagIndex == -1) return null
        val substr = notes.substring(tagIndex + EXPIRY_TAG.length)
        val endToken = substr.indexOfAny(charArrayOf(' ', '\n', '|', ';', ','))
        val rawVal = if (endToken != -1) substr.substring(0, endToken) else substr
        return rawVal.trim().toLongOrNull()
    }

    /**
     * Embeds expiryDateMs in notes while preserving user's notes text.
     */
    fun embedExpiryDateInNotes(originalNotes: String?, expiryDateMs: Long?): String? {
        val cleanNotes = originalNotes.orEmpty()
            .replace(Regex("""EXPIRY:\d+"""), "")
            .replace(" | ", " ")
            .trim()
        if (expiryDateMs == null || expiryDateMs <= 0L) {
            return cleanNotes.ifEmpty { null }
        }
        val tag = "$EXPIRY_TAG$expiryDateMs"
        return if (cleanNotes.isBlank()) tag else "$cleanNotes | $tag"
    }

    /**
     * Returns the dynamic, real-time status of a medicine based on local calendar dates.
     *
     * Evaluation order:
     * 1. Paused check: If stored status is Paused, it remains Paused.
     * 2. Expiry check: If expiryDate exists and today > expiryDate, status is EXPIRED.
     * 3. End date check: If endDate exists and today > endDate, status is COMPLETED.
     * 4. Stored Completed check: If stored status is Completed and today > startDate, status is COMPLETED.
     * 5. Default: ACTIVE.
     */
    fun getEffectiveStatus(
        medicine: MedicineEntity,
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): CalculatedMedicineStatus {
        val storedStatus = medicine.status.trim()
        if (storedStatus.equals("Paused", ignoreCase = true)) {
            return CalculatedMedicineStatus.PAUSED
        }

        // 1. Safety Priority: Clinical Expiry Date
        val expiryMs = extractExpiryDateMs(medicine.notes)
        if (expiryMs != null && expiryMs > 0L) {
            val expiryLocalDate = Instant.ofEpochMilli(expiryMs).atZone(zoneId).toLocalDate()
            // Medicine is valid THROUGH the expiry date inclusive. Expired on the next calendar day.
            if (today.isAfter(expiryLocalDate)) {
                return CalculatedMedicineStatus.EXPIRED
            }
        }

        // 2. Course End Date
        val endMs = medicine.endDate
        if (endMs != null && endMs > 0L) {
            val endLocalDate = Instant.ofEpochMilli(endMs).atZone(zoneId).toLocalDate()
            // Medicine remains valid through end date inclusive. Completed on the next calendar day.
            if (today.isAfter(endLocalDate)) {
                return CalculatedMedicineStatus.COMPLETED
            }
        }

        // 3. Manually marked Completed in database
        if (storedStatus.equals("Completed", ignoreCase = true)) {
            return CalculatedMedicineStatus.COMPLETED
        }

        return CalculatedMedicineStatus.ACTIVE
    }

    /**
     * Checks if a medicine is active and eligible for today's doses and notifications.
     */
    fun isMedicineActive(
        medicine: MedicineEntity,
        today: LocalDate = LocalDate.now(ZoneId.systemDefault()),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (medicine.deletedAt != null) return false
        val status = getEffectiveStatus(medicine, today, zoneId)
        if (status != CalculatedMedicineStatus.ACTIVE) return false

        // Ensure course start date has begun
        if (medicine.startDate > 0L) {
            val startLocalDate = Instant.ofEpochMilli(medicine.startDate).atZone(zoneId).toLocalDate()
            if (today.isBefore(startLocalDate)) {
                return false
            }
        }
        return true
    }
}
