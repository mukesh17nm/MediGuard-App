package com.mediguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val userId: String,
    val content: String,
    val isFromUser: Boolean,
    val timestamp: Long,
    val syncStatus: String = "PENDING_INSERT"
)
