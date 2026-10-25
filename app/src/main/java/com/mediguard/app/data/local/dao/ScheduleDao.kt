package com.mediguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mediguard.app.data.local.entity.ScheduleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScheduleDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(schedule: ScheduleEntity)

    @androidx.room.Update
    suspend fun update(schedule: ScheduleEntity)

    @Query("UPDATE schedules SET syncStatus = :syncStatus WHERE id = :id AND userId = :userId")
    suspend fun updateSyncStatus(id: String, userId: String, syncStatus: String)

    @Query("SELECT * FROM schedules WHERE medicineId = :medicineId AND userId = :userId AND deletedAt IS NULL")
    fun getSchedulesForMedicine(medicineId: String, userId: String): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules WHERE medicineId = :medicineId AND deletedAt IS NULL")
    fun getSchedulesForMedicineAny(medicineId: String): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules WHERE syncStatus != 'SYNCED' AND userId = :userId")
    suspend fun getUnsyncedSchedules(userId: String): List<ScheduleEntity>

    @Query("DELETE FROM schedules WHERE id = :id AND userId = :userId")
    suspend fun hardDeleteSchedule(id: String, userId: String)

    @Query("DELETE FROM schedules WHERE id = :id")
    suspend fun hardDeleteScheduleById(id: String)

    @Query("SELECT * FROM schedules WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getScheduleById(id: String, userId: String): ScheduleEntity?

    @Query("SELECT * FROM schedules WHERE id = :id LIMIT 1")
    suspend fun getScheduleByIdAny(id: String): ScheduleEntity?

    @Query("UPDATE schedules SET userId = :targetUserId, syncStatus = 'PENDING_INSERT', updatedAt = :timestamp WHERE userId = :guestUserId")
    suspend fun claimGuestSchedules(guestUserId: String, targetUserId: String, timestamp: Long = System.currentTimeMillis()): Int

    @Query("SELECT COUNT(*) FROM schedules WHERE userId = :guestUserId AND deletedAt IS NULL")
    suspend fun getGuestSchedulesCount(guestUserId: String): Int
}
