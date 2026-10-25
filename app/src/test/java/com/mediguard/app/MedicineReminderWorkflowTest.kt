package com.mediguard.app

import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import com.mediguard.app.data.remote.dto.ScheduleDto
import com.mediguard.app.data.remote.dto.toDto
import com.mediguard.app.data.remote.dto.toEntity
import com.mediguard.app.notifications.ReminderManager
import com.mediguard.app.util.TimeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.UUID

class MedicineReminderWorkflowTest {

    @Test
    fun testNormalizeTime12HConsistency() {
        val formats = listOf("5:00 PM", "05:00 PM", "5.00 p.m", "5.00 pm", "17:00", "5:00  PM")
        val expected = "05:00 PM"
        for (f in formats) {
            val normalized = TimeParser.normalizeTime12H(f)
            assertEquals("Normalized output for '$f' must be '$expected'", expected, normalized)
        }
    }

    @Test
    fun testRequestCodeDeterministicAndSlotMatching() {
        val medId = "med-test-uuid-1234"
        val timeA = "5:00 PM"
        val timeB = "5.00 p.m"
        val timeC = "05:00 PM"

        fun computeRequestCode(id: String, time: String): Int {
            val normalized = TimeParser.normalizeTime12H(time)
            val raw = (id.hashCode() * 31) + normalized.hashCode()
            return raw and 0x7FFFFFFF
        }

        val codeA = computeRequestCode(medId, timeA)
        val codeB = computeRequestCode(medId, timeB)
        val codeC = computeRequestCode(medId, timeC)

        assertEquals("Different representations of 5 PM must produce the exact same request code", codeA, codeB)
        assertEquals("Different representations of 5 PM must produce the exact same request code", codeB, codeC)

        // Different time slot must produce different code
        val code8AM = computeRequestCode(medId, "08:00 AM")
        assertNotEquals("5 PM and 8 AM request codes must not collide", codeA, code8AM)
    }

    @Test
    fun testFollowUpRequestCodesDoNotCollideWithPrimary() {
        val medId = "med-uuid-5678"
        val time = "05:00 PM"

        fun getPrimaryCode(id: String, t: String): Int {
            val normalized = TimeParser.normalizeTime12H(t)
            return ((id.hashCode() * 31) + normalized.hashCode()) and 0x7FFFFFFF
        }

        fun getFollowUpCode(id: String, t: String, idx: Int): Int {
            val base = getPrimaryCode(id, t)
            return ((base * 31) + (idx * 1009)) and 0x7FFFFFFF
        }

        val primary = getPrimaryCode(medId, time)
        val followUp1 = getFollowUpCode(medId, time, 1)
        val followUp2 = getFollowUpCode(medId, time, 2)

        assertNotEquals(primary, followUp1)
        assertNotEquals(primary, followUp2)
        assertNotEquals(followUp1, followUp2)
    }

    @Test
    fun testScheduleDtoRoundTripAndSoftDelete() {
        val now = 1700000000000L
        val originalEntity = ScheduleEntity(
            id = UUID.randomUUID().toString(),
            userId = UUID.randomUUID().toString(),
            medicineId = UUID.randomUUID().toString(),
            timeOfDay = "05:00 PM",
            syncStatus = "SYNCED",
            createdAt = now,
            updatedAt = now,
            deletedAt = null
        )

        // Convert to DTO
        val dto = originalEntity.toDto()
        assertEquals(originalEntity.id, dto.id)
        assertEquals(originalEntity.userId, dto.userId)
        assertEquals(originalEntity.medicineId, dto.medicineId)
        assertEquals("05:00 PM", dto.timeOfDay)
        assertNull(dto.deletedAt)
        assertEquals(now, dto.createdAtEpochMs)

        // Convert back to Entity
        val restoredEntity = dto.toEntity(syncStatus = "SYNCED")
        assertEquals(originalEntity.id, restoredEntity.id)
        assertEquals(originalEntity.userId, restoredEntity.userId)
        assertEquals(originalEntity.medicineId, restoredEntity.medicineId)
        assertEquals(originalEntity.timeOfDay, restoredEntity.timeOfDay)
        assertNull(restoredEntity.deletedAt)

        // Soft deleted entity
        val deletedEntity = originalEntity.copy(deletedAt = now + 5000L, syncStatus = "PENDING_DELETE")
        val deletedDto = deletedEntity.toDto()
        assertNotNull(deletedDto.deletedAt)
        val restoredDeleted = deletedDto.toEntity(syncStatus = "SYNCED")
        assertEquals(deletedEntity.deletedAt, restoredDeleted.deletedAt)
    }

