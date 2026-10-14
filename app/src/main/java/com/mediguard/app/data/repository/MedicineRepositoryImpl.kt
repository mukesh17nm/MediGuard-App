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
        val medId = medicineDao.insertMedicineWithSchedules(
            medicine.copy(syncStatus = "PENDING_INSERT", updatedAt = System.currentTimeMillis()), 
            schedules
        )
        
        // Generate today's dose_history entries safely without duplicates
        val db = com.mediguard.app.data.local.AppDatabase.getDatabase(context)
        val scheduleEntities = medicineDao.getSchedulesForMedicine(medId, medicine.userId)
        
        val todayCal = java.util.Calendar.getInstance()
        todayCal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        todayCal.set(java.util.Calendar.MINUTE, 0)
        todayCal.set(java.util.Calendar.SECOND, 0)
        todayCal.set(java.util.Calendar.MILLISECOND, 0)
        val startOfDay = todayCal.timeInMillis
        todayCal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val endOfDay = todayCal.timeInMillis

        // Respect medicine start date and end date
        val isEligibleToday = medicine.startDate <= endOfDay && (medicine.endDate == null || medicine.endDate >= startOfDay)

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
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        try {
            val format = java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US)
            val date = format.parse(timeStr.trim())
            if (date != null) {
                val timeCal = java.util.Calendar.getInstance()
                timeCal.time = date
                cal.set(java.util.Calendar.HOUR_OF_DAY, timeCal.get(java.util.Calendar.HOUR_OF_DAY))
                cal.set(java.util.Calendar.MINUTE, timeCal.get(java.util.Calendar.MINUTE))
                return cal.timeInMillis
            }
        } catch (_: Exception) {}
        return System.currentTimeMillis()
    }

    override fun getAllMedicines(): Flow<List<MedicineEntity>> {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id ?: "guest"
        return medicineDao.getAllMedicines(userId)
    }

    override suspend fun getMedicineById(id: String): MedicineEntity? {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id ?: "guest"
        return medicineDao.getMedicineById(id, userId)
    }

    override suspend fun getSchedulesForMedicine(medicineId: String): List<ScheduleEntity> {
        val userId = SupabaseService.client.auth.currentUserOrNull()?.id ?: "guest"
        return medicineDao.getSchedulesForMedicine(medicineId, userId)
    }

    override suspend fun updateMedicineWithSchedules(medicine: MedicineEntity, schedules: List<String>) {
        val medId = medicineDao.updateMedicineWithSchedules(
            medicine.copy(syncStatus = "PENDING_UPDATE", updatedAt = System.currentTimeMillis()),
            schedules
        )

        // Generate today's dose_history entries safely without duplicates
        val db = com.mediguard.app.data.local.AppDatabase.getDatabase(context)
        val scheduleEntities = medicineDao.getSchedulesForMedicine(medId, medicine.userId)

        val todayCal = java.util.Calendar.getInstance()
        todayCal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        todayCal.set(java.util.Calendar.MINUTE, 0)
        todayCal.set(java.util.Calendar.SECOND, 0)
        todayCal.set(java.util.Calendar.MILLISECOND, 0)
        val startOfDay = todayCal.timeInMillis
        todayCal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val endOfDay = todayCal.timeInMillis

        val isEligibleToday = medicine.status == "Active" &&
            medicine.startDate <= endOfDay && (medicine.endDate == null || medicine.endDate >= startOfDay)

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

