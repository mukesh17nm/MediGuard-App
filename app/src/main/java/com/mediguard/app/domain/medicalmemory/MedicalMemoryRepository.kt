package com.mediguard.app.domain.medicalmemory

/**
 * Interface defining medical memory data access and persistence operations.
 */
interface MedicalMemoryRepository {

    suspend fun getActiveMemories(userId: String): List<MedicalMemoryItem>

    suspend fun getMemoriesByCategory(userId: String, category: MedicalMemoryCategory): List<MedicalMemoryItem>

    suspend fun getProfileMemory(userId: String): MedicalMemoryItem?

    suspend fun saveMemory(item: MedicalMemoryItem): Result<Unit>

    suspend fun saveMemories(items: List<MedicalMemoryItem>): Result<Unit>

    suspend fun updateMemory(item: MedicalMemoryItem): Result<Unit>

    suspend fun deleteMemory(id: String, userId: String): Result<Unit>

    suspend fun deleteMemoriesBySourceId(userId: String, sourceId: String): Result<Unit>

    suspend fun deleteAllSummaries(userId: String): Result<Unit>

    suspend fun purgeAllUserMemories(userId: String): Result<Unit>

    suspend fun isMemoryEnabled(userId: String): Boolean

    suspend fun setMemoryEnabled(userId: String, enabled: Boolean): Result<Unit>

    suspend fun getLatestSummary(userId: String): PatientMedicalMemorySummary?

    suspend fun saveSummary(summary: PatientMedicalMemorySummary): Result<Unit>

    /**
     * Restores account medical memories and summaries from Supabase cloud into the Room cache.
     * Enforces user ownership and skips records created prior to an erasure tombstone.
     */
    suspend fun restoreAccountMedicalMemory(userId: String): Result<Int>

    /**
     * Completely and permanently deletes all personal medical memories and summaries for this account.
     * Records an erasure tombstone timestamp on the user's profile and purges local Room caches.
     */
    suspend fun eraseAllPersonalMedicalMemory(userId: String): Result<Unit>

    /**
     * Safely purges only the local Room medical memory cache on logout.
     * Preserves cloud records in Supabase!
     */
    suspend fun clearLocalRoomCache(userId: String): Result<Unit>

    /**
     * Returns the epoch millisecond timestamp of the last memory erasure, if any.
     */
    suspend fun getMemoryErasedTimestamp(userId: String): Long?

    /**
     * Synchronizes unsynced local memories to Supabase cloud.
     */
    suspend fun syncPendingMemories(userId: String): Result<Int>
}