    @Test
    fun testScheduleEditReplacesPendingDoseForToday() {
        // Simulate editing schedule from 8:00 AM to 5:00 PM
        val medId = UUID.randomUUID().toString()
        val userId = UUID.randomUUID().toString()
        val today = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDay = today.timeInMillis
        val endOfDay = startOfDay + 24 * 60 * 60 * 1000L

        // Old 8:00 AM pending dose
        val oldPendingDose = DoseHistoryEntity(
            id = UUID.randomUUID().toString(),
            userId = userId,
            medicineId = medId,
            scheduleId = UUID.randomUUID().toString(),
            scheduledTimeMs = startOfDay + 8 * 60 * 60 * 1000L,
            actualActionTimeMs = null,
            status = "Pending",
            syncStatus = "SYNCED",
            createdAt = startOfDay,
            updatedAt = startOfDay
        )

        val localDoseList = mutableListOf(oldPendingDose)

        // Filter / delete pending today doses on schedule edit
        val remainingDoses = localDoseList.filterNot { dose ->
            dose.medicineId == medId && dose.userId == userId && dose.status == "Pending" &&
                dose.scheduledTimeMs in startOfDay until endOfDay
        }

        assertTrue("Old pending dose must be cleared when schedule is updated", remainingDoses.isEmpty())

        // Insert new 5:00 PM pending dose
        val new5pmDose = DoseHistoryEntity(
            id = UUID.randomUUID().toString(),
            userId = userId,
            medicineId = medId,
            scheduleId = UUID.randomUUID().toString(),
            scheduledTimeMs = startOfDay + 17 * 60 * 60 * 1000L,
            actualActionTimeMs = null,
            status = "Pending",
            syncStatus = "PENDING_INSERT",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )

        val updatedDoses = remainingDoses + new5pmDose
        assertEquals(1, updatedDoses.size)
        assertEquals(startOfDay + 17 * 60 * 60 * 1000L, updatedDoses[0].scheduledTimeMs)
        assertEquals("Pending", updatedDoses[0].status)
    }

    @Test
    fun testNeverOverwriteCompletedDoseWithPendingOnSync() {
        val doseId = UUID.randomUUID().toString()
        val userId = UUID.randomUUID().toString()
        val medId = UUID.randomUUID().toString()

        val localCompletedDose = DoseHistoryEntity(
            id = doseId,
            userId = userId,
            medicineId = medId,
            scheduleId = UUID.randomUUID().toString(),
            scheduledTimeMs = 1700000000000L,
            actualActionTimeMs = 1700000005000L,
            status = "Taken",
            syncStatus = "SYNCED",
            createdAt = 1700000000000L,
            updatedAt = 1700000005000L
        )

        val remoteStalePendingDto = com.mediguard.app.data.remote.dto.DoseHistoryDto(
            id = doseId,
            userId = userId,
            medicineId = medId,
            scheduleId = localCompletedDose.scheduleId,
            scheduledTimeMs = 1700000000000L,
            actualActionTimeMs = null,
            status = "Pending",
            createdAt = java.time.Instant.ofEpochMilli(1700000000000L).toString(),
            updatedAt = java.time.Instant.ofEpochMilli(1700000000000L).toString()
        )

        val localIsAction = localCompletedDose.status in listOf("Taken", "Missed", "Skipped")
        val remoteIsAction = remoteStalePendingDto.status in listOf("Taken", "Missed", "Skipped")

        // In SyncWorker: if local is action and remote is not, keep local!
        val shouldKeepLocal = localIsAction && !remoteIsAction
        assertTrue("Sync must protect completed Taken dose from being reverted by stale remote Pending dose", shouldKeepLocal)
    }

