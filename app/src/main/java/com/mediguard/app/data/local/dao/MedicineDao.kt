package com.mediguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Dao
interface MedicineDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMedicine(medicine: MedicineEntity)

    @androidx.room.Update
    suspend fun updateMedicine(medicine: MedicineEntity)

    @Query("UPDATE medicines SET syncStatus = :syncStatus WHERE id = :id AND userId = :userId")
    suspend fun updateSyncStatus(id: String, userId: String, syncStatus: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSchedules(schedules: List<ScheduleEntity>)

    @Query("UPDATE schedules SET deletedAt = :timestamp, syncStatus = 'PENDING_DELETE' WHERE medicineId = :medicineId AND userId = :userId AND deletedAt IS NULL")
    suspend fun softDeleteSchedulesForMedicine(medicineId: String, userId: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE medicines SET status = :status, syncStatus = 'PENDING_UPDATE', updatedAt = :timestamp WHERE id = :id AND userId = :userId")
    suspend fun updateMedicineStatus(id: String, userId: String, status: String, timestamp: Long = System.currentTimeMillis())

    @Transaction
    suspend fun insertMedicineWithSchedules(medicine: MedicineEntity, schedules: List<String>): String {
        insertMedicine(medicine)
        val scheduleEntities = schedules.map { time ->
            ScheduleEntity(
                id = UUID.randomUUID().toString(),
                userId = medicine.userId,
                medicineId = medicine.id,
                timeOfDay = time,
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                deletedAt = null
            )
        }
        insertSchedules(scheduleEntities)
        return medicine.id
    }

    @Transaction
    suspend fun updateMedicineWithSchedules(medicine: MedicineEntity, schedules: List<String>): String {
        updateMedicine(medicine)
        softDeleteSchedulesForMedicine(medicine.id, medicine.userId)
        val scheduleEntities = schedules.map { time ->
            ScheduleEntity(
                id = UUID.randomUUID().toString(),
                userId = medicine.userId,
                medicineId = medicine.id,
                timeOfDay = time,
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                deletedAt = null
            )
        }
        insertSchedules(scheduleEntities)
        return medicine.id
    }

    @Query("SELECT * FROM medicines WHERE deletedAt IS NULL AND userId = :userId ORDER BY name ASC")
    fun getAllMedicines(userId: String): Flow<List<MedicineEntity>>

    @Query("SELECT * FROM medicines WHERE deletedAt IS NULL AND userId = :userId ORDER BY name ASC")
    suspend fun getAllMedicinesList(userId: String): List<MedicineEntity>

    @Query("SELECT * FROM medicines WHERE id = :id AND userId = :userId AND deletedAt IS NULL LIMIT 1")
    suspend fun getMedicineById(id: String, userId: String): MedicineEntity?

    @Query("SELECT * FROM medicines WHERE id = :id AND deletedAt IS NULL LIMIT 1")
    suspend fun getMedicineByIdWithoutUser(id: String): MedicineEntity?

    @Query("SELECT * FROM medicines WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getMedicineByIdIncludingDeleted(id: String, userId: String): MedicineEntity?

    @Query("SELECT * FROM medicines WHERE id = :id LIMIT 1")
    suspend fun getMedicineByIdIncludingDeletedAny(id: String): MedicineEntity?

    @Query("SELECT * FROM schedules WHERE medicineId = :medicineId AND userId = :userId AND deletedAt IS NULL")
    suspend fun getSchedulesForMedicine(medicineId: String, userId: String): List<ScheduleEntity>

    @Query("SELECT * FROM schedules WHERE medicineId = :medicineId AND deletedAt IS NULL")
    suspend fun getSchedulesForMedicineLegacy(medicineId: String): List<ScheduleEntity>
    
    @Query("UPDATE medicines SET deletedAt = :timestamp, syncStatus = 'PENDING_DELETE' WHERE id = :id AND userId = :userId")
    suspend fun deleteMedicine(id: String, userId: String, timestamp: Long = System.currentTimeMillis())

    @Query("DELETE FROM medicines WHERE id = :id AND userId = :userId")
    suspend fun hardDeleteMedicine(id: String, userId: String)

    @Query("DELETE FROM medicines WHERE id = :id")
    suspend fun hardDeleteMedicineById(id: String)

    @Query("SELECT * FROM medicines WHERE syncStatus != 'SYNCED' AND userId = :userId")
    suspend fun getUnsyncedMedicines(userId: String): List<MedicineEntity>

    @Query("SELECT COUNT(*) FROM medicines WHERE syncStatus != 'SYNCED' AND userId = :userId")
    suspend fun getUnsyncedCount(userId: String): Int

    @Query("UPDATE medicines SET userId = :targetUserId, syncStatus = 'PENDING_INSERT', updatedAt = :timestamp WHERE userId = :guestUserId")
    suspend fun claimGuestMedicines(guestUserId: String, targetUserId: String, timestamp: Long = System.currentTimeMillis()): Int

    @Query("SELECT COUNT(*) FROM medicines WHERE userId = :guestUserId AND deletedAt IS NULL")
    suspend fun getGuestMedicinesCount(guestUserId: String): Int

    @Query("SELECT * FROM medicines WHERE deletedAt IS NULL AND status = 'Active' AND remindersEnabled = 1")
    suspend fun getAllActiveMedicinesWithReminders(): List<MedicineEntity>

    @Query("SELECT * FROM medicines WHERE deletedAt IS NULL AND userId = :userId AND status = 'Active' AND remindersEnabled = 1")
    suspend fun getActiveMedicinesWithRemindersForUser(userId: String): List<MedicineEntity>

    @Query("SELECT * FROM medicines WHERE deletedAt IS NULL AND userId = :userId")
    suspend fun getAllMedicinesForUser(userId: String): List<MedicineEntity>
}
