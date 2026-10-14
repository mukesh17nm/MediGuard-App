package com.mediguard.app

import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.domain.model.AdherenceCalculator
import org.junit.Assert.assertEquals
import org.junit.Test

class AdherenceCalculatorTest {

    private fun createDose(
        status: String,
        scheduledTimeMs: Long,
        id: String = java.util.UUID.randomUUID().toString(),
        userId: String = "test-user"
    ): DoseHistoryEntity {
        return DoseHistoryEntity(
            id = id,
            userId = userId,
            medicineId = "med-1",
            scheduleId = "sched-1",
            scheduledTimeMs = scheduledTimeMs,
            actualActionTimeMs = if (status == "Taken") scheduledTimeMs else null,
            status = status,
            syncStatus = "SYNCED",
            createdAt = scheduledTimeMs,
            updatedAt = scheduledTimeMs
        )
    }

    @Test
    fun emptyListReturnsZeroStats() {
        val stats = AdherenceCalculator.calculate(emptyList(), now = 1000000L)
        assertEquals(0, stats.takenCount)
        assertEquals(0, stats.pendingCount)
        assertEquals(0, stats.missedCount)
        assertEquals(0, stats.totalScheduled)
        assertEquals(0, stats.eligibleCount)
        assertEquals(0, stats.adherenceScore)
    }

    @Test
    fun threeTakenZeroMissedOnePendingReturns100Percent() {
        val now = 10_000_000L
        val doses = listOf(
            createDose(status = "Taken", scheduledTimeMs = now - 3600_000L),
            createDose(status = "Taken", scheduledTimeMs = now - 2000_000L),
            createDose(status = "Taken", scheduledTimeMs = now - 1000_000L),
            createDose(status = "Pending", scheduledTimeMs = now + 1000_000L) // Future pending
        )
        val stats = AdherenceCalculator.calculate(doses, now = now)
        assertEquals(3, stats.takenCount)
        assertEquals(1, stats.pendingCount)
        assertEquals(0, stats.missedCount)
        assertEquals(3, stats.eligibleCount) // Pending is strictly excluded from denominator
        assertEquals(100, stats.adherenceScore) // 3 / 3 = 100%
    }

    @Test
    fun threeTakenOneMissedOnePendingReturns75Percent() {
        val now = 10_000_000L
        val doses = listOf(
            createDose(status = "Taken", scheduledTimeMs = now - 4000_000L),
            createDose(status = "Taken", scheduledTimeMs = now - 3000_000L),
            createDose(status = "Taken", scheduledTimeMs = now - 2000_000L),
            createDose(status = "Missed", scheduledTimeMs = now - 1000_000L),
            createDose(status = "Pending", scheduledTimeMs = now + 1000_000L)
        )
        val stats = AdherenceCalculator.calculate(doses, now = now)
        assertEquals(3, stats.takenCount)
        assertEquals(1, stats.pendingCount)
        assertEquals(1, stats.missedCount)
        assertEquals(4, stats.eligibleCount)
        assertEquals(75, stats.adherenceScore) // 3 / 4 = 75%
    }

    @Test
    fun fourTakenOneMissedOnePendingReturns80Percent() {
        val now = 10_000_000L
        val doses = listOf(
            createDose(status = "Taken", scheduledTimeMs = now - 5000_000L),
            createDose(status = "Taken", scheduledTimeMs = now - 4000_000L),
            createDose(status = "Taken", scheduledTimeMs = now - 3000_000L),
            createDose(status = "Taken", scheduledTimeMs = now - 2000_000L),
            createDose(status = "Missed", scheduledTimeMs = now - 1000_000L),
            createDose(status = "Pending", scheduledTimeMs = now + 1000_000L)
        )
        val stats = AdherenceCalculator.calculate(doses, now = now)
        assertEquals(4, stats.takenCount)
        assertEquals(1, stats.pendingCount)
        assertEquals(1, stats.missedCount)
        assertEquals(5, stats.eligibleCount)
        assertEquals(80, stats.adherenceScore) // 4 / 5 = 80%
    }

    @Test
    fun futureDosesNeverCountedAsTakenOrMissed() {
        val now = 10_000_000L
        val doses = listOf(
            createDose(status = "Pending", scheduledTimeMs = now + 3600_000L),
            createDose(status = "Pending", scheduledTimeMs = now + 7200_000L)
        )
        val stats = AdherenceCalculator.calculate(doses, now = now)
        assertEquals(0, stats.takenCount)
        assertEquals(2, stats.pendingCount)
        assertEquals(0, stats.missedCount)
        assertEquals(0, stats.eligibleCount)
        // User has scheduled doses coming up, 0 missed -> 100% on track
        assertEquals(100, stats.adherenceScore)
    }

    @Test
    fun pastDoseWithinGracePeriodIsPending() {
        val now = 10_000_000L
        val gracePeriod = 3600_000L // 60 mins
        // Scheduled 30 minutes ago, still within 60 min grace period
        val doses = listOf(
            createDose(status = "Pending", scheduledTimeMs = now - 1800_000L)
        )
        val stats = AdherenceCalculator.calculate(doses, now = now, gracePeriodMs = gracePeriod)
        assertEquals(0, stats.takenCount)
        assertEquals(1, stats.pendingCount)
        assertEquals(0, stats.missedCount)
        assertEquals(0, stats.eligibleCount)
        assertEquals(100, stats.adherenceScore)
    }

    @Test
    fun pastDoseExceedingGracePeriodIsMissed() {
        val now = 10_000_000L
        val gracePeriod = 3600_000L // 60 mins
        // Scheduled 90 minutes ago, exceeded 60 min grace period
        val doses = listOf(
            createDose(status = "Pending", scheduledTimeMs = now - 5400_000L)
        )
        val stats = AdherenceCalculator.calculate(doses, now = now, gracePeriodMs = gracePeriod)
        assertEquals(0, stats.takenCount)
        assertEquals(0, stats.pendingCount)
        assertEquals(1, stats.missedCount)
        assertEquals(1, stats.eligibleCount)
        assertEquals(0, stats.adherenceScore)
    }
}
