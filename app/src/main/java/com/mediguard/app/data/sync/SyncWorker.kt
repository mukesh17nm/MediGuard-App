package com.mediguard.app.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.MedicineDto
import com.mediguard.app.data.remote.dto.ScheduleDto
import com.mediguard.app.data.remote.dto.DoseHistoryDto
import com.mediguard.app.data.remote.dto.DocumentDto
import com.mediguard.app.data.remote.dto.MessageDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.data.remote.dto.toDto
import com.mediguard.app.data.remote.dto.toEntity
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val db = AppDatabase.getDatabase(applicationContext)
            val client = SupabaseService.client
            val session = client.auth.currentSessionOrNull()
                ?: return Result.success() // Can't sync if not logged in

            val userId = session.user?.id ?: return Result.success()
            val isUserUuid = runCatching { UUID.fromString(userId) }.isSuccess
            if (!isUserUuid) {
                // Never attempt to synchronize placeholder accounts (e.g. local_user) to Supabase
                return Result.success()
            }

            SyncManager.syncMutex.withLock {
                var syncErrors = false

                fun isValidUuid(str: String): Boolean = runCatching { UUID.fromString(str) }.isSuccess

                // --- 1. MEDICINES SYNC ---
                val pendingMedicines = db.medicineDao().getUnsyncedMedicines(userId)
                
                for (medicine in pendingMedicines) {
                    if (!isValidUuid(medicine.id) || medicine.userId != userId) {
                        continue
                    }
                    try {
                        if (medicine.syncStatus == "PENDING_DELETE") {
                            client.postgrest["medicines"].delete { filter { eq("id", medicine.id) } }
                            db.medicineDao().hardDeleteMedicine(medicine.id, userId)
                        } else {
                            client.postgrest["medicines"].upsert(medicine.toDto())
                            db.medicineDao().updateSyncStatus(medicine.id, userId, "SYNCED")
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("SyncWorker", "Error syncing medicine ${medicine.id}: ${e.message}")
                        syncErrors = true
                    }
                }

                try {
                    val remoteMedicines = client.postgrest["medicines"]
                        .select { filter { eq("user_id", userId) } }
                        .decodeList<MedicineDto>()

                    for (remoteMed in remoteMedicines) {
                        if (!isValidUuid(remoteMed.id)) continue
                        if (remoteMed.deletedAt != null) {
                            db.medicineDao().hardDeleteMedicine(remoteMed.id, userId)
                            continue
                        }
                        val localMed = db.medicineDao().getMedicineByIdIncludingDeleted(remoteMed.id, userId)
                        if (localMed == null) {
                            db.medicineDao().insertMedicine(remoteMed.toEntity(syncStatus = "SYNCED"))
                        } else if (localMed.syncStatus == "SYNCED" || remoteMed.updatedAtEpochMs > localMed.updatedAt) {
                            db.medicineDao().updateMedicine(remoteMed.toEntity(syncStatus = "SYNCED"))
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("SyncWorker", "Error pulling medicines: ${e.message}")
                    syncErrors = true
                }

                // --- 2. PROFILES SYNC ---
                val pendingProfiles = db.userDao().getUnsyncedUsers(userId)
                for (profile in pendingProfiles) {
                    if (!isValidUuid(profile.id)) continue
                    try {
                        client.postgrest["profiles"].upsert(profile.toDto())
                        db.userDao().insertUser(profile.copy(syncStatus = "SYNCED"))
                    } catch (e: Exception) {
                        syncErrors = true
                    }
                }
                try {
                    val remoteProfile = client.postgrest["profiles"].select { filter { eq("id", userId) } }.decodeSingleOrNull<ProfileDto>()
                    if (remoteProfile != null) {
                        val localProfile = db.userDao().getUserById(userId)
                        if (localProfile == null || localProfile.syncStatus == "SYNCED") {
                            db.userDao().insertUser(remoteProfile.toEntity(syncStatus = "SYNCED"))
                        }
                    }
                } catch (e: Exception) {
                    syncErrors = true
                }

                // --- 3. SCHEDULES SYNC ---
                // Auto-reconcile active medicines with remindersEnabled = true that have 0 schedules in Room
                try {
                    val activeMeds = db.medicineDao().getAllActiveMedicinesWithReminders()
                    val reminderManager = com.mediguard.app.notifications.ReminderManager(applicationContext)
                    for (med in activeMeds) {
                        val localScheds = db.medicineDao().getSchedulesForMedicineLegacy(med.id)
                        if (localScheds.isEmpty() && med.userId == userId) {
                            reminderManager.reconcileMissingSchedules(med)
                        }
                    }
                } catch (_: Exception) {}

                val pendingSchedules = db.scheduleDao().getUnsyncedSchedules(userId)
                for (sched in pendingSchedules) {
                    if (!isValidUuid(sched.id) || !isValidUuid(sched.medicineId) || sched.userId != userId) {
                        android.util.Log.w("SyncWorker", "Skipping schedule id=${sched.id}: invalid UUID or user mismatch")
                        continue
                    }
                    try {
                        if (sched.syncStatus == "PENDING_DELETE" || sched.deletedAt != null) {
                            client.postgrest["medicine_schedules"].delete { filter { eq("id", sched.id) } }
                            db.scheduleDao().hardDeleteSchedule(sched.id, userId)
                        } else {
                            client.postgrest["medicine_schedules"].upsert(sched.toDto())
                            db.scheduleDao().updateSyncStatus(sched.id, userId, "SYNCED")
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("SyncWorker", "Schedule push failed for schedule id=${sched.id} (medId=${sched.medicineId}, status=${sched.syncStatus}): ${e.javaClass.simpleName} - ${e.message?.take(150)}")
                        syncErrors = true
                    }
                }
                try {
                    val remoteSchedules = client.postgrest["medicine_schedules"].select { filter { eq("user_id", userId) } }.decodeList<ScheduleDto>()
                    for (remoteSched in remoteSchedules) {
                        if (!isValidUuid(remoteSched.id)) {
                            android.util.Log.w("SyncWorker", "Skipping remote schedule with invalid UUID")
                            continue
                        }
                        if (remoteSched.deletedAt != null) {
                            db.scheduleDao().hardDeleteSchedule(remoteSched.id, userId)
                            continue
                        }
                        val localSched = db.scheduleDao().getScheduleById(remoteSched.id, userId)
                        if (localSched == null) {
                            val localMed = db.medicineDao().getMedicineById(remoteSched.medicineId, userId)
                                ?: db.medicineDao().getMedicineByIdWithoutUser(remoteSched.medicineId)
                            if (localMed != null) {
                                db.scheduleDao().insert(remoteSched.toEntity(syncStatus = "SYNCED"))
                            } else {
                                android.util.Log.w("SyncWorker", "Skipping remote schedule id=${remoteSched.id}: local parent medicine not found")
                            }
                        } else if (localSched.syncStatus == "SYNCED" || remoteSched.updatedAtEpochMs > localSched.updatedAt) {
                            db.scheduleDao().update(remoteSched.toEntity(syncStatus = "SYNCED"))
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("SyncWorker", "Schedule pull failed: ${e.javaClass.simpleName} - ${e.message?.take(150)}")
                    syncErrors = true
                }

                // --- 4. DOSE HISTORY SYNC ---
                // Reconcile and transition past overdue pending doses (older than 2-hour grace period) to Missed
                try {
                    val twoHoursAgo = System.currentTimeMillis() - (2 * 60 * 60 * 1000L)
                    db.doseHistoryDao().markPastPendingDosesAsMissedForUser(userId, twoHoursAgo)
                } catch (_: Exception) {}

                val pendingHistory = db.doseHistoryDao().getUnsyncedHistory(userId)
                for (hist in pendingHistory) {
                    if (!isValidUuid(hist.id) || !isValidUuid(hist.medicineId) || hist.userId != userId) {
                        continue
                    }
                    try {
                        if (hist.syncStatus == "PENDING_DELETE") {
                            client.postgrest["dose_history"].delete { filter { eq("id", hist.id) } }
                            db.doseHistoryDao().hardDeleteHistory(hist.id, userId)
                        } else {
                            client.postgrest["dose_history"].upsert(hist.toDto())
                            db.doseHistoryDao().updateSyncStatus(hist.id, userId, "SYNCED")
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("SyncWorker", "Error syncing dose history ${hist.id}: ${e.message}", e)
                        syncErrors = true
                    }
                }
                try {
                    val remoteHistory = client.postgrest["dose_history"].select { filter { eq("user_id", userId) } }.decodeList<DoseHistoryDto>()
                    for (remoteHist in remoteHistory) {
                        if (!isValidUuid(remoteHist.id)) continue
                        val localHist = db.doseHistoryDao().getHistoryById(remoteHist.id, userId)
                        if (localHist == null) {
                            db.doseHistoryDao().insert(remoteHist.toEntity(syncStatus = "SYNCED"))
                        } else {
                            val localIsAction = localHist.status == "Taken" || localHist.status == "Missed" || localHist.status == "Skipped"
                            val remoteIsAction = remoteHist.status == "Taken" || remoteHist.status == "Missed" || remoteHist.status == "Skipped"

                            // Never overwrite a local completed action (Taken/Missed/Skipped) with a remote Pending placeholder
                            if (localIsAction && !remoteIsAction) {
                                if (localHist.syncStatus == "SYNCED") {
                                    db.doseHistoryDao().insert(localHist.copy(syncStatus = "PENDING_UPDATE"))
                                }
                                continue
                            }

                            // If local has pending unsynced changes, remote wins ONLY if strictly newer AND represents a newer action
                            if (localHist.syncStatus != "SYNCED") {
                                if (remoteHist.updatedAtEpochMs > localHist.updatedAt && (remoteIsAction || !localIsAction)) {
                                    db.doseHistoryDao().insert(remoteHist.toEntity(syncStatus = "SYNCED"))
                                }
                            } else {
                                // If local is SYNCED, update only if remote is strictly newer or provides an action local didn't have
                                if (remoteHist.updatedAtEpochMs > localHist.updatedAt || (!localIsAction && remoteIsAction)) {
                                    db.doseHistoryDao().insert(remoteHist.toEntity(syncStatus = "SYNCED"))
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    syncErrors = true
                }

                // --- 5. DOCUMENTS SYNC ---
                // A. Reconcile & backfill local prescription files to Supabase Storage if missing
                val allUserDocs = db.documentDao().getAllDocumentsList(userId)
                for (doc in allUserDocs) {
                    if (doc.syncStatus == "PENDING_DELETE" || !isValidUuid(doc.id)) continue
                    val safeFileName = com.mediguard.app.data.repository.DocumentRepositoryImpl.sanitizeFileName(doc.fileName)
                    val localFile = com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                        java.io.File(applicationContext.filesDir, "prescriptions"), safeFileName
                    )?.takeIf { it.exists() && it.isFile }
                        ?: com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                            java.io.File(applicationContext.cacheDir, "prescriptions"), safeFileName
                        )?.takeIf { it.exists() && it.isFile }
                        ?: com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                            applicationContext.filesDir, safeFileName
                        )?.takeIf { it.exists() && it.isFile }
                        ?: com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                            applicationContext.cacheDir, safeFileName
                        )?.takeIf { it.exists() && it.isFile }
                        ?: (doc.localPath?.let { java.io.File(it) })?.takeIf {
                            it.exists() && it.isFile && (
                                it.canonicalPath.startsWith(applicationContext.filesDir.canonicalPath + java.io.File.separator) ||
                                    it.canonicalPath.startsWith(applicationContext.cacheDir.canonicalPath + java.io.File.separator)
                                )
                        }

                    if (localFile != null) {
                        val normalizedPath = if (doc.objectPath.startsWith("guest/")) {
                            "$userId/${doc.id}/$safeFileName"
                        } else {
                            doc.objectPath
                        }
                        try {
                            val bytes = localFile.readBytes()
                            client.storage["prescriptions"].upload(normalizedPath, bytes, upsert = true)

                            val effectiveDoc = doc.copy(
                                objectPath = normalizedPath,
                                localPath = localFile.absolutePath,
                                syncStatus = "SYNCED"
                            )
                            client.postgrest["documents"].upsert(effectiveDoc.toDto())
                            db.documentDao().insertDocument(effectiveDoc)
                        } catch (e: Exception) {
                            android.util.Log.w("SyncWorker", "Prescription storage reconciliation error for ${doc.id}: ${e.message?.take(80)}")
                            syncErrors = true
                        }
                    }
                }

                // B. Handle pending document deletes or pending inserts
                val pendingDocs = db.documentDao().getUnsyncedDocuments(userId)
                for (doc in pendingDocs) {
                    if (!isValidUuid(doc.id) || doc.userId != userId) {
                        continue
                    }
                    try {
                        if (doc.syncStatus == "PENDING_DELETE") {
                            client.postgrest["documents"].delete { filter { eq("id", doc.id) } }
                            db.documentDao().hardDeleteDocument(doc.id, userId)
                        } else {
                            val safeFileName = com.mediguard.app.data.repository.DocumentRepositoryImpl.sanitizeFileName(doc.fileName)
                            var effectiveDoc = doc
                            if (doc.objectPath.startsWith("guest/")) {
                                val normalizedPath = "$userId/${doc.id}/$safeFileName"
                                effectiveDoc = doc.copy(objectPath = normalizedPath)
                            }

                            val localFile = com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                                java.io.File(applicationContext.filesDir, "prescriptions"), safeFileName
                            )?.takeIf { it.exists() && it.isFile }
                                ?: com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                                    java.io.File(applicationContext.cacheDir, "prescriptions"), safeFileName
                                )?.takeIf { it.exists() && it.isFile }
                                ?: com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                                    applicationContext.filesDir, safeFileName
                                )?.takeIf { it.exists() && it.isFile }
                                ?: com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
                                    applicationContext.cacheDir, safeFileName
                                )?.takeIf { it.exists() && it.isFile }
                                ?: (effectiveDoc.localPath?.let { java.io.File(it) })?.takeIf {
                                    it.exists() && it.isFile && (
                                        it.canonicalPath.startsWith(applicationContext.filesDir.canonicalPath + java.io.File.separator) ||
                                            it.canonicalPath.startsWith(applicationContext.cacheDir.canonicalPath + java.io.File.separator)
                                        )
                                }

                            if (localFile != null) {
                                try {
                                    val bytes = localFile.readBytes()
                                    client.storage["prescriptions"].upload(effectiveDoc.objectPath, bytes, upsert = true)
                                } catch (storageEx: Exception) {
                                    android.util.Log.w("SyncWorker", "Prescription storage upload failed: ${storageEx.message?.take(80)}")
                                    syncErrors = true
                                    continue
                                }
                                client.postgrest["documents"].upsert(effectiveDoc.toDto())
                                db.documentDao().insertDocument(effectiveDoc.copy(syncStatus = "SYNCED", localPath = localFile.absolutePath))
                            } else {
                                // If local file is not on this device, sync metadata record
                                client.postgrest["documents"].upsert(effectiveDoc.toDto())
                                db.documentDao().insertDocument(effectiveDoc.copy(syncStatus = "SYNCED"))
                            }
                        }
                    } catch (e: Exception) {
                        syncErrors = true
                    }
                }
                try {
                    val remoteDocs = client.postgrest["documents"].select { filter { eq("user_id", userId) } }.decodeList<DocumentDto>()
                    for (remoteDoc in remoteDocs) {
                        if (!isValidUuid(remoteDoc.id)) continue
                        val localDoc = db.documentDao().getDocumentById(remoteDoc.id, userId)
                        if (localDoc == null || localDoc.syncStatus == "SYNCED") {
                            db.documentDao().insertDocument(remoteDoc.toEntity(syncStatus = "SYNCED"))
                        }
                    }
                } catch (e: Exception) {
                    syncErrors = true
                }

                // --- 6. CHAT MESSAGES SYNC ---
                if (isValidUuid(userId)) {
                    // 1. Push pending local messages to remote using deterministic UUID upsert
                    val pendingMsgs = db.messageDao().getUnsyncedMessages(userId)
                    for (msg in pendingMsgs) {
                        try {
                            val dto = msg.toDto()
                            client.postgrest["messages"].upsert(dto)
                            db.messageDao().updateSyncStatus(msg.id, "SYNCED")
                        } catch (e: Exception) {
                            android.util.Log.w("SyncWorker", "Chat message sync failed: ${e.message?.take(80)}")
                            syncErrors = true
                        }
                    }

                    // 2. Pull remote messages from cloud
                    try {
                        val chatPrefs = applicationContext.getSharedPreferences("mediguard_chat_prefs", Context.MODE_PRIVATE)
                        val lastClearedAt = chatPrefs.getLong("last_chat_cleared_${userId}", 0L)

                        val remoteMsgs = client.postgrest["messages"].select {
                            filter { eq("user_id", userId) }
                            order("created_at", io.github.jan.supabase.postgrest.query.Order.ASCENDING)
                            limit(100)
                        }.decodeList<MessageDto>()

                        for (remoteMsg in remoteMsgs) {
                            val entity = remoteMsg.toEntity(syncStatus = "SYNCED")
                            if (lastClearedAt > 0L && entity.timestamp <= lastClearedAt) {
                                continue
                            }
                            val existing = db.messageDao().getMessageByTimestamp(userId, entity.timestamp)
                            if (existing == null) {
                                db.messageDao().insertMessage(entity)
                            }
                        }
                    } catch (e: Exception) {
                        android.util.Log.w("SyncWorker", "Chat remote fetch failed: ${e.message?.take(80)}")
                        syncErrors = true
                    }
                }

                // --- 7. ADMIN BROADCAST NOTIFICATIONS DELIVERY WITH SOUND ---
                try {
                    com.mediguard.app.notifications.BroadcastNotificationManager.checkAndDeliverBroadcasts(applicationContext)
                } catch (e: Exception) {
                    android.util.Log.w("SyncWorker", "Broadcast notification sync check failed: ${e.message}")
                }

                // --- 8. PATIENT MEDICAL MEMORY SYNC ---
                if (isValidUuid(userId)) {
                    try {
                        val memoryRepo = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(
                            memoryDao = db.medicalMemoryDao(),
                            userDao = db.userDao(),
                            context = applicationContext
                        )
                        // 1. Push pending local memory changes to cloud (respecting tombstone)
                        memoryRepo.syncPendingMemories(userId)
                        // 2. Reconcile / pull latest memories from cloud
                        memoryRepo.restoreAccountMedicalMemory(userId)
                    } catch (e: Exception) {
                        android.util.Log.w("SyncWorker", "Medical memory sync error: ${e.message}")
                        syncErrors = true
                    }
                }

                if (syncErrors) {
                    if (runAttemptCount < 3) return@withLock Result.retry() else return@withLock Result.failure()
                } else {
                    return@withLock Result.success()
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("SyncWorker", "SyncWorker execution failed: ${e.message}", e)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
