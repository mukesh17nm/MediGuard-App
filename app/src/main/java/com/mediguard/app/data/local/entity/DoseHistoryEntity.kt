package com.mediguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "dose_history",
    foreignKeys = [
        ForeignKey(
            entity = MedicineEntity::class,
            parentColumns = ["id"],
            childColumns = ["medicineId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["medicineId"]),
        Index(value = ["scheduleId"])
    ]
)
data class DoseHistoryEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val medicineId: String,
    val scheduleId: String?,
    val scheduledTimeMs: Long,
    val actualActionTimeMs: Long?,
    val status: String,
    val syncStatus: String,
    val createdAt: Long,
    val updatedAt: Long
)
