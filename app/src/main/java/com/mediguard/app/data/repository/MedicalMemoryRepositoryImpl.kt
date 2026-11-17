package com.mediguard.app.data.repository

import android.content.Context
import com.mediguard.app.data.local.dao.MedicalMemoryDao
import com.mediguard.app.data.local.dao.UserDao
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.MedicalMemoryDto
import com.mediguard.app.data.remote.dto.MedicalMemorySummaryDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.data.remote.dto.toDomain
import com.mediguard.app.data.remote.dto.toDto
import com.mediguard.app.data.remote.dto.toEntity
import com.mediguard.app.domain.medicalmemory.MedicalMemoryCategory
import com.mediguard.app.domain.medicalmemory.MedicalMemoryItem
import com.mediguard.app.domain.medicalmemory.MedicalMemoryProcessor
import com.mediguard.app.domain.medicalmemory.MedicalMemoryRepository
import com.mediguard.app.domain.medicalmemory.PatientMedicalMemorySummary
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

class MedicalMemoryRepositoryImpl(
    private val memoryDao: MedicalMemoryDao,
    private val userDao: UserDao? = null,
    private val context: Context
) : MedicalMemoryRepository {

    constructor(memoryDao: MedicalMemoryDao, context: Context) : this(
        memoryDao = memoryDao,
        userDao = null,
        context = context
    )

    private val prefs = context.getSharedPreferences("medical_memory_prefs", Context.MODE_PRIVATE)

    override suspend fun getActiveMemories(userId: String): List<MedicalMemoryItem> = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext emptyList()
        val erasedAtMs = getMemoryErasedTimestamp(userId)

        // 1. Fetch from local Room cache first (offline first)
        val local = memoryDao.getActiveMemories(userId)
            .map { it.toDomain() }
            .filter { erasedAtMs == null || it.recordedAt > erasedAtMs }

        // 2. Try fetching from Supabase if online and registered user
        if (isOnlineUser(userId)) {
            try {
                val remoteList = SupabaseService.client.postgrest["patient_medical_memory"]
                    .select {
                        filter {
                            eq("user_id", userId)
                            eq("is_active", true)
                            exact("deleted_at", null)
                        }
                    }.decodeList<MedicalMemoryDto>()

                if (remoteList.isNotEmpty()) {
                    val remoteItems = remoteList
                        .filter { it.userId == userId }
                        .map { it.toDomain(syncStatus = "SYNCED") }
                        .filter { erasedAtMs == null || it.recordedAt > erasedAtMs }

                    memoryDao.insertAll(remoteItems.map { it.toEntity(syncStatusOverride = "SYNCED") })
                    return@withContext remoteItems
                }
            } catch (_: Exception) {
                // Return local cache on network failure
            }
        }

        return@withContext local
    }

    override suspend fun getMemoriesByCategory(
        userId: String,
        category: MedicalMemoryCategory
    ): List<MedicalMemoryItem> = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext emptyList()
        val erasedAtMs = getMemoryErasedTimestamp(userId)
        val local = memoryDao.getMemoriesByCategory(userId, category.name)
            .map { it.toDomain() }
            .filter { erasedAtMs == null || it.recordedAt > erasedAtMs }
        return@withContext local
    }

    override suspend fun getProfileMemory(userId: String): MedicalMemoryItem? = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext null
        val profileMem = memoryDao.getMemoriesByCategory(userId, MedicalMemoryCategory.PERSONAL_PROFILE.name).firstOrNull()?.toDomain()
        if (profileMem != null) return@withContext profileMem

        // Fallback: build from Room UserEntity if memory item is not yet initialized
        val userEntity = userDao?.getUserById(userId) ?: return@withContext null
        val profileItems = MedicalMemoryProcessor.processProfileUpdate(
            userId = userId,
            fullName = userEntity.fullName,
            dob = userEntity.dob,
            bloodGroup = userEntity.bloodGroup,
            memoryErasedAt = getMemoryErasedTimestamp(userId)
        )
        profileItems.firstOrNull()
    }

    override suspend fun saveMemory(item: MedicalMemoryItem): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (!isMemoryEnabled(item.userId)) {
                return@withContext Result.success(Unit) // Silently skip if user disabled memory collection
            }
            val erasedAt = getMemoryErasedTimestamp(item.userId)
            if (erasedAt != null && item.recordedAt <= erasedAt) {
                return@withContext Result.success(Unit) // Skip erased records
            }

            val isRegistered = isOnlineUser(item.userId)
            val syncStatus = if (isRegistered) "PENDING_INSERT" else "LOCAL_ONLY"
            val effectiveItem = item.copy(syncStatus = syncStatus)

            // Local save
            memoryDao.insert(effectiveItem.toEntity())

            // Remote push
            if (isRegistered) {
                try {
                    SupabaseService.client.postgrest["patient_medical_memory"]
                        .upsert(effectiveItem.toDto())
                    memoryDao.insert(effectiveItem.toEntity(syncStatusOverride = "SYNCED"))
                } catch (_: Exception) {
                    // Queued locally as PENDING_INSERT for SyncWorker
                }
            }

            // Regenerate summary
            rebuildAndSaveSummary(item.userId)

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun saveMemories(items: List<MedicalMemoryItem>): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (items.isEmpty()) return@withContext Result.success(Unit)
            val userId = items.first().userId
            if (!isMemoryEnabled(userId)) {
                return@withContext Result.success(Unit)
            }
            val erasedAt = getMemoryErasedTimestamp(userId)
            val filteredItems = items.filter { erasedAt == null || it.recordedAt > erasedAt }
            if (filteredItems.isEmpty()) return@withContext Result.success(Unit)

            val isRegistered = isOnlineUser(userId)
            val syncStatus = if (isRegistered) "PENDING_INSERT" else "LOCAL_ONLY"
            val effectiveItems = filteredItems.map { it.copy(syncStatus = syncStatus) }

            // Local bulk save
            memoryDao.insertAll(effectiveItems.map { it.toEntity() })

            // Remote bulk push
            if (isRegistered) {
                try {
                    SupabaseService.client.postgrest["patient_medical_memory"]
                        .upsert(effectiveItems.map { it.toDto() })
                    memoryDao.insertAll(effectiveItems.map { it.toEntity(syncStatusOverride = "SYNCED") })
                } catch (_: Exception) {
                    // Queued locally
                }
            }

            // Regenerate summary
            rebuildAndSaveSummary(userId)

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateMemory(item: MedicalMemoryItem): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val isRegistered = isOnlineUser(item.userId)
            val syncStatus = if (isRegistered) "PENDING_UPDATE" else "LOCAL_ONLY"
            val effectiveItem = item.copy(updatedAt = System.currentTimeMillis(), syncStatus = syncStatus)

            memoryDao.update(effectiveItem.toEntity())

            if (isRegistered) {
                try {
                    SupabaseService.client.postgrest["patient_medical_memory"]
                        .upsert(effectiveItem.toDto())
                    memoryDao.update(effectiveItem.toEntity(syncStatusOverride = "SYNCED"))
                } catch (_: Exception) {}
            }

            rebuildAndSaveSummary(item.userId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteMemory(id: String, userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val isRegistered = isOnlineUser(userId)
            memoryDao.softDelete(id, userId)

            if (isRegistered) {
                try {
                    SupabaseService.client.postgrest["patient_medical_memory"]
                        .delete {
                            filter {
                                eq("id", id)
                                eq("user_id", userId)
                            }
                        }
                    memoryDao.hardDelete(id, userId)
                } catch (_: Exception) {}
            }

            rebuildAndSaveSummary(userId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteMemoriesBySourceId(userId: String, sourceId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (userId.isBlank() || sourceId.isBlank()) return@withContext Result.success(Unit)
            val memories = memoryDao.getActiveMemories(userId).filter { it.sourceId == sourceId }
            for (m in memories) {
                deleteMemory(m.id, userId)
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteAllSummaries(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            memoryDao.deleteSummary(userId)
            if (isOnlineUser(userId)) {
                try {
                    SupabaseService.client.postgrest["patient_medical_memory_summaries"]
                        .delete { filter { eq("user_id", userId) } }
                } catch (_: Exception) {}
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun purgeAllUserMemories(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        eraseAllPersonalMedicalMemory(userId)
    }

    override suspend fun isMemoryEnabled(userId: String): Boolean = withContext(Dispatchers.IO) {
        if (isOnlineUser(userId)) {
            try {
                val profile = SupabaseService.client.postgrest["profiles"]
                    .select { filter { eq("id", userId) } }
                    .decodeSingleOrNull<ProfileDto>()
                if (profile?.isMemoryEnabled != null) {
                    prefs.edit().putBoolean("memory_enabled_$userId", profile.isMemoryEnabled).apply()
                    return@withContext profile.isMemoryEnabled
                }
            } catch (_: Exception) {}
        }
        prefs.getBoolean("memory_enabled_$userId", true)
    }

    override suspend fun setMemoryEnabled(userId: String, enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        prefs.edit().putBoolean("memory_enabled_$userId", enabled).apply()
        if (isOnlineUser(userId)) {
            try {
                SupabaseService.client.postgrest["profiles"]
                    .update(mapOf("is_memory_enabled" to enabled)) {
                        filter { eq("id", userId) }
                    }
            } catch (_: Exception) {}
        }
        Result.success(Unit)
    }

    override suspend fun getMemoryErasedTimestamp(userId: String): Long? = withContext(Dispatchers.IO) {
        val cached = prefs.getLong("memory_erased_at_$userId", -1L)
        if (cached >= 0) return@withContext cached

        if (isOnlineUser(userId)) {
            try {
                val profile = SupabaseService.client.postgrest["profiles"]
                    .select { filter { eq("id", userId) } }
                    .decodeSingleOrNull<ProfileDto>()
                val erasedStr = profile?.memoryErasedAt
                if (!erasedStr.isNullOrBlank()) {
                    val epochMs = runCatching { Instant.parse(erasedStr).toEpochMilli() }.getOrNull()
                    if (epochMs != null) {
                        prefs.edit().putLong("memory_erased_at_$userId", epochMs).apply()
                        return@withContext epochMs
                    }
                }
            } catch (_: Exception) {}
        }
        null
    }

    override suspend fun restoreAccountMedicalMemory(userId: String): Result<Int> = withContext(Dispatchers.IO) {
        if (userId.isBlank() || !isOnlineUser(userId)) {
            return@withContext Result.success(0)
        }

        try {
            // 1. Verify authenticated ownership
            val currentAuthUser = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
            if (currentAuthUser != userId) {
                return@withContext Result.failure(SecurityException("Session user mismatch: expected $userId but found $currentAuthUser"))
            }

            // 2. Fetch remote profile to sync memory preferences & erasure tombstone
            val profile = try {
                SupabaseService.client.postgrest["profiles"]
                    .select { filter { eq("id", userId) } }
                    .decodeSingleOrNull<ProfileDto>()
            } catch (_: Exception) {
                null
            }

            profile?.isMemoryEnabled?.let { enabled ->
                prefs.edit().putBoolean("memory_enabled_$userId", enabled).apply()
            }
            val remoteErasedAtMs = profile?.memoryErasedAt?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
            }
            if (remoteErasedAtMs != null) {
                prefs.edit().putLong("memory_erased_at_$userId", remoteErasedAtMs).apply()
            }
            val erasedAtMs = remoteErasedAtMs ?: getMemoryErasedTimestamp(userId)

            // 3. Fetch remote medical memories
            val remoteMemories = SupabaseService.client.postgrest["patient_medical_memory"]
                .select {
                    filter {
                        eq("user_id", userId)
                        eq("is_active", true)
                        exact("deleted_at", null)
                    }
                }.decodeList<MedicalMemoryDto>()

            // 4. Validate user ownership and tombstone boundary
            val validItems = remoteMemories
                .filter { it.userId == userId }
                .map { it.toDomain(syncStatus = "SYNCED") }
                .filter { erasedAtMs == null || it.recordedAt > erasedAtMs }

            // 5. Purge and rebuild local Room memory cache
            memoryDao.purgeAllUserMemories(userId)
            if (validItems.isNotEmpty()) {
                memoryDao.insertAll(validItems.map { it.toEntity(syncStatusOverride = "SYNCED") })
            }

            // 6. Fetch and synchronize remote summary
            val remoteSummary = try {
                SupabaseService.client.postgrest["patient_medical_memory_summaries"]
                    .select { filter { eq("user_id", userId) } }
                    .decodeSingleOrNull<MedicalMemorySummaryDto>()
            } catch (_: Exception) {
                null
            }

            if (remoteSummary != null && remoteSummary.userId == userId && (erasedAtMs == null || validItems.isNotEmpty())) {
                val summary = remoteSummary.toDomain(syncStatus = "SYNCED")
                if (erasedAtMs == null || summary.generatedAt > erasedAtMs) {
                    memoryDao.deleteSummary(userId)
                    memoryDao.insertSummary(summary.toEntity(syncStatusOverride = "SYNCED"))
                } else {
                    memoryDao.deleteSummary(userId)
                }
            } else if (validItems.isNotEmpty()) {
                rebuildAndSaveSummary(userId)
            } else {
                memoryDao.deleteSummary(userId)
            }

            Result.success(validItems.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun eraseAllPersonalMedicalMemory(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext Result.success(Unit)

        try {
            // 1. Purge local cache immediately
            memoryDao.purgeAllUserMemories(userId)
            memoryDao.deleteSummary(userId)

            // 2. Set local tombstone marker immediately
            val nowMs = System.currentTimeMillis()
            prefs.edit().putLong("memory_erased_at_$userId", nowMs).apply()

            // 3. Cloud wipe via RPC or PostgREST delete
            if (isOnlineUser(userId)) {
                try {
                    // Try stored procedure first
                    val params = buildJsonObject {
                        put("target_user_id", userId)
                    }
                    SupabaseService.client.postgrest.rpc(
                        "fn_erase_all_patient_medical_memory",
                        params
                    )
                } catch (_: Exception) {
                    // Fallback to direct PostgREST delete under RLS
                    try {
                        SupabaseService.client.postgrest["patient_medical_memory"]
                            .delete { filter { eq("user_id", userId) } }
                        SupabaseService.client.postgrest["patient_medical_memory_summaries"]
                            .delete { filter { eq("user_id", userId) } }
                        SupabaseService.client.postgrest["profiles"]
                            .update(mapOf("memory_erased_at" to Instant.ofEpochMilli(nowMs).toString())) {
                                filter { eq("id", userId) }
                            }
                    } catch (e: Exception) {
                        return@withContext Result.failure(e)
                    }
                }
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun clearLocalRoomCache(userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Strictly local cache purge (called on logout) — PRESERVES Supabase cloud records!
            memoryDao.purgeAllUserMemories(userId)
            memoryDao.deleteSummary(userId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun syncPendingMemories(userId: String): Result<Int> = withContext(Dispatchers.IO) {
        if (!isOnlineUser(userId)) return@withContext Result.success(0)

        // 1. Refresh latest memory_erased_at from cloud to prevent resurrecting erased records if another device erased memory
        var erasedAtMs = getMemoryErasedTimestamp(userId)
        try {
            val remoteProfile = SupabaseService.client.postgrest["profiles"]
                .select { filter { eq("id", userId) } }
                .decodeSingleOrNull<ProfileDto>()
            val remoteErasedAt = remoteProfile?.memoryErasedAt?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
            }
            if (remoteErasedAt != null) {
                if (erasedAtMs == null || remoteErasedAt > erasedAtMs) {
                    erasedAtMs = remoteErasedAt
                    prefs.edit().putLong("memory_erased_at_$userId", remoteErasedAt).apply()
                }
            }
        } catch (_: Exception) {
            // Keep existing local erasedAtMs if offline
        }

        val unsynced = memoryDao.getUnsyncedMemories(userId)
        var syncedCount = 0

        for (item in unsynced) {
            // If recorded prior to erasure tombstone, purge locally and skip
            if (erasedAtMs != null && item.recordedAt <= erasedAtMs) {
                memoryDao.hardDelete(item.id, userId)
                continue
            }

            try {
                if (item.syncStatus == "PENDING_DELETE" || item.deletedAt != null) {
                    SupabaseService.client.postgrest["patient_medical_memory"]
                        .delete {
                            filter {
                                eq("id", item.id)
                                eq("user_id", userId)
                            }
                        }
                    memoryDao.hardDelete(item.id, userId)
                    syncedCount++
                } else {
                    SupabaseService.client.postgrest["patient_medical_memory"]
                        .upsert(item.toDomain().toDto())
                    memoryDao.update(item.copy(syncStatus = "SYNCED"))
                    syncedCount++
                }
            } catch (_: Exception) {}
        }

        Result.success(syncedCount)
    }

    override suspend fun getLatestSummary(userId: String): PatientMedicalMemorySummary? = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext null
        val erasedAtMs = getMemoryErasedTimestamp(userId)
        val local = memoryDao.getSummary(userId)?.toDomain()
        if (local != null) {
            if (erasedAtMs != null && local.generatedAt <= erasedAtMs) {
                memoryDao.deleteSummary(userId)
                return@withContext null
            }
            return@withContext local
        }

        if (isOnlineUser(userId)) {
            try {
                val remote = SupabaseService.client.postgrest["patient_medical_memory_summaries"]
                    .select { filter { eq("user_id", userId) } }
                    .decodeSingleOrNull<MedicalMemorySummaryDto>()

                if (remote != null) {
                    val summary = remote.toDomain(syncStatus = "SYNCED")
                    if (erasedAtMs != null && summary.generatedAt <= erasedAtMs) {
                        return@withContext null
                    }
                    memoryDao.insertSummary(summary.toEntity(syncStatusOverride = "SYNCED"))
                    return@withContext summary
                }
            } catch (_: Exception) {}
        }

        null
    }

    override suspend fun saveSummary(summary: PatientMedicalMemorySummary): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val isRegistered = isOnlineUser(summary.userId)
            val syncStatus = if (isRegistered) "PENDING_INSERT" else "LOCAL_ONLY"
            val effective = summary.copy(syncStatus = syncStatus)

            memoryDao.insertSummary(effective.toEntity())

            if (isRegistered) {
                try {
                    SupabaseService.client.postgrest["patient_medical_memory_summaries"]
                        .upsert(effective.toDto())
                    memoryDao.insertSummary(effective.toEntity(syncStatusOverride = "SYNCED"))
                } catch (_: Exception) {}
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun rebuildAndSaveSummary(userId: String) {
        val activeMemories = getActiveMemories(userId)
        if (activeMemories.isEmpty()) {
            memoryDao.deleteSummary(userId)
            return
        }
        val profile = getProfileMemory(userId)
        val markdown = MedicalMemoryProcessor.generateSummaryMarkdown(profile, activeMemories)

        val existing = memoryDao.getSummary(userId)
        val newVersion = (existing?.version ?: 0) + 1

        val summary = PatientMedicalMemorySummary(
            id = existing?.id ?: java.util.UUID.randomUUID().toString(),
            userId = userId,
            summaryMarkdown = markdown,
            version = newVersion,
            generatedAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        saveSummary(summary)
    }

    private fun isOnlineUser(userId: String): Boolean {
        return userId != "guest" && userId != "local_user" && runCatching { java.util.UUID.fromString(userId) }.isSuccess
    }
}
