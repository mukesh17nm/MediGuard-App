package com.mediguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "medicines")
data class MedicineEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val name: String,
    val strength: String,
    val dose: String,
    val unit: String,
    val frequency: String,
    val startDate: Long,
    val endDate: Long?,
    val instructions: String,
    val notes: String?,
    val remindersEnabled: Boolean,
    val status: String,
    val syncStatus: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?
)
