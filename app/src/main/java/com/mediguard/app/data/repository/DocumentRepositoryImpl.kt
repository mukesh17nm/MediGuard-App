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

    override suspend fun uploadPrescription(fileName: String, inputStream: InputStream): String {
        return withContext(Dispatchers.IO) {
            val userId = client.auth.currentSessionOrNull()?.user?.id 
                ?: throw Exception("User not authenticated")
                
            val uuid = UUID.randomUUID().toString()
            val objectPath = "$userId/$uuid/$fileName"
            
            val bytes = inputStream.readBytes()
            bucket.upload(objectPath, bytes, upsert = true)
            
            val mimeType = if (fileName.endsWith(".pdf")) "application/pdf" else "image/jpeg"
            
            // Persist locally
            val document = DocumentEntity(
                id = uuid,
                userId = userId,
                medicineId = null,
                fileName = fileName,
                mimeType = mimeType,
                objectPath = objectPath,
                syncStatus = "PENDING_INSERT"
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
            
            objectPath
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
