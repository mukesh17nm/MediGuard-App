package com.mediguard.app

import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.remote.dto.MedicineDto
import com.mediguard.app.data.remote.dto.ScheduleDto
import com.mediguard.app.data.remote.dto.DoseHistoryDto
import com.mediguard.app.data.remote.dto.MessageDto
import com.mediguard.app.data.remote.dto.toDto
import com.mediguard.app.data.remote.dto.toEntity
import io.github.jan.supabase.gotrue.OtpType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class AccountIsolationTest {

    // 1. DTO ISO-8601 Timestamp & PostgreSQL TIMESTAMPTZ Conversion
    @Test
    fun testMedicineDtoTimestampConversion() {
        val nowMs = 1710000000000L
        val entity = MedicineEntity(
            id = UUID.randomUUID().toString(),
            userId = UUID.randomUUID().toString(),
            name = "Amoxicillin",
            strength = "500mg",
            dose = "1 capsule",
            unit = "capsule",
            frequency = "3 times/day",
            startDate = 1710000000000L,
            endDate = 1710600000000L,
            instructions = "Take after food",
            notes = "Finish full course",
            remindersEnabled = true,
            status = "Active",
            syncStatus = "PENDING_INSERT",
            createdAt = nowMs,
            updatedAt = nowMs + 1000L,
            deletedAt = null
        )

        val dto = entity.toDto()

        // Verify converted to ISO-8601 string
        assertTrue(dto.createdAt.contains("T"))
        assertTrue(dto.createdAt.endsWith("Z"))
        assertTrue(dto.updatedAt.contains("T"))
        assertNull(dto.deletedAt)

        // Convert back to Room entity
        val reconstructed = dto.toEntity(syncStatus = "SYNCED")
        assertEquals(nowMs, reconstructed.createdAt)
        assertEquals(nowMs + 1000L, reconstructed.updatedAt)
        assertNull(reconstructed.deletedAt)
        assertEquals("SYNCED", reconstructed.syncStatus)
    }

    @Test
    fun testScheduleAndDoseHistoryDtoTimestampConversion() {
        val nowMs = 1720000000000L
        val schedDto = ScheduleDto(
            id = UUID.randomUUID().toString(),
            userId = UUID.randomUUID().toString(),
            medicineId = UUID.randomUUID().toString(),
            timeOfDay = "08:00 AM",
            createdAt = java.time.Instant.ofEpochMilli(nowMs).toString(),
            updatedAt = java.time.Instant.ofEpochMilli(nowMs).toString(),
            deletedAt = null
        )

        assertEquals(nowMs, schedDto.createdAtEpochMs)
        assertEquals(nowMs, schedDto.updatedAtEpochMs)

        val doseDto = DoseHistoryDto(
            id = UUID.randomUUID().toString(),
            userId = UUID.randomUUID().toString(),
            medicineId = UUID.randomUUID().toString(),
            scheduleId = UUID.randomUUID().toString(),
            scheduledTimeMs = nowMs,
            actualActionTimeMs = nowMs + 5000L,
            status = "Taken",
            createdAt = java.time.Instant.ofEpochMilli(nowMs).toString(),
            updatedAt = java.time.Instant.ofEpochMilli(nowMs).toString()
        )

        assertEquals(nowMs, doseDto.createdAtEpochMs)
        assertEquals("Taken", doseDto.status)
        assertEquals(nowMs + 5000L, doseDto.actualActionTimeMs)
    }

    // 2. UUID Validation & Placeholder Rejection
    @Test
    fun testUuidValidationRejectsPlaceholders() {
        fun isValidUuid(str: String): Boolean = runCatching { UUID.fromString(str) }.isSuccess

        val validUuid1 = UUID.randomUUID().toString()
        val validUuid2 = "550e8400-e29b-41d4-a716-446655440000"

        assertTrue(isValidUuid(validUuid1))
        assertTrue(isValidUuid(validUuid2))

        assertFalse(isValidUuid("local_user"))
        assertFalse(isValidUuid("legacy_local_user"))
        assertFalse(isValidUuid("guest"))
        assertFalse(isValidUuid(""))
        assertFalse(isValidUuid("12345"))
    }

    // 3. Adherence Calculations Across All States
    @Test
    fun testAdherenceCalculations() {
        val now = 20000L

        // Scenario A: 0 total doses scheduled
        val emptyList = emptyList<Pair<Long, String>>()
        val scoreA = calculateAdherence(emptyList, now)
        assertEquals(0, scoreA) // 0% when no medicines exist

        // Scenario B: Doses scheduled in future only (not yet due)
        val futureOnly = listOf(25000L to "Pending", 30000L to "Pending")
        val scoreB = calculateAdherence(futureOnly, now)
        assertEquals(100, scoreB) // 100% on track when nothing is overdue

        // Scenario C: Completed doses (all eligible taken)
        val allTaken = listOf(10000L to "Taken", 15000L to "Taken", 25000L to "Pending")
        val scoreC = calculateAdherence(allTaken, now)
        assertEquals(100, scoreC) // 2/2 eligible taken = 100%

        // Scenario D: Skipped dose counts as not taken
        val skippedDose = listOf(10000L to "Taken", 15000L to "Skipped", 25000L to "Pending")
        val scoreD = calculateAdherence(skippedDose, now)
        assertEquals(50, scoreD) // 1/2 eligible taken = 50%

        // Scenario E: Missed dose counts as not taken
        val missedDose = listOf(5000L to "Missed", 10000L to "Missed", 15000L to "Taken")
        val scoreE = calculateAdherence(missedDose, now)
        assertEquals(33, scoreE) // 1/3 eligible taken = 33%

        // Scenario F: All eligible missed/skipped
        val noneTaken = listOf(10000L to "Missed", 15000L to "Skipped")
        val scoreF = calculateAdherence(noneTaken, now)
        assertEquals(0, scoreF) // 0/2 taken = 0%
    }

    private fun calculateAdherence(doses: List<Pair<Long, String>>, now: Long): Int {
        if (doses.isEmpty()) return 0
        var eligible = 0
        var taken = 0
        for ((time, status) in doses) {
            if (time <= now) {
                eligible++
                if (status == "Taken") taken++
            }
        }
        return if (eligible > 0) (taken * 100) / eligible else 100
    }

    // 4. Strict Isolation Simulation
    @Test
    fun testAccountIsolationRule() {
        val userA = "user-uuid-aaaa-1111"
        val userB = "user-uuid-bbbb-2222"
        val guest = "local_user"

        data class Record(val id: String, val userId: String, val content: String)

        val database = listOf(
            Record("1", userA, "User A Medicine"),
            Record("2", userB, "User B Medicine"),
            Record("3", guest, "Guest Medicine"),
            Record("4", "legacy_local_user", "Legacy Medicine")
        )

        // Strict query rule: WHERE userId = :currentUserId
        val queryForUserA = database.filter { it.userId == userA }
        val queryForUserB = database.filter { it.userId == userB }

        assertEquals(1, queryForUserA.size)
        assertEquals("User A Medicine", queryForUserA.first().content)

        assertEquals(1, queryForUserB.size)
        assertEquals("User B Medicine", queryForUserB.first().content)

        // Neither query contains guest or legacy records
        assertTrue(queryForUserA.none { it.userId == guest || it.userId == "legacy_local_user" })
        assertTrue(queryForUserB.none { it.userId == guest || it.userId == "legacy_local_user" })
    }

    // 5. Distinct OTP Verification Types
    @Test
    fun testOtpVerificationTypesAreDistinct() {
        val signupType = OtpType.Email.EMAIL
        val recoveryType = OtpType.Email.RECOVERY

        assertNotEquals(signupType, recoveryType)
        assertEquals(OtpType.Email.RECOVERY, recoveryType)
    }

    // 6. Guest Claim Validation Logic
    @Test
    fun testGuestClaimValidation() {
        fun validateClaim(guestId: String, targetId: String): Boolean {
            val isTargetUuid = runCatching { UUID.fromString(targetId) }.isSuccess
            if (!isTargetUuid) return false
            val isGuestUuid = runCatching { UUID.fromString(guestId) }.isSuccess
            if (isGuestUuid) return false
            val allowedGuestIds = setOf("guest", "local_user", "legacy_local_user")
            if (!allowedGuestIds.contains(guestId)) return false
            if (guestId == targetId) return false
            return true
        }

        val targetUuid = UUID.randomUUID().toString()
        val userAUuid = UUID.randomUUID().toString()

        // Valid claim
        assertTrue(validateClaim("local_user", targetUuid))
        assertTrue(validateClaim("guest", targetUuid))
        assertTrue(validateClaim("legacy_local_user", targetUuid))

        // Invalid: target is not authenticated UUID
        assertFalse(validateClaim("local_user", "local_user"))
        assertFalse(validateClaim("local_user", "another_guest"))

        // Invalid: guestId is an authenticated user's UUID (prevent account takeover)
        assertFalse(validateClaim(userAUuid, targetUuid))

        // Invalid: identical IDs
        assertFalse(validateClaim(targetUuid, targetUuid))
    }
}
