package com.mediguard.app.ui.more

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.domain.medicalmemory.MedicalMemoryCategory
import com.mediguard.app.domain.medicalmemory.MedicalMemoryItem
import com.mediguard.app.domain.medicalmemory.MedicalMemoryRepository
import com.mediguard.app.domain.medicalmemory.PatientMedicalMemorySummary
import com.mediguard.app.domain.repository.AuthRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MedicalMemoryViewModel(
    private val memoryRepository: MedicalMemoryRepository,
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _isMemoryEnabled = MutableStateFlow(true)
    val isMemoryEnabled: StateFlow<Boolean> = _isMemoryEnabled.asStateFlow()

    private val _memories = MutableStateFlow<List<MedicalMemoryItem>>(emptyList())
    val memories: StateFlow<List<MedicalMemoryItem>> = _memories.asStateFlow()

    private val _summary = MutableStateFlow<PatientMedicalMemorySummary?>(null)
    val summary: StateFlow<PatientMedicalMemorySummary?> = _summary.asStateFlow()

    private val _selectedCategory = MutableStateFlow<MedicalMemoryCategory?>(null)
    val selectedCategory: StateFlow<MedicalMemoryCategory?> = _selectedCategory.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val filteredMemories: StateFlow<List<MedicalMemoryItem>> = combine(
        _memories,
        _selectedCategory
    ) { all, category ->
        if (category == null) all else all.filter { it.category == category }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        loadData()
    }

    fun loadData() {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                val uid = authRepository.getEffectiveUserId()
                _isMemoryEnabled.value = memoryRepository.isMemoryEnabled(uid)
                _memories.value = memoryRepository.getActiveMemories(uid)
                _summary.value = memoryRepository.getLatestSummary(uid)
            } catch (e: Exception) {
                _statusMessage.value = "Failed to load medical memory: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun setCategoryFilter(category: MedicalMemoryCategory?) {
        _selectedCategory.value = category
    }

    fun toggleMemoryCollection(enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                val uid = authRepository.getEffectiveUserId()
                memoryRepository.setMemoryEnabled(uid, enabled)
                _isMemoryEnabled.value = enabled
                _statusMessage.value = if (enabled) {
                    "Personal medical memory enabled. MediGuard Talk will recall your active medical context."
                } else {
                    "Personal medical memory is paused. Existing records remain stored in your account, but AI retrieval is turned off."
                }
            } catch (e: Exception) {
                _statusMessage.value = "Failed to update memory preference: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                val uid = authRepository.getEffectiveUserId()
                memoryRepository.deleteMemory(memoryId, uid)
                _memories.value = memoryRepository.getActiveMemories(uid)
                _summary.value = memoryRepository.getLatestSummary(uid)
                _statusMessage.value = "Memory item deleted"
            } catch (e: Exception) {
                _statusMessage.value = "Failed to delete memory item: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun clearSummary() {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                val uid = authRepository.getEffectiveUserId()
                memoryRepository.deleteAllSummaries(uid)
                _summary.value = null
                _statusMessage.value = "AI summary cleared and reset"
            } catch (e: Exception) {
                _statusMessage.value = "Failed to clear summary: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun eraseAllPersonalMedicalMemory() {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                val uid = authRepository.getEffectiveUserId()
                val result = memoryRepository.eraseAllPersonalMedicalMemory(uid)
                if (result.isSuccess) {
                    _memories.value = emptyList()
                    _summary.value = null
                    _statusMessage.value = "All personal medical memories and AI summaries have been permanently erased."
                } else {
                    _statusMessage.value = "Memory erasure incomplete: ${result.exceptionOrNull()?.localizedMessage}"
                }
            } catch (e: Exception) {
                _statusMessage.value = "Failed to erase memories: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun clearAllMemories() {
        eraseAllPersonalMedicalMemory()
    }

    fun restoreMemoriesFromCloud() {
        viewModelScope.launch(Dispatchers.IO) {
            _isLoading.value = true
            try {
                val uid = authRepository.getEffectiveUserId()
                val result = memoryRepository.restoreAccountMedicalMemory(uid)
                if (result.isSuccess) {
                    _memories.value = memoryRepository.getActiveMemories(uid)
                    _summary.value = memoryRepository.getLatestSummary(uid)
                    _statusMessage.value = "Medical memory synchronized from cloud"
                } else {
                    _statusMessage.value = "Could not synchronize with cloud: ${result.exceptionOrNull()?.localizedMessage}"
                }
            } catch (e: Exception) {
                _statusMessage.value = "Failed to restore cloud memory: ${e.localizedMessage}"
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }
}
