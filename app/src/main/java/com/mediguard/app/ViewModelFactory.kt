package com.mediguard.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.repository.AuthRepositoryImpl
import com.mediguard.app.ui.auth.AuthViewModel

class ViewModelFactory(
    private val application: MediGuardApplication
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AuthViewModel::class.java)) {
            val authRepository = com.mediguard.app.data.repository.AuthRepositoryImpl(application)
            return AuthViewModel(authRepository) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.home.HomeViewModel::class.java)) {
            return com.mediguard.app.ui.home.HomeViewModel(application) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.history.HistoryViewModel::class.java)) {
            return com.mediguard.app.ui.history.HistoryViewModel(application) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.medicine.MedicineViewModel::class.java)) {
            val database = AppDatabase.getDatabase(application)
            val medicineRepository = com.mediguard.app.data.repository.MedicineRepositoryImpl(database.medicineDao(), application)
            val reminderManager = com.mediguard.app.notifications.ReminderManager(application)
            return com.mediguard.app.ui.medicine.MedicineViewModel(medicineRepository, reminderManager) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.chat.ChatViewModel::class.java)) {
            val database = AppDatabase.getDatabase(application)
            val authRepository = com.mediguard.app.data.repository.AuthRepositoryImpl(application)
            val memoryRepository = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(database.medicalMemoryDao(), application)
            val memoryRetrievalService = com.mediguard.app.domain.medicalmemory.MedicalMemoryRetrievalService(memoryRepository)
            return com.mediguard.app.ui.chat.ChatViewModel(
                messageDao = database.messageDao(),
                authRepository = authRepository,
                medicalMemoryRepository = memoryRepository,
                medicalMemoryRetrievalService = memoryRetrievalService,
                application = application
            ) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.medicine.DocumentViewModel::class.java)) {
            val repository = com.mediguard.app.data.repository.DocumentRepositoryImpl(application)
            return com.mediguard.app.ui.medicine.DocumentViewModel(repository) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.admin.AdminViewModel::class.java)) {
            val repository = com.mediguard.app.data.repository.AdminRepositoryImpl(application)
            return com.mediguard.app.ui.admin.AdminViewModel(repository) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.more.MedicalMemoryViewModel::class.java)) {
            val database = AppDatabase.getDatabase(application)
            val authRepository = com.mediguard.app.data.repository.AuthRepositoryImpl(application)
            val memoryRepository = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(database.medicalMemoryDao(), application)
            return com.mediguard.app.ui.more.MedicalMemoryViewModel(memoryRepository, authRepository) as T
        }
        if (modelClass.isAssignableFrom(com.mediguard.app.ui.nearby.NearbyHealthcareViewModel::class.java)) {
            return com.mediguard.app.ui.nearby.NearbyHealthcareViewModel(application) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
