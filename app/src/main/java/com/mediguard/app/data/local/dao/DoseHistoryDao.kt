package com.mediguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.mediguard.app.data.local.entity.DoseHistoryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DoseHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(history: DoseHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(histories: List<DoseHistoryEntity>)

    @Update
    suspend fun update(history: DoseHistoryEntity)

    @Query("UPDATE dose_history SET syncStatus = :syncStatus WHERE id = :id AND userId = :userId")
    suspend fun updateSyncStatus(id: String, userId: String, syncStatus: String)

    @Query("SELECT * FROM dose_history WHERE medicineId = :medicineId AND userId = :userId ORDER BY scheduledTimeMs DESC")
    fun getHistoryForMedicine(medicineId: String, userId: String): Flow<List<DoseHistoryEntity>>

    @Query("SELECT * FROM dose_history WHERE userId = :userId AND syncStatus != 'PENDING_DELETE' ORDER BY scheduledTimeMs DESC")
    fun getAllHistory(userId: String): Flow<List<DoseHistoryEntity>>

    @Query("SELECT * FROM dose_history WHERE userId = :userId AND scheduledTimeMs >= :startOfDay AND scheduledTimeMs < :endOfDay AND syncStatus != 'PENDING_DELETE' ORDER BY scheduledTimeMs ASC")
    fun getHistoryForDate(userId: String, startOfDay: Long, endOfDay: Long): Flow<List<DoseHistoryEntity>>

    @Query("SELECT * FROM dose_history WHERE userId = :userId AND scheduledTimeMs >= :startTimeMs AND scheduledTimeMs < :endTimeMs AND syncStatus != 'PENDING_DELETE' ORDER BY scheduledTimeMs ASC")
    fun getHistoryBetween(userId: String, startTimeMs: Long, endTimeMs: Long): Flow<List<DoseHistoryEntity>>

    @Query("UPDATE dose_history SET syncStatus = 'PENDING_DELETE', updatedAt = :timestamp WHERE userId = :userId AND scheduledTimeMs >= :startTimeMs AND scheduledTimeMs < :endTimeMs AND syncStatus = 'SYNCED'")
    suspend fun markHistoryPendingDeleteBetween(userId: String, startTimeMs: Long, endTimeMs: Long, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM dose_history WHERE userId = :userId AND scheduledTimeMs >= :startTimeMs AND scheduledTimeMs < :endTimeMs AND (syncStatus = 'LOCAL_ONLY' OR syncStatus = 'PENDING_INSERT')")
    suspend fun hardDeleteUnsyncedHistoryBetween(userId: String, startTimeMs: Long, endTimeMs: Long)

    @Query("UPDATE dose_history SET syncStatus = 'PENDING_DELETE', updatedAt = :timestamp WHERE userId = :userId AND syncStatus = 'SYNCED'")
    suspend fun markAllHistoryPendingDelete(userId: String, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM dose_history WHERE userId = :userId AND (syncStatus = 'LOCAL_ONLY' OR syncStatus = 'PENDING_INSERT')")
    suspend fun hardDeleteAllUnsyncedHistory(userId: String)
    
    @Query("SELECT * FROM dose_history WHERE userId = :userId AND scheduleId = :scheduleId AND scheduledTimeMs >= :startOfDay AND scheduledTimeMs < :endOfDay LIMIT 1")
    suspend fun getHistoryForScheduleAndDate(userId: String, scheduleId: String, startOfDay: Long, endOfDay: Long): DoseHistoryEntity?

    @Query("SELECT * FROM dose_history WHERE userId = :userId AND medicineId = :medicineId AND scheduledTimeMs >= :startOfDay AND scheduledTimeMs < :endOfDay AND syncStatus != 'PENDING_DELETE' ORDER BY scheduledTimeMs ASC")
    suspend fun getTodayDosesForMedicine(userId: String, medicineId: String, startOfDay: Long, endOfDay: Long): List<DoseHistoryEntity>

    @Query("SELECT * FROM dose_history WHERE medicineId = :medicineId AND scheduledTimeMs >= :startOfDay AND scheduledTimeMs < :endOfDay AND syncStatus != 'PENDING_DELETE' ORDER BY scheduledTimeMs ASC")
    suspend fun getTodayDosesForMedicineAny(medicineId: String, startOfDay: Long, endOfDay: Long): List<DoseHistoryEntity>

    @Query("SELECT * FROM dose_history WHERE userId = :userId AND scheduledTimeMs >= :startOfDay AND scheduledTimeMs < :endOfDay AND syncStatus != 'PENDING_DELETE' ORDER BY scheduledTimeMs ASC")
    suspend fun getTodayDosesSync(userId: String, startOfDay: Long, endOfDay: Long): List<DoseHistoryEntity>

    @Query("UPDATE dose_history SET status = 'Missed', syncStatus = 'PENDING_UPDATE', updatedAt = :timestamp WHERE userId = :userId AND status = 'Pending' AND scheduledTimeMs < :thresholdMs")
    suspend fun markPastPendingDosesAsMissedForUser(userId: String, thresholdMs: Long, timestamp: Long = System.currentTimeMillis()): Int

    @Query("UPDATE dose_history SET status = 'Missed', syncStatus = 'PENDING_UPDATE', updatedAt = :timestamp WHERE status = 'Pending' AND scheduledTimeMs < :thresholdMs")
    suspend fun markPastPendingDosesAsMissed(thresholdMs: Long, timestamp: Long = System.currentTimeMillis()): Int

    @Query("SELECT * FROM dose_history WHERE userId = :userId AND medicineId = :medicineId AND scheduleId = :scheduleId AND scheduledTimeMs = :scheduledTimeMs LIMIT 1")
    suspend fun findExactDose(userId: String, medicineId: String, scheduleId: String, scheduledTimeMs: Long): DoseHistoryEntity?

    @Query("SELECT * FROM dose_history WHERE syncStatus != 'SYNCED' AND userId = :userId")
    suspend fun getUnsyncedHistory(userId: String): List<DoseHistoryEntity>

    @Query("DELETE FROM dose_history WHERE id = :id AND userId = :userId")
    suspend fun hardDeleteHistory(id: String, userId: String)

    @Query("DELETE FROM dose_history WHERE id = :id")
    suspend fun hardDeleteHistoryById(id: String)

    @Query("SELECT * FROM dose_history WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getHistoryById(id: String, userId: String): DoseHistoryEntity?

    @Query("SELECT * FROM dose_history WHERE id = :id LIMIT 1")
    suspend fun getHistoryByIdAny(id: String): DoseHistoryEntity?

    @Query("SELECT COUNT(*) FROM dose_history WHERE syncStatus = 'LOCAL_ONLY' AND userId = :userId")
    suspend fun getLocalOnlyCount(userId: String): Int

    @Query("UPDATE dose_history SET syncStatus = 'PENDING_DELETE', updatedAt = :timestamp WHERE medicineId = :medicineId AND userId = :userId AND status = 'Pending' AND scheduledTimeMs >= :startOfDay AND scheduledTimeMs < :endOfDay AND syncStatus = 'SYNCED'")
    suspend fun markPendingTodayDosesDeleted(userId: String, medicineId: String, startOfDay: Long, endOfDay: Long, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM dose_history WHERE medicineId = :medicineId AND userId = :userId AND status = 'Pending' AND scheduledTimeMs >= :startOfDay AND scheduledTimeMs < :endOfDay AND syncStatus != 'SYNCED'")
    suspend fun hardDeleteUnsyncedPendingTodayDoses(userId: String, medicineId: String, startOfDay: Long, endOfDay: Long)

    @Query("UPDATE dose_history SET userId = :targetUserId, syncStatus = 'PENDING_INSERT', updatedAt = :timestamp WHERE userId = :guestUserId")
    suspend fun claimGuestDoseHistory(guestUserId: String, targetUserId: String, timestamp: Long = System.currentTimeMillis()): Int

    @Query("SELECT COUNT(*) FROM dose_history WHERE userId = :guestUserId")
    suspend fun getGuestDoseHistoryCount(guestUserId: String): Int
}
