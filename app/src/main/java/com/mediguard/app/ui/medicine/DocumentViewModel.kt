package com.mediguard.app.ui.medicine

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.domain.repository.DocumentRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.InputStream

class DocumentViewModel(private val repository: DocumentRepository) : ViewModel() {

    private val _uploadState = MutableStateFlow<UploadState>(UploadState.Idle)
    val uploadState: StateFlow<UploadState> = _uploadState.asStateFlow()

    fun uploadPrescription(fileName: String, inputStream: InputStream) {
        viewModelScope.launch {
            _uploadState.value = UploadState.Uploading
            try {
                val path = repository.uploadPrescription(fileName, inputStream)
                _uploadState.value = UploadState.Success(path)
            } catch (e: Exception) {
                _uploadState.value = UploadState.Error(e.message ?: "Unknown error")
            }
        }
    }

    fun getRecentDocuments(userId: String): kotlinx.coroutines.flow.Flow<List<com.mediguard.app.data.local.entity.DocumentEntity>> {
        return repository.getRecentDocuments(userId)
    }
}

sealed class UploadState {
    object Idle : UploadState()
    object Uploading : UploadState()
    data class Success(val path: String) : UploadState()
    data class Error(val message: String) : UploadState()
}
