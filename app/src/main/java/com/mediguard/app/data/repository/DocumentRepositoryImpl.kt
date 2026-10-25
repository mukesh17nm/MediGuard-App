package com.mediguard.app.data.repository

import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.domain.repository.DocumentRepository
import io.github.jan.supabase.postgrest.postgrest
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
            if (userId != "guest") {
                try {
                    val bytes = inputStream.readBytes()
                    // 1. Upload file binary to Supabase Storage bucket 'prescriptions'
                    bucket.upload(objectPath, bytes, upsert = true)

                    // 2. ONLY after storage upload confirms success, insert cloud metadata record
                    val nowIso = java.time.Instant.now().toString()
                    val dto = com.mediguard.app.data.remote.dto.DocumentDto(
                        id = uuid,
                        userId = userId,
                        medicineId = null,
                        fileName = fileName,
                        mimeType = mimeType,
                        objectPath = objectPath,
                        createdAt = nowIso,
                        updatedAt = nowIso
                    )
                    client.postgrest["documents"].upsert(dto)
                    syncStatus = "SYNCED"
                } catch (e: Exception) {
                    // Safe diagnostic logging: do not log medical text or tokens
                    android.util.Log.w("DocumentRepository", "Prescription cloud upload deferred: ${e.message?.take(80)}")
                    syncStatus = "PENDING_INSERT"
                    com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(context)
                }
            } else {
                syncStatus = "LOCAL_ONLY"
            }

            // Persist locally in Room database with local file reference for background sync / offline access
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

    override suspend fun deleteDocument(documentId: String, userId: String) {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.getDatabase(context)
            val doc = db.documentDao().getDocumentById(documentId, userId)
            db.documentDao().hardDeleteDocument(documentId, userId)
            if (doc != null) {
                doc.localPath?.let { path -> runCatching { java.io.File(path).delete() } }
                runCatching { java.io.File(context.filesDir, "prescriptions/${doc.fileName}").delete() }
                runCatching { java.io.File(context.cacheDir, "prescriptions/${doc.fileName}").delete() }

                if (userId != "guest") {
                    runCatching {
                        val remotePath = doc.objectPath ?: "$userId/${doc.id}/${doc.fileName}"
                        bucket.delete(remotePath)
                    }
                    runCatching {
                        client.postgrest["documents"].delete {
                            filter {
                                eq("id", documentId)
                                eq("user_id", userId)
                            }
                        }
                    }
                }
            }
        }
    }

    override suspend fun deleteAllDocuments(userId: String) {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.getDatabase(context)
            val docs = db.documentDao().getAllDocumentsList(userId)
            db.documentDao().hardDeleteAllForUser(userId)
            docs.forEach { doc ->
                doc.localPath?.let { path -> runCatching { java.io.File(path).delete() } }
                runCatching { java.io.File(context.filesDir, "prescriptions/${doc.fileName}").delete() }
                runCatching { java.io.File(context.cacheDir, "prescriptions/${doc.fileName}").delete() }
                if (userId != "guest") {
                    runCatching {
                        val remotePath = doc.objectPath ?: "$userId/${doc.id}/${doc.fileName}"
                        bucket.delete(remotePath)
                    }
                }
            }
            if (userId != "guest") {
                runCatching {
                    client.postgrest["documents"].delete {
                        filter { eq("user_id", userId) }
                    }
                }
            }
        }
    }
}
