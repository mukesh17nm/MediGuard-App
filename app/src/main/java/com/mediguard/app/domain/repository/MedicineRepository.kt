package com.mediguard.app.domain.repository

import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import kotlinx.coroutines.flow.Flow

interface MedicineRepository {
    suspend fun saveMedicineWithSchedules(medicine: MedicineEntity, schedules: List<String>)
    suspend fun updateMedicineWithSchedules(medicine: MedicineEntity, schedules: List<String>)
    suspend fun updateMedicineStatus(id: String, status: String)
    fun getAllMedicines(): Flow<List<MedicineEntity>>
    suspend fun getMedicineById(id: String): MedicineEntity?
    suspend fun getSchedulesForMedicine(medicineId: String): List<ScheduleEntity>
    suspend fun deleteMedicine(id: String)
}

