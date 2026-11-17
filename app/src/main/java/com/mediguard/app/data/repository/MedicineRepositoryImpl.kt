package com.mediguard.app.data.repository

import com.mediguard.app.data.local.dao.MedicineDao
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import com.mediguard.app.domain.repository.MedicineRepository
import kotlinx.coroutines.flow.Flow
import io.github.jan.supabase.gotrue.auth
import com.mediguard.app.data.remote.SupabaseService

class MedicineRepositoryImpl(
    private val medicineDao: MedicineDao,
    private val context: android.content.Context
) : MedicineRepository {
    override suspend fun saveMedicineWithSchedules(medicine: MedicineEntity, schedules: List<String>) {
        val currentAuthUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
        val effectiveUserId = if (!currentAuthUserId.isNullOrBlank() && (medicine.userId == "guest" || medicine.userId == "local_user")) {
            currentAuthUserId
        } else {
            medicine.userId
        }
        val effectiveSyncStatus = if (effectiveUserId == "guest" || effectiveUserId == "local_user") "LOCAL_ONLY" else "PENDING_INSERT"
        val effectiveMedicine = medicine.copy(
            userId = effectiveUserId,
            syncStatus = effectiveSyncStatus,
            updatedAt = System.currentTimeMillis()
        )
        val reminderManager = com.mediguard.app.notifications.ReminderManager(context)
        val effectiveSchedules = if (schedules.isEmpty() && effectiveMedicine.remindersEnabled && effectiveMedicine.status == "Active") {
            reminderManager.inferDefaultTimesFromFrequency(effectiveMedicine.frequency)
        } else {
            schedules
        }

        val medId = medicineDao.insertMedicineWithSchedules(
            effectiveMedicine,
            effectiveSchedules
        )

        // Generate today's dose_history entries safely without duplicates
        val db = com.mediguard.app.data.local.AppDatabase.getDatabase(context)
        val scheduleEntities = medicineDao.getSchedulesForMedicine(medId, effectiveMedicine.userId)

        val todayCal = java.util.Calendar.getInstance()
        todayCal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        todayCal.set(java.util.Calendar.MINUTE, 0)
        todayCal.set(java.util.Calendar.SECOND, 0)
        todayCal.set(java.util.Calendar.MILLISECOND, 0)
        val startOfDay = todayCal.timeInMillis
        todayCal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val endOfDay = todayCal.timeInMillis

        // Respect medicine start date, end date, and expiry date
        val todayLocalDate = java.time.LocalDate.now(java.time.ZoneId.systemDefault())
        val isEligibleToday = com.mediguard.app.domain.medicine.MedicineStatusHelper.isMedicineActive(effectiveMedicine, todayLocalDate)

        if (isEligibleToday) {
            val newDoses = mutableListOf<com.mediguard.app.data.local.entity.DoseHistoryEntity>()
            for (sched in scheduleEntities) {
                val existing = db.doseHistoryDao().getHistoryForScheduleAndDate(medicine.userId, sched.id, startOfDay, endOfDay)
                if (existing == null) {
                    val scheduledTimeMs = parseScheduleTimeToTodayMs(sched.timeOfDay)
                    newDoses.add(
                        com.mediguard.app.data.local.entity.DoseHistoryEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            userId = medicine.userId,
                            medicineId = medId,
                            scheduleId = sched.id,
                            scheduledTimeMs = scheduledTimeMs,
                            actualActionTimeMs = null,
                            status = "Pending",
                            syncStatus = "PENDING_INSERT",
                            createdAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
            if (newDoses.isNotEmpty()) {
                db.doseHistoryDao().insertAll(newDoses)
            }
        }

        com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(context)

        com.mediguard.app.util.UserActivityTracker.recordEvent(
            userId = medicine.userId,
            eventType = "MEDICINE_ADDED",
            title = "Medicine Added: ${medicine.name}",
            details = "${medicine.dose.ifEmpty { medicine.strength }} • ${medicine.frequency}"
        )
        if (schedules.isNotEmpty()) {
            com.mediguard.app.util.UserActivityTracker.recordEvent(
                userId = medicine.userId,
                eventType = "REMINDER_CHANGED",
                title = "Reminders Configured: ${medicine.name}",
                details = schedules.joinToString(", ")
            )
        }
    }

    private fun parseScheduleTimeToTodayMs(timeStr: String): Long {
        return com.mediguard.app.util.TimeParser.parseScheduleTimeToTodayMs(timeStr)
    }

    override fun getAllMedicines(): Flow<List<MedicineEntity>> {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id ?: "guest"
        return medicineDao.getAllMedicines(userId)
    }

    override suspend fun getMedicineById(id: String): MedicineEntity? {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id ?: "guest"
        val med = medicineDao.getMedicineById(id, userId)
        if (med != null) return med
        return medicineDao.getMedicineByIdWithoutUser(id)
    }

    override suspend fun getSchedulesForMedicine(medicineId: String): List<ScheduleEntity> {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id
        val list = if (userId != null) {
            medicineDao.getSchedulesForMedicine(medicineId, userId)
        } else {
            emptyList()
        }
        if (list.isNotEmpty()) return list
        return medicineDao.getSchedulesForMedicineLegacy(medicineId)
    }

    override suspend fun updateMedicineWithSchedules(medicine: MedicineEntity, schedules: List<String>) {
        val currentAuthUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
        val effectiveUserId = if (!currentAuthUserId.isNullOrBlank() && (medicine.userId == "guest" || medicine.userId == "local_user")) {
            currentAuthUserId
        } else {
            medicine.userId
        }
        val effectiveSyncStatus = if (effectiveUserId == "guest" || effectiveUserId == "local_user") "LOCAL_ONLY" else "PENDING_UPDATE"
        val effectiveMedicine = medicine.copy(
            userId = effectiveUserId,
            syncStatus = effectiveSyncStatus,
            updatedAt = System.currentTimeMillis()
        )
        val reminderManager = com.mediguard.app.notifications.ReminderManager(context)
        val effectiveSchedules = if (schedules.isEmpty() && effectiveMedicine.remindersEnabled && effectiveMedicine.status == "Active") {
            reminderManager.inferDefaultTimesFromFrequency(effectiveMedicine.frequency)
        } else {
            schedules
        }

        val medId = medicineDao.updateMedicineWithSchedules(
            effectiveMedicine,
            effectiveSchedules
        )

        // Generate today's dose_history entries safely without duplicates
        val db = com.mediguard.app.data.local.AppDatabase.getDatabase(context)
        val scheduleEntities = medicineDao.getSchedulesForMedicine(medId, effectiveMedicine.userId)

        val todayCal = java.util.Calendar.getInstance()
        todayCal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        todayCal.set(java.util.Calendar.MINUTE, 0)
        todayCal.set(java.util.Calendar.SECOND, 0)
        todayCal.set(java.util.Calendar.MILLISECOND, 0)
        val startOfDay = todayCal.timeInMillis
        todayCal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val endOfDay = todayCal.timeInMillis

        val todayLocalDate = java.time.LocalDate.now(java.time.ZoneId.systemDefault())
        val isEligibleToday = com.mediguard.app.domain.medicine.MedicineStatusHelper.isMedicineActive(effectiveMedicine, todayLocalDate)

        if (isEligibleToday) {
            // Clean up any stale uncompleted pending doses for today so new schedules take immediate effect
            db.doseHistoryDao().markPendingTodayDosesDeleted(medicine.userId, medId, startOfDay, endOfDay)
            db.doseHistoryDao().hardDeleteUnsyncedPendingTodayDoses(medicine.userId, medId, startOfDay, endOfDay)

            val newDoses = mutableListOf<com.mediguard.app.data.local.entity.DoseHistoryEntity>()
            for (sched in scheduleEntities) {
                val existing = db.doseHistoryDao().getHistoryForScheduleAndDate(medicine.userId, sched.id, startOfDay, endOfDay)
                if (existing == null) {
                    val scheduledTimeMs = parseScheduleTimeToTodayMs(sched.timeOfDay)
                    newDoses.add(
                        com.mediguard.app.data.local.entity.DoseHistoryEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            userId = medicine.userId,
                            medicineId = medId,
                            scheduleId = sched.id,
                            scheduledTimeMs = scheduledTimeMs,
                            actualActionTimeMs = null,
                            status = "Pending",
                            syncStatus = "PENDING_INSERT",
                            createdAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
            if (newDoses.isNotEmpty()) {
                db.doseHistoryDao().insertAll(newDoses)
            }
        }

        com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(context)

        com.mediguard.app.util.UserActivityTracker.recordEvent(
            userId = medicine.userId,
            eventType = "MEDICINE_UPDATED",
            title = "Medicine Updated: ${medicine.name}",
            details = "${medicine.dose.ifEmpty { medicine.strength }} • ${medicine.frequency}"
        )
        if (schedules.isNotEmpty()) {
            com.mediguard.app.util.UserActivityTracker.recordEvent(
                userId = medicine.userId,
                eventType = "REMINDER_CHANGED",
                title = "Reminders Updated: ${medicine.name}",
                details = schedules.joinToString(", ")
            )
        }
    }

    override suspend fun updateMedicineStatus(id: String, status: String) {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id ?: "guest"
        medicineDao.updateMedicineStatus(id, userId, status, System.currentTimeMillis())
        com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(context)
    }

    override suspend fun deleteMedicine(id: String) {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id ?: "guest"
        val med = medicineDao.getMedicineById(id, userId)
        medicineDao.deleteMedicine(id, userId, System.currentTimeMillis())
        com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(context)

        if (med != null) {
            com.mediguard.app.util.UserActivityTracker.recordEvent(
                userId = userId,
                eventType = "MEDICINE_DELETED",
                title = "Medicine Removed: ${med.name}",
                details = "Prescription schedule deleted"
            )
        }
    }
}

