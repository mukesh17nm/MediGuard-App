package com.mediguard.app.domain.model

import com.mediguard.app.data.local.entity.DoseHistoryEntity

data class AdherenceStats(
    val takenCount: Int,
    val pendingCount: Int,
    val missedCount: Int,
    val totalScheduled: Int,
    val eligibleCount: Int,
    val adherenceScore: Int,
    val skippedCount: Int = 0
)

object AdherenceCalculator {
    const val DEFAULT_GRACE_PERIOD_MS: Long = 60 * 60 * 1000L // 60 minutes

    /**
     * Calculates adherence stats for a collection of dose history records.
     *
     * Rule:
     * - eligibleCount = takenCount + missedCount (Pending and Skipped doses are strictly excluded from the denominator)
     * - Future doses (scheduledTimeMs > now) are Pending (never counted as taken or missed).
     * - Past doses (scheduledTimeMs <= now):
     *     - If status == "Taken" -> takenCount++
     *     - If status == "Missed" -> missedCount++
     *     - If status == "Skipped" -> skippedCount++ (does not penalize adherence score)
     *     - If status == "Pending":
     *         - If (scheduledTimeMs + gracePeriodMs <= now) -> missedCount++ (grace period elapsed)
     *         - Else -> pendingCount++ (still within grace period)
     * - Adherence %:
     *     - If eligibleCount > 0 -> (takenCount * 100) / eligibleCount
     *     - If eligibleCount == 0 && totalScheduled > 0 -> 100% (user has upcoming/skipped doses and 0 missed)
     *     - If totalScheduled == 0 -> 0% (empty account / no doses scheduled)
     */
    fun calculate(
        doses: List<DoseHistoryEntity>,
        now: Long = System.currentTimeMillis(),
        gracePeriodMs: Long = DEFAULT_GRACE_PERIOD_MS
    ): AdherenceStats {
        if (doses.isEmpty()) {
            return AdherenceStats(
                takenCount = 0,
                pendingCount = 0,
                missedCount = 0,
                totalScheduled = 0,
                eligibleCount = 0,
                adherenceScore = 0,
                skippedCount = 0
            )
        }

        var taken = 0
        var pending = 0
        var missed = 0
        var skipped = 0

        for (dose in doses) {
            when {
                dose.status.equals("Taken", ignoreCase = true) -> {
                    taken++
                }
                dose.status.equals("Missed", ignoreCase = true) -> {
                    missed++
                }
                dose.status.equals("Skipped", ignoreCase = true) -> {
                    skipped++
                }
                dose.scheduledTimeMs > now -> {
                    // Strictly in future: pending
                    pending++
                }
                else -> {
                    // Scheduled in past and not marked Taken/Missed/Skipped
                    if (dose.scheduledTimeMs + gracePeriodMs <= now) {
                        missed++
                    } else {
                        pending++
                    }
                }
            }
        }

        val totalScheduled = doses.size
        val eligible = taken + missed
        val score = when {
            eligible > 0 -> (taken * 100) / eligible
            totalScheduled > 0 -> 100
            else -> 0
        }

        return AdherenceStats(
            takenCount = taken,
            pendingCount = pending,
            missedCount = missed,
            totalScheduled = totalScheduled,
            eligibleCount = eligible,
            adherenceScore = score,
            skippedCount = skipped
        )
    }
}
