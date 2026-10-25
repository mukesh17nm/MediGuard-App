package com.mediguard.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.mediguard.app.data.local.entity.DocumentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(document: DocumentEntity)

    @Query("SELECT * FROM documents WHERE userId = :userId AND deletedAt IS NULL ORDER BY createdAt DESC")
    fun getAllDocuments(userId: String): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE userId = :userId AND deletedAt IS NULL")
    suspend fun getAllDocumentsList(userId: String): List<DocumentEntity>

    @Query("UPDATE documents SET localPath = :localPath, updatedAt = :timestamp WHERE id = :id")
    suspend fun updateLocalPath(id: String, localPath: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE documents SET title = :title, patientName = :patientName, diagnosis = :diagnosis, prescriptionDate = :prescriptionDate, ocrText = :ocrText, summaryJson = :summaryJson, medicinesJson = :medicinesJson, medicinesCount = :medicinesCount, status = :status, updatedAt = :timestamp WHERE id = :id")
    suspend fun updatePrescriptionData(
        id: String,
        title: String?,
        patientName: String?,
        diagnosis: String?,
        prescriptionDate: String?,
        ocrText: String?,
        summaryJson: String?,
        medicinesJson: String?,
        medicinesCount: Int,
        status: String,
        timestamp: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM documents WHERE syncStatus != 'SYNCED' AND userId = :userId")
    suspend fun getUnsyncedDocuments(userId: String): List<DocumentEntity>

    @Query("SELECT COUNT(*) FROM documents WHERE syncStatus != 'SYNCED' AND userId = :userId")
    suspend fun getUnsyncedCount(userId: String): Int

    @Query("SELECT * FROM documents WHERE id = :documentId AND userId = :userId LIMIT 1")
    suspend fun getDocumentById(documentId: String, userId: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE id = :documentId LIMIT 1")
    suspend fun getDocumentByIdAny(documentId: String): DocumentEntity?

    @Query("DELETE FROM documents WHERE id = :documentId AND userId = :userId")
    suspend fun hardDeleteDocument(documentId: String, userId: String)

    @Query("DELETE FROM documents WHERE userId = :userId")
    suspend fun hardDeleteAllForUser(userId: String)

    @Query("DELETE FROM documents WHERE id = :documentId")
    suspend fun hardDeleteDocumentById(documentId: String)

    @Query("UPDATE documents SET userId = :targetUserId, syncStatus = 'PENDING_INSERT', updatedAt = :timestamp WHERE userId = :guestUserId")
    suspend fun claimGuestDocuments(guestUserId: String, targetUserId: String, timestamp: Long = System.currentTimeMillis()): Int

    @Query("SELECT COUNT(*) FROM documents WHERE userId = :guestUserId AND deletedAt IS NULL")
    suspend fun getGuestDocumentsCount(guestUserId: String): Int
}
