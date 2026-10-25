package com.mediguard.app.domain.repository

import com.mediguard.app.data.local.entity.DocumentEntity
import kotlinx.coroutines.flow.Flow
import java.io.InputStream

interface DocumentRepository {
    suspend fun uploadPrescription(fileName: String, inputStream: InputStream, localPath: String? = null): String
    suspend fun getPrescriptionUrl(fileName: String): String
    fun getRecentDocuments(userId: String): Flow<List<DocumentEntity>>
    suspend fun updatePrescriptionData(
        documentId: String,
        title: String?,
        patientName: String?,
        diagnosis: String?,
        prescriptionDate: String?,
        ocrText: String?,
        summaryJson: String?,
        medicinesJson: String?,
        medicinesCount: Int,
        status: String
    )
    suspend fun deleteDocument(documentId: String, userId: String)
    suspend fun deleteAllDocuments(userId: String)
}
