package com.mediguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "schedules",
    foreignKeys = [
        ForeignKey(
            entity = MedicineEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicineId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["medicineId"])]
)
data class ScheduleEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val medicineId: String,
    val timeOfDay: String,
    val syncStatus: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long?
)
