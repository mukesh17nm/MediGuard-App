package com.mediguard.app.data.repository

import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.domain.repository.DocumentRepository
import io.github.jan.supabase.storage.storage
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import kotlin.time.Duration.Companion.hours

import android.content.Context
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.local.entity.DocumentEntity
import io.github.jan.supabase.gotrue.auth
import java.util.UUID

class DocumentRepositoryImpl(private val context: Context) : DocumentRepository {

    private val client = SupabaseService.client
    private val bucket = client.storage["prescriptions"]

    override suspend fun uploadPrescription(fileName: String, inputStream: InputStream, localPath: String?): String {
        return withContext(Dispatchers.IO) {
            val userId = client.auth.currentSessionOrNull()?.user?.id ?: "guest"
            val uuid = UUID.randomUUID().toString()
            val objectPath = "$userId/$uuid/$fileName"
            val mimeType = if (fileName.endsWith(".pdf", ignoreCase = true)) "application/pdf" else "image/jpeg"

            var syncStatus = "PENDING_INSERT"
            try {
                if (userId != "guest") {
                    val bytes = inputStream.readBytes()
                    bucket.upload(objectPath, bytes, upsert = true)
                    syncStatus = "SYNCED"
                } else {
                    syncStatus = "LOCAL_ONLY"
                }
            } catch (_: Exception) {
                // If offline or network unavailable, continue with local persistence
                syncStatus = "PENDING_INSERT"
            }

            // Persist locally in Room database
            val document = DocumentEntity(
                id = uuid,
                userId = userId,
                medicineId = null,
                fileName = fileName,
                mimeType = mimeType,
                objectPath = objectPath,
                syncStatus = syncStatus,
                localPath = localPath,
                status = "UPLOADED"
            )
            val db = AppDatabase.getDatabase(context)
            db.documentDao().insertDocument(document)

            try {
                com.mediguard.app.util.UserActivityTracker.recordEvent(
                    userId = userId,
                    eventType = "PRESCRIPTION_UPLOADED",
                    title = "Prescription Uploaded: $fileName",
                    details = objectPath
                )
            } catch (_: Exception) {}

            uuid
        }
    }

    override suspend fun updatePrescriptionData(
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
    ) {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.getDatabase(context)
            db.documentDao().updatePrescriptionData(
                id = documentId,
                title = title,
                patientName = patientName,
                diagnosis = diagnosis,
                prescriptionDate = prescriptionDate,
                ocrText = ocrText,
                summaryJson = summaryJson,
                medicinesJson = medicinesJson,
                medicinesCount = medicinesCount,
                status = status
            )
        }
    }

    override suspend fun getPrescriptionUrl(fileName: String): String {
        return bucket.createSignedUrl(fileName, expiresIn = 1.hours) 
    }

    override fun getRecentDocuments(userId: String): kotlinx.coroutines.flow.Flow<List<DocumentEntity>> {
        val db = AppDatabase.getDatabase(context)
        return db.documentDao().getAllDocuments(userId)
    }
}
