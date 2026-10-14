package com.mediguard.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val id: String,
    val fullName: String,
    val email: String,
    val gender: String,
    val phone: String,
    val dob: String?,
    val bloodGroup: String?,
    val profilePhotoPath: String?,
    val passwordHash: String,
    val preferredLanguage: String,
    val syncStatus: String,
    val createdAt: Long,
    val updatedAt: Long
)
