package com.mediguard.app.domain.repository

import com.mediguard.app.data.local.entity.DocumentEntity
import kotlinx.coroutines.flow.Flow
import java.io.InputStream

interface DocumentRepository {
    suspend fun uploadPrescription(fileName: String, inputStream: InputStream): String
    suspend fun getPrescriptionUrl(fileName: String): String
    fun getRecentDocuments(userId: String): Flow<List<DocumentEntity>>
}
