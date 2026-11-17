package com.mediguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "patient_medical_memory",
    indices = [
        Index(value = ["userId", "category"]),
        Index(value = ["userId", "recordedAt"])
    ]
)
data class MedicalMemoryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val category: String,
    val title: String,
    val contentJson: String,
    val sourceType: String,
    val sourceId: String?,
    val confidence: Float,
    val verificationStatus: String,
    val recordedAt: Long,
    val effectiveDate: String,
    val updatedAt: Long,
    val isActive: Boolean,
    val deletedAt: Long?,
    val syncStatus: String
)

@Entity(
    tableName = "patient_memory_summaries",
    indices = [
        Index(value = ["userId"], unique = true)
    ]
)
data class MedicalMemorySummaryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val summaryMarkdown: String,
    val summaryJson: String,
    val version: Int,
    val generatedAt: Long,
    val updatedAt: Long,
    val syncStatus: String
)
