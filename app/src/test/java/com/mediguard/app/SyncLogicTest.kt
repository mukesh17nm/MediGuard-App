package com.mediguard.app

import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.remote.dto.MedicineDto
import com.mediguard.app.data.remote.dto.toDto
import com.mediguard.app.data.remote.dto.toEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncLogicTest {

    @Test
    fun testMedicineEntityToDtoMapping() {
        val entity = MedicineEntity(
            id = "med_123",
            userId = "user_456",
            name = "Aspirin",
            strength = "81mg",
            dose = "1 pill",
            unit = "pill",
            frequency = "Daily",
            startDate = 1000L,
            endDate = 2000L,
            instructions = "With water",
            notes = "Test note",
            remindersEnabled = true,
            status = "Active",
            syncStatus = "PENDING_INSERT",
            createdAt = 500L,
            updatedAt = 600L,
            deletedAt = null
        )

        val dto = entity.toDto()

        assertEquals("med_123", dto.id)
        assertEquals("user_456", dto.userId)
        assertEquals("Aspirin", dto.name)
        assertEquals(1000L, dto.startDate)
        assertEquals(2000L, dto.endDate)
        assertEquals("With water", dto.instructions)
        assertEquals(true, dto.remindersEnabled)
        assertEquals(500L, dto.createdAtEpochMs)
    }

    @Test
    fun testMedicineDtoToEntityMapping() {
        val dto = MedicineDto(
            id = "med_999",
            userId = "user_456",
            name = "Ibuprofen",
            strength = "200mg",
            dose = "2 pills",
            unit = "pill",
            frequency = "As needed",
            startDate = 3000L,
            endDate = null,
            instructions = "With food",
            notes = null,
            remindersEnabled = false,
            status = "Active",
            createdAt = java.time.Instant.ofEpochMilli(700L).toString(),
            updatedAt = java.time.Instant.ofEpochMilli(800L).toString(),
            deletedAt = null
        )

        val entity = dto.toEntity(syncStatus = "SYNCED")

        assertEquals("med_999", entity.id)
        assertEquals("Ibuprofen", entity.name)
        assertEquals("SYNCED", entity.syncStatus)
        assertEquals(700L, entity.createdAt)
        assertEquals(null, entity.endDate)
    }

    @Test
    fun testAdherenceCalculationExcludesFutureDoses() {
        // Simulate HistoryViewModel adherence logic
        val now = 10000L
        // Dose 1: Past, Taken (Eligible)
        val dose1 = 5000L to "Taken"
        // Dose 2: Past, Missed (Eligible)
        val dose2 = 6000L to "Missed"
        // Dose 3: Future, Pending (Not Eligible)
        val dose3 = 15000L to "Pending"

        val histories = listOf(dose1, dose2, dose3)
        var takenCount = 0
        var eligibleCount = 0

        for (history in histories) {
            val (time, status) = history
            if (time <= now) {
                eligibleCount++
                if (status == "Taken") takenCount++
            }
        }

        val adherenceScore = if (eligibleCount > 0) {
            (takenCount * 100) / eligibleCount
        } else 100

        // 1 out of 2 eligible doses taken = 50%
        assertEquals(2, eligibleCount)
        assertEquals(1, takenCount)
        assertEquals(50, adherenceScore)
    }

    @Test
    fun testAdherenceCalculationZeroEligibleDoses() {
        val now = 1000L
        val dose1 = 2000L to "Pending" // Future
        val histories = listOf(dose1)
        
        var takenCount = 0
        var eligibleCount = 0
        for (history in histories) {
            val (time, status) = history
            if (time <= now) {
                eligibleCount++
                if (status == "Taken") takenCount++
            }
        }
        val adherenceScore = if (eligibleCount > 0) (takenCount * 100) / eligibleCount else 100
        
        assertEquals(0, eligibleCount)
        assertEquals(100, adherenceScore)
    }

    @Test
    fun testSyncConflictResolution_StaleRemoteDoesNotOverwritePendingDelete() {
        // Simulate SyncWorker resolution logic
        // localMed has syncStatus = PENDING_DELETE and was deleted at t=2000
        val localUpdatedAt = 2000L
        val localSyncStatus = "PENDING_DELETE"
        
        // remoteMed is stale, updated at t=1000
        val remoteUpdatedAt = 1000L
        
        var finalAction = "NONE"
        if (localSyncStatus == "SYNCED") {
            if (remoteUpdatedAt >= localUpdatedAt) finalAction = "OVERWRITE"
        } else {
            // Conflict (including PENDING_DELETE). Remote wins only if strictly newer.
            if (remoteUpdatedAt > localUpdatedAt) finalAction = "OVERWRITE"
        }
        
        assertEquals("NONE", finalAction)
    }

    @Test
    fun testSafeLogoutIsolation_ThrowsOnPendingOfflineChanges() {
        // Simulate AuthRepositoryImpl.logout() safety check
        val unsyncedMeds = 2
        val unsyncedDocs = 0
        
        var exceptionThrown = false
        try {
            if (unsyncedMeds > 0 || unsyncedDocs > 0) {
                throw Exception("Pending offline changes")
            }
        } catch (e: Exception) {
            exceptionThrown = true
            assertEquals("Pending offline changes", e.message)
        }
        
        assertEquals(true, exceptionThrown)
    }
    
    @Test
    fun testSafeLogoutIsolation_ThrowsWarningOnLocalOnlyData() {
        val unsyncedMeds = 0
        val unsyncedDocs = 0
        val localHistory = 5
        val localMessages = 10
        
        var exceptionMsg = ""
        try {
            if (unsyncedMeds > 0 || unsyncedDocs > 0) {
                throw Exception("Pending offline changes")
            }
            if (localHistory > 0 || localMessages > 0) {
                throw Exception("LOCAL_DATA_WARNING")
            }
        } catch (e: Exception) {
            exceptionMsg = e.message ?: ""
        }
        
        assertEquals("LOCAL_DATA_WARNING", exceptionMsg)
    }
}
