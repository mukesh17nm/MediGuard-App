package com.mediguard.app.ui.medicine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.data.local.entity.ScheduleEntity
import com.mediguard.app.domain.medical.ClinicalSafetyEngine
import com.mediguard.app.domain.medical.ClinicalSafetyReport
import com.mediguard.app.domain.medicine.CalculatedMedicineStatus
import com.mediguard.app.domain.medicine.MedicineStatusHelper
import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.repository.MedicineRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

sealed class SaveMedicineResult {
    object Idle : SaveMedicineResult()
    object Loading : SaveMedicineResult()
    data class Success(val medicineId: String, val isUpdate: Boolean) : SaveMedicineResult()
    data class Error(val message: String) : SaveMedicineResult()
}

class MedicineViewModel(
    private val repository: MedicineRepository,
    private val reminderManager: com.mediguard.app.notifications.ReminderManager
) : ViewModel() {

    private val _saveResult = MutableStateFlow<SaveMedicineResult>(SaveMedicineResult.Idle)
    val saveResult: StateFlow<SaveMedicineResult> = _saveResult.asStateFlow()

    fun resetSaveResult() {
        _saveResult.value = SaveMedicineResult.Idle
    }

    val allMedicines: StateFlow<List<MedicineEntity>> = repository.getAllMedicines()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Performs clinical safety screening across drug-drug interactions, duplicate active ingredients,
     * duplicate prescription therapies, known allergies, and dosage strengths.
     */
    fun evaluateSafety(
        medicines: List<ExtractedMedicine>,
        userAllergies: List<String> = emptyList()
    ): ClinicalSafetyReport {
        val today = LocalDate.now(ZoneId.systemDefault())
        val activeMeds = allMedicines.value.filter {
            MedicineStatusHelper.isMedicineActive(it, today)
        }
        return ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = medicines,
            activeMedicines = activeMeds,
            userAllergies = userAllergies
        )
    }

    fun saveMedicine(medicine: MedicineEntity, schedules: List<String>) {
        viewModelScope.launch {
            _saveResult.value = SaveMedicineResult.Loading
            try {
                repository.saveMedicineWithSchedules(medicine, schedules)
                val today = LocalDate.now(ZoneId.systemDefault())
                if (medicine.remindersEnabled && MedicineStatusHelper.isMedicineActive(medicine, today)) {
                    val doseInfo = medicine.dose.ifEmpty { medicine.strength }
                    schedules.forEach { time ->
                        reminderManager.scheduleReminder(
                            medicineId = medicine.id,
                            timeOfDay = time,
                            medicineName = medicine.name,
                            doseInfo = doseInfo,
                            allowImmediateCatchUp = true,
                            userId = medicine.userId
                        )
                    }
                }
                _saveResult.value = SaveMedicineResult.Success(medicine.id, isUpdate = false)
            } catch (e: Exception) {
                _saveResult.value = SaveMedicineResult.Error(e.message ?: "Failed to save medicine")
            }
        }
    }

    fun updateMedicine(medicine: MedicineEntity, schedules: List<String>) {
        viewModelScope.launch {
            _saveResult.value = SaveMedicineResult.Loading
            try {
                // Cancel previous reminders for this medicine first
                val existingSchedules = repository.getSchedulesForMedicine(medicine.id)
                existingSchedules.forEach { s ->
                    reminderManager.cancelReminder(medicine.id, s.timeOfDay, userId = medicine.userId)
                }
                reminderManager.cancelReminder(medicine.id, userId = medicine.userId)

                repository.updateMedicineWithSchedules(medicine, schedules)

                // Reschedule new reminders if dynamically active and enabled
                val today = LocalDate.now(ZoneId.systemDefault())
                if (medicine.remindersEnabled && MedicineStatusHelper.isMedicineActive(medicine, today)) {
                    val doseInfo = medicine.dose.ifEmpty { medicine.strength }
                    schedules.forEach { time ->
                        reminderManager.scheduleReminder(
                            medicineId = medicine.id,
                            timeOfDay = time,
                            medicineName = medicine.name,
                            doseInfo = doseInfo,
                            allowImmediateCatchUp = true,
                            userId = medicine.userId
                        )
                    }
                }
                _saveResult.value = SaveMedicineResult.Success(medicine.id, isUpdate = true)
            } catch (e: Exception) {
                _saveResult.value = SaveMedicineResult.Error(e.message ?: "Failed to update medicine")
            }
        }
    }

    fun toggleMedicineStatus(medicine: MedicineEntity) {
        viewModelScope.launch {
            val effective = MedicineStatusHelper.getEffectiveStatus(medicine)
            val isCompleted = effective == CalculatedMedicineStatus.COMPLETED
            val newStatus = if (isCompleted) "Active" else "Completed"
            repository.updateMedicineStatus(medicine.id, newStatus)

            if (newStatus == "Completed") {
                // Cancel active alarms when medicine is completed
                reminderManager.cancelReminder(medicine.id, userId = medicine.userId)
            } else if (medicine.remindersEnabled) {
                // Reactivate alarms if marked active again
                val schedules = repository.getSchedulesForMedicine(medicine.id)
                val doseInfo = medicine.dose.ifEmpty { medicine.strength }
                schedules.forEach { sched ->
                    reminderManager.scheduleReminder(
                        medicineId = medicine.id,
                        timeOfDay = sched.timeOfDay,
                        medicineName = medicine.name,
                        doseInfo = doseInfo,
                        userId = medicine.userId
                    )
                }
            }
        }
    }

    fun deleteMedicine(id: String) {
        viewModelScope.launch {
            val med = repository.getMedicineById(id)
            val userId = med?.userId ?: ""
            val schedules = repository.getSchedulesForMedicine(id)
            schedules.forEach { s ->
                reminderManager.cancelReminder(id, s.timeOfDay, userId = userId)
            }
            reminderManager.cancelReminder(id, userId = userId)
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
