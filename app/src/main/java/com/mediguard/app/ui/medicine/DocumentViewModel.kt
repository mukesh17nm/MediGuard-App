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

    fun uploadPrescription(fileName: String, inputStream: InputStream, localPath: String? = null) {
        viewModelScope.launch {
            _uploadState.value = UploadState.Uploading
            try {
                val docId = repository.uploadPrescription(fileName, inputStream, localPath)
                _uploadState.value = UploadState.Success(docId)
            } catch (e: Exception) {
                _uploadState.value = UploadState.Error(e.message ?: "Unknown error")
            }
        }
    }

    fun updatePrescriptionData(
        documentId: String,
        title: String?,
        patientName: String?,
        diagnosis: String?,
        prescriptionDate: String?,
        ocrText: String?,
        summaryJson: String?,
        medicinesJson: String?,
        medicinesCount: Int,
        status: String
    ) {
        viewModelScope.launch {
            try {
                repository.updatePrescriptionData(
                    documentId = documentId,
                    title = title,
                    patientName = patientName,
                    diagnosis = diagnosis,
                    prescriptionDate = prescriptionDate,
                    ocrText = ocrText,
                    summaryJson = summaryJson,
                    medicinesJson = medicinesJson,
                    medicinesCount = medicinesCount,
                    status = status
                )
            } catch (_: Exception) {}
        }
    }

    fun getRecentDocuments(userId: String): kotlinx.coroutines.flow.Flow<List<com.mediguard.app.data.local.entity.DocumentEntity>> {
        return repository.getRecentDocuments(userId)
    }

    fun deleteDocument(documentId: String, userId: String) {
        viewModelScope.launch {
            try {
                repository.deleteDocument(documentId, userId)
            } catch (_: Exception) {}
        }
    }

    fun deleteAllDocuments(userId: String) {
        viewModelScope.launch {
            try {
                repository.deleteAllDocuments(userId)
            } catch (_: Exception) {}
        }
    }
}

sealed class UploadState {
    object Idle : UploadState()
    object Uploading : UploadState()
    data class Success(val path: String) : UploadState()
    data class Error(val message: String) : UploadState()
}
