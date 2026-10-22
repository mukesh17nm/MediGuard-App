package com.mediguard.app.ui.medicine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import com.mediguard.app.domain.repository.MedicineRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MedicineViewModel(
    private val repository: MedicineRepository,
    private val reminderManager: com.mediguard.app.notifications.ReminderManager
) : ViewModel() {

    val allMedicines: StateFlow<List<MedicineEntity>> = repository.getAllMedicines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun saveMedicine(medicine: MedicineEntity, schedules: List<String>) {
        viewModelScope.launch {
            repository.saveMedicineWithSchedules(medicine, schedules)
            if (medicine.remindersEnabled && medicine.status == "Active") {
                val doseInfo = medicine.dose.ifEmpty { medicine.strength }
                schedules.forEach { time ->
                    reminderManager.scheduleReminder(
                        medicineId = medicine.id,
                        timeOfDay = time,
                        medicineName = medicine.name,
                        doseInfo = doseInfo
                    )
                }
            }
        }
    }

    fun updateMedicine(medicine: MedicineEntity, schedules: List<String>) {
        viewModelScope.launch {
            // Cancel previous reminders for this medicine first
            val existingSchedules = repository.getSchedulesForMedicine(medicine.id)
            existingSchedules.forEach { s ->
                reminderManager.cancelReminder(medicine.id, s.timeOfDay)
            }
            reminderManager.cancelReminder(medicine.id)

            repository.updateMedicineWithSchedules(medicine, schedules)

            // Reschedule new reminders if active and enabled
            if (medicine.remindersEnabled && medicine.status == "Active") {
                val doseInfo = medicine.dose.ifEmpty { medicine.strength }
                schedules.forEach { time ->
                    reminderManager.scheduleReminder(
                        medicineId = medicine.id,
                        timeOfDay = time,
                        medicineName = medicine.name,
                        doseInfo = doseInfo
                    )
                }
            }
        }
    }

    fun toggleMedicineStatus(medicine: MedicineEntity) {
        viewModelScope.launch {
            val newStatus = if (medicine.status == "Active") "Completed" else "Active"
            repository.updateMedicineStatus(medicine.id, newStatus)

            if (newStatus == "Completed") {
                // Cancel active alarms when medicine is completed
                reminderManager.cancelReminder(medicine.id)
            } else if (medicine.remindersEnabled) {
                // Reactivate alarms if marked active again
                val schedules = repository.getSchedulesForMedicine(medicine.id)
                val doseInfo = medicine.dose.ifEmpty { medicine.strength }
                schedules.forEach { sched ->
                    reminderManager.scheduleReminder(
                        medicineId = medicine.id,
                        timeOfDay = sched.timeOfDay,
                        medicineName = medicine.name,
                        doseInfo = doseInfo
                    )
                }
            }
        }
    }

    fun deleteMedicine(id: String) {
        viewModelScope.launch {
            val schedules = repository.getSchedulesForMedicine(id)
            schedules.forEach { s ->
                reminderManager.cancelReminder(id, s.timeOfDay)
            }
            reminderManager.cancelReminder(id)
            repository.deleteMedicine(id)
        }
    }

    suspend fun getMedicineById(id: String): MedicineEntity? {
        return repository.getMedicineById(id)
    }

    suspend fun getSchedulesForMedicine(medicineId: String): List<ScheduleEntity> {
        return repository.getSchedulesForMedicine(medicineId)
    }
}
