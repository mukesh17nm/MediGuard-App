package com.mediguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val medicineId: String?,
    val fileName: String,
    val mimeType: String,
    val objectPath: String,
    val syncStatus: String = "PENDING_INSERT",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deletedAt: Long? = null,
    val localPath: String? = null,
    val title: String? = null,
    val patientName: String? = null,
    val diagnosis: String? = null,
    val prescriptionDate: String? = null,
    val ocrText: String? = null,
    val summaryJson: String? = null,
    val medicinesJson: String? = null,
    val medicinesCount: Int = 0,
    val status: String = "UPLOADED" // "UPLOADED", "SCANNED", "SAVED"
)
