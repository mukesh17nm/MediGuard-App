package com.mediguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.mediguard.app.data.local.entity.MedicalMemoryEntity
import com.mediguard.app.data.local.entity.MedicalMemorySummaryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MedicalMemoryDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: MedicalMemoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<MedicalMemoryEntity>)

    @Update
    suspend fun update(item: MedicalMemoryEntity)

    @Query("SELECT * FROM patient_medical_memory WHERE userId = :userId AND deletedAt IS NULL AND isActive = 1 ORDER BY recordedAt DESC")
    suspend fun getActiveMemories(userId: String): List<MedicalMemoryEntity>

    @Query("SELECT * FROM patient_medical_memory WHERE userId = :userId AND deletedAt IS NULL AND isActive = 1 ORDER BY recordedAt DESC")
    fun observeActiveMemories(userId: String): Flow<List<MedicalMemoryEntity>>

    @Query("SELECT * FROM patient_medical_memory WHERE userId = :userId AND category = :category AND deletedAt IS NULL AND isActive = 1 ORDER BY recordedAt DESC")
    suspend fun getMemoriesByCategory(userId: String, category: String): List<MedicalMemoryEntity>

    @Query("SELECT * FROM patient_medical_memory WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getMemoryById(id: String, userId: String): MedicalMemoryEntity?

    @Query("UPDATE patient_medical_memory SET deletedAt = :timestamp, syncStatus = 'PENDING_DELETE', updatedAt = :timestamp WHERE id = :id AND userId = :userId")
    suspend fun softDelete(id: String, userId: String, timestamp: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM patient_medical_memory WHERE id = :id AND userId = :userId")
    suspend fun hardDelete(id: String, userId: String): Int

    @Query("DELETE FROM patient_medical_memory WHERE userId = :userId")
    suspend fun purgeAllUserMemories(userId: String): Int

    @Query("SELECT * FROM patient_medical_memory WHERE userId = :userId AND syncStatus != 'SYNCED'")
    suspend fun getUnsyncedMemories(userId: String): List<MedicalMemoryEntity>

    // Summaries
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSummary(summary: MedicalMemorySummaryEntity)

    @Query("SELECT * FROM patient_memory_summaries WHERE userId = :userId LIMIT 1")
    suspend fun getSummary(userId: String): MedicalMemorySummaryEntity?

    @Query("SELECT * FROM patient_memory_summaries WHERE userId = :userId LIMIT 1")
    fun observeSummary(userId: String): Flow<MedicalMemorySummaryEntity?>

    @Query("DELETE FROM patient_memory_summaries WHERE userId = :userId")
    suspend fun deleteSummary(userId: String): Int
}