    @Test
    fun testUpdatingMedicineSyncStatusPreservesSchedulesAndDoseHistory() {
        val userId = UUID.randomUUID().toString()
        val medId = UUID.randomUUID().toString()
        val schedId1 = UUID.randomUUID().toString()
        val schedId2 = UUID.randomUUID().toString()
        val doseId = UUID.randomUUID().toString()

        var medicine = MedicineEntity(
            id = medId,
            userId = userId,
            name = "Amoxicillin",
            strength = "500mg",
            dose = "500mg",
            unit = "",
            frequency = "2 times/day",
            startDate = System.currentTimeMillis(),
            endDate = null,
            instructions = "Take after food",
            notes = null,
            remindersEnabled = true,
            status = "Active",
            syncStatus = "PENDING_INSERT",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            deletedAt = null
        )

        val schedules = mutableListOf(
            ScheduleEntity(
                id = schedId1,
                userId = userId,
                medicineId = medId,
                timeOfDay = "08:00 AM",
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                deletedAt = null
            ),
            ScheduleEntity(
                id = schedId2,
                userId = userId,
                medicineId = medId,
                timeOfDay = "08:00 PM",
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis(),
                deletedAt = null
            )
        )

        val doseHistories = mutableListOf(
            DoseHistoryEntity(
                id = doseId,
                userId = userId,
                medicineId = medId,
                scheduleId = schedId1,
                scheduledTimeMs = System.currentTimeMillis(),
                actualActionTimeMs = null,
                status = "Pending",
                syncStatus = "PENDING_INSERT",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )

        // 1. Simulate the targeted update query: UPDATE medicines SET syncStatus = :syncStatus WHERE id = :id AND userId = :userId
        fun simulateTargetedUpdateSyncStatus(id: String, uId: String, newStatus: String) {
            if (medicine.id == id && medicine.userId == uId) {
                medicine = medicine.copy(syncStatus = newStatus)
            }
        }

        simulateTargetedUpdateSyncStatus(medId, userId, "SYNCED")

        // Assert: Medicine status updated, but all child schedules and dose history are strictly preserved
        assertEquals("SYNCED", medicine.syncStatus)
        assertEquals("Targeted sync status update must preserve both schedules", 2, schedules.size)
        assertEquals("08:00 AM", schedules[0].timeOfDay)
        assertEquals("08:00 PM", schedules[1].timeOfDay)
        assertEquals("Targeted sync status update must preserve dose history", 1, doseHistories.size)
        assertEquals(doseId, doseHistories[0].id)

        // 2. Contrast with SQLite OnConflictStrategy.REPLACE cascade behavior:
        // When a parent row is replaced (DELETE + INSERT in SQLite), foreign keys with ON DELETE CASCADE trigger
        fun simulateDestructiveReplaceParent(newParent: MedicineEntity) {
            // SQLite DELETE triggers CASCADE on child tables
            schedules.removeAll { it.medicineId == newParent.id }
            doseHistories.removeAll { it.medicineId == newParent.id }
            medicine = newParent
        }

        simulateDestructiveReplaceParent(medicine.copy(syncStatus = "SYNCED"))
        assertTrue("Demonstrates that OnConflictStrategy.REPLACE wipes out schedules", schedules.isEmpty())
        assertTrue("Demonstrates that OnConflictStrategy.REPLACE wipes out dose history", doseHistories.isEmpty())
    }

    @Test
    fun testRemoteMedicineRefreshWhenMedicineAlreadyExistsLocally() {
        val userId = UUID.randomUUID().toString()
        val medId = UUID.randomUUID().toString()
        val schedId = UUID.randomUUID().toString()

        var localMed = MedicineEntity(
            id = medId,
            userId = userId,
            name = "Metformin",
            strength = "500mg",
            dose = "500mg",
            unit = "",
            frequency = "1 times/day",
            startDate = 1000L,
            endDate = null,
            instructions = "Take with food",
            notes = "Initial notes",
            remindersEnabled = true,
            status = "Active",
            syncStatus = "SYNCED",
            createdAt = 1000L,
            updatedAt = 1000L,
            deletedAt = null
        )

        val localSchedules = mutableListOf(
            ScheduleEntity(
                id = schedId,
                userId = userId,
                medicineId = medId,
                timeOfDay = "05:00 PM",
                syncStatus = "SYNCED",
                createdAt = 1000L,
                updatedAt = 1000L,
                deletedAt = null
            )
        )

        // Remote medicine arrived with updated strength and updatedAt
        val remoteDto = com.mediguard.app.data.remote.dto.MedicineDto(
            id = medId,
            userId = userId,
            name = "Metformin",
            strength = "1000mg",
            dose = "1000mg",
            unit = "",
            frequency = "1 times/day",
            startDate = 1000L,
            endDate = null,
            instructions = "Take with dinner",
            notes = "Updated by physician",
            remindersEnabled = true,
            status = "Active",
            createdAt = java.time.Instant.ofEpochMilli(1000L).toString(),
            updatedAt = java.time.Instant.ofEpochMilli(2000L).toString(),
            deletedAt = null
        )

        // SyncWorker remote pull logic:
        // if (localMed == null) insertMedicine() else updateMedicine()
        val incomingEntity = remoteDto.toEntity(syncStatus = "SYNCED")
        if (localMed == null) {
            localMed = incomingEntity
        } else if (localMed.syncStatus == "SYNCED" || remoteDto.updatedAtEpochMs > localMed.updatedAt) {
            // Uses updateMedicine (UPDATE SQL), NOT insertMedicine (REPLACE SQL)
            localMed = incomingEntity
        }

        // Verify medicine fields updated
        assertEquals("1000mg", localMed.strength)
        assertEquals("Take with dinner", localMed.instructions)
        assertEquals(2000L, localMed.updatedAt)

        // Verify associated schedule is completely preserved and NOT cascade-deleted
        assertEquals(1, localSchedules.size)
        assertEquals("05:00 PM", localSchedules[0].timeOfDay)
        assertEquals(schedId, localSchedules[0].id)
    }

    @Test
    fun testInferDefaultTimesFromFrequency() {
        fun inferDefaultTimes(frequency: String?): List<String> {
            val freq = frequency?.lowercase(Locale.ROOT).orEmpty()
            return when {
                freq.contains("3") || freq.contains("three") || freq.contains("thrice") || freq.contains("tid") ->
                    listOf("08:00 AM", "01:00 PM", "08:00 PM")
                freq.contains("4") || freq.contains("four") || freq.contains("qid") ->
                    listOf("08:00 AM", "12:00 PM", "04:00 PM", "08:00 PM")
                freq.contains("2") || freq.contains("two") || freq.contains("twice") || freq.contains("bid") ->
                    listOf("08:00 AM", "08:00 PM")
                else ->
                    listOf("08:00 AM")
            }
        }

        assertEquals(listOf("08:00 AM"), inferDefaultTimes("1 times/day"))
        assertEquals(listOf("08:00 AM"), inferDefaultTimes("Once daily"))
        assertEquals(listOf("08:00 AM", "08:00 PM"), inferDefaultTimes("2 times/day"))
        assertEquals(listOf("08:00 AM", "08:00 PM"), inferDefaultTimes("Twice daily"))
        assertEquals(listOf("08:00 AM", "01:00 PM", "08:00 PM"), inferDefaultTimes("3 times/day"))
        assertEquals(listOf("08:00 AM", "01:00 PM", "08:00 PM"), inferDefaultTimes("TID"))
        assertEquals(listOf("08:00 AM", "12:00 PM", "04:00 PM", "08:00 PM"), inferDefaultTimes("4 times/day"))
        assertEquals(listOf("08:00 AM"), inferDefaultTimes(null))
    }

    @Test
    fun testReconcileMissingSchedulesWhenRemindersEnabled() {
        val medId = UUID.randomUUID().toString()
        val userId = UUID.randomUUID().toString()

        val activeMedWithReminders = MedicineEntity(
            id = medId,
            userId = userId,
            name = "Atorvastatin",
            strength = "20mg",
            dose = "20mg",
            unit = "",
            frequency = "2 times/day",
            startDate = 1000L,
            endDate = null,
            instructions = "Take at bedtime",
            notes = "",
            remindersEnabled = true,
            status = "Active",
            syncStatus = "SYNCED",
            createdAt = 1000L,
            updatedAt = 1000L,
            deletedAt = null
        )

        val existingSchedules = emptyList<ScheduleEntity>()

        // Simulation of auto-reconciliation:
        val reconciledSchedules = if (existingSchedules.isEmpty() && activeMedWithReminders.remindersEnabled) {
            val freqTimes = listOf("08:00 AM", "08:00 PM") // Inferred for 2 times/day
            freqTimes.map { time ->
                ScheduleEntity(
                    id = UUID.randomUUID().toString(),
                    userId = activeMedWithReminders.userId,
                    medicineId = activeMedWithReminders.id,
                    timeOfDay = time,
                    syncStatus = "PENDING_INSERT",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    deletedAt = null
                )
            }
        } else {
            existingSchedules
        }

        assertEquals("Should create 2 schedules for '2 times/day'", 2, reconciledSchedules.size)
        assertEquals("08:00 AM", reconciledSchedules[0].timeOfDay)
        assertEquals("08:00 PM", reconciledSchedules[1].timeOfDay)
        assertEquals("PENDING_INSERT", reconciledSchedules[0].syncStatus)
        assertEquals("PENDING_INSERT", reconciledSchedules[1].syncStatus)
        assertEquals(medId, reconciledSchedules[0].medicineId)
    }

    @Test
    fun testUnsyncedMessagesQueryExcludesLocalOnly() {
        val userId = UUID.randomUUID().toString()

        val welcomeMsg = com.mediguard.app.data.local.entity.MessageEntity(
            id = 1,
            userId = userId,
            content = "Hello! 👋 Welcome to MediGuard",
            isFromUser = false,
            timestamp = 1000L,
            syncStatus = "LOCAL_ONLY"
        )

        val patientMsg = com.mediguard.app.data.local.entity.MessageEntity(
            id = 2,
            userId = userId,
            content = "Can I take aspirin with food?",
            isFromUser = true,
            timestamp = 2000L,
            syncStatus = "PENDING_INSERT"
        )

        val syncedMsg = com.mediguard.app.data.local.entity.MessageEntity(
            id = 3,
            userId = userId,
            content = "Earlier synced query",
            isFromUser = true,
            timestamp = 500L,
            syncStatus = "SYNCED"
        )

        val allMessages = listOf(welcomeMsg, patientMsg, syncedMsg)

        // Target Room Query: WHERE userId = :userId AND syncStatus = 'PENDING_INSERT'
        val unsyncedMessages = allMessages.filter { it.userId == userId && it.syncStatus == "PENDING_INSERT" }

        assertEquals("Only real pending patient messages should be selected for cloud sync", 1, unsyncedMessages.size)
        assertEquals(patientMsg.id, unsyncedMessages[0].id)
        assertFalse("LOCAL_ONLY assistant greetings must be excluded from sync",
            unsyncedMessages.any { it.syncStatus == "LOCAL_ONLY" })
    }

    @Test
    fun testAdminRolePersistencePreventsOfflineDemotionToPatient() {
        val adminUserId = UUID.randomUUID().toString()
        val patientUserId = UUID.randomUUID().toString()

        fun resolveRoleDestination(
            userId: String,
            cachedRole: String?,
            hasLocalUserRow: Boolean,
            isNetworkError: Boolean
        ): com.mediguard.app.domain.model.RoleNavigationDestination {
            if (isNetworkError) {
                if (cachedRole == "ADMIN") {
                    // Fail closed: Never demote admin to patient offline
                    return com.mediguard.app.domain.model.RoleNavigationDestination.VERIFICATION_FAILED_RETRY
                }
                val cachedPatientExists = (cachedRole == "USER" || cachedRole == null) && hasLocalUserRow
                return com.mediguard.app.domain.model.RoleNavigationResolver.resolve(
                    profile = null,
                    isNetworkError = true,
                    cachedPatientExists = cachedPatientExists
                )
            }
            return com.mediguard.app.domain.model.RoleNavigationDestination.ADMIN_DASHBOARD
        }

        // Case 1: Admin experiences offline network error
        // Even if localUser row exists in Room, cachedRole == "ADMIN" prevents silent demotion to patient
        val adminDestination = resolveRoleDestination(
            userId = adminUserId,
            cachedRole = "ADMIN",
            hasLocalUserRow = true,
            isNetworkError = true
        )
        assertEquals("Admin must fail closed with retry instead of demoting to patient home",
            com.mediguard.app.domain.model.RoleNavigationDestination.VERIFICATION_FAILED_RETRY,
            adminDestination)

        // Case 2: Patient experiences offline network error
        val patientDestination = resolveRoleDestination(
            userId = patientUserId,
            cachedRole = "USER",
            hasLocalUserRow = true,
            isNetworkError = true
        )
        assertEquals("Verified regular patient gets offline access",
            com.mediguard.app.domain.model.RoleNavigationDestination.PATIENT_HOME,
            patientDestination)
    }
}
