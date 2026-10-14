package com.mediguard.app.data.local

import android.content.Context
import androidx.room.withTransaction
import com.mediguard.app.data.sync.SyncManager
import java.util.UUID

data class GuestDataSummary(
    val medicineCount: Int,
    val scheduleCount: Int,
    val doseHistoryCount: Int,
    val messageCount: Int,
    val documentCount: Int
) {
    val totalRecords: Int get() = medicineCount + scheduleCount + doseHistoryCount + messageCount + documentCount
    val hasData: Boolean get() = totalRecords > 0
}

data class GuestClaimResult(
    val medicinesClaimed: Int,
    val schedulesClaimed: Int,
    val dosesClaimed: Int,
    val messagesClaimed: Int,
    val documentsClaimed: Int
)

class GuestDataClaimManager(private val context: Context) {
    private val db = AppDatabase.getDatabase(context)

    suspend fun getGuestSummary(guestUserId: String = "local_user"): GuestDataSummary {
        val medCount = db.medicineDao().getGuestMedicinesCount(guestUserId)
        val schedCount = db.scheduleDao().getGuestSchedulesCount(guestUserId)
        val doseCount = db.doseHistoryDao().getGuestDoseHistoryCount(guestUserId)
        val msgCount = db.messageDao().getGuestMessagesCount(guestUserId)
        val docCount = db.documentDao().getGuestDocumentsCount(guestUserId)

        return GuestDataSummary(
            medicineCount = medCount,
            scheduleCount = schedCount,
            doseHistoryCount = doseCount,
            messageCount = msgCount,
            documentCount = docCount
        )
    }

    suspend fun claimGuestData(guestUserId: String, targetUserId: String): Result<GuestClaimResult> {
        // 1. Verify targetUserId is a valid UUID (must be authenticated Supabase user)
        val isUuid = runCatching { UUID.fromString(targetUserId) }.isSuccess
        if (!isUuid) {
            return Result.failure(IllegalArgumentException("Target account must be a valid authenticated UUID."))
        }

        // 2. Verify guestUserId is NOT an authenticated UUID to prevent account-takeover leaks
        val isGuestUuid = runCatching { UUID.fromString(guestUserId) }.isSuccess
        if (isGuestUuid) {
            return Result.failure(IllegalArgumentException("Cannot claim data from another authenticated account UUID. Only unauthenticated guest profiles are claimable."))
        }

        val allowedGuestIds = setOf("guest", "local_user", "legacy_local_user")
        if (!allowedGuestIds.contains(guestUserId)) {
            return Result.failure(IllegalArgumentException("Invalid guest identifier '$guestUserId'."))
        }

        if (guestUserId == targetUserId) {
            return Result.failure(IllegalArgumentException("Guest ID and Target ID cannot be identical."))
        }

        return try {
            val now = System.currentTimeMillis()
            var medClaimed = 0
            var schedClaimed = 0
            var doseClaimed = 0
            var msgClaimed = 0
            var docClaimed = 0

            db.withTransaction {
                medClaimed = db.medicineDao().claimGuestMedicines(guestUserId, targetUserId, now)
                schedClaimed = db.scheduleDao().claimGuestSchedules(guestUserId, targetUserId, now)
                doseClaimed = db.doseHistoryDao().claimGuestDoseHistory(guestUserId, targetUserId, now)
                msgClaimed = db.messageDao().claimGuestMessages(guestUserId, targetUserId)
                docClaimed = db.documentDao().claimGuestDocuments(guestUserId, targetUserId, now)
            }

            if (medClaimed > 0 || schedClaimed > 0 || doseClaimed > 0 || docClaimed > 0) {
                SyncManager.triggerImmediateSync(context)
            }

            Result.success(
                GuestClaimResult(
                    medicinesClaimed = medClaimed,
                    schedulesClaimed = schedClaimed,
                    dosesClaimed = doseClaimed,
                    messagesClaimed = msgClaimed,
                    documentsClaimed = docClaimed
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
