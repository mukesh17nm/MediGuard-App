package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ProfileDto(
    val id: String,
    @SerialName("display_name") val displayName: String?,
    @SerialName("full_name") val fullName: String? = null,
    val email: String?,
    val phone: String? = null,
    val dob: String? = null,
    val gender: String? = null,
    @SerialName("profile_photo_path") val profilePhotoPath: String? = null,
    @SerialName("preferred_language") val preferredLanguage: String?,
    @SerialName("blood_group") val bloodGroup: String?,
    val role: String? = null,
    @SerialName("is_suspended") val isSuspended: Boolean? = null,
    @SerialName("is_memory_enabled") val isMemoryEnabled: Boolean? = true,
    @SerialName("memory_erased_at") val memoryErasedAt: String? = null,
    @SerialName("created_at") val createdAt: String?,
    @SerialName("updated_at") val updatedAt: String?
)

@Serializable
data class ProfileUpdateDto(
    val id: String,
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("full_name") val fullName: String,
    val phone: String,
    val dob: String,
    val gender: String,
    @SerialName("blood_group") val bloodGroup: String,
    @SerialName("profile_photo_path") val profilePhotoPath: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null
)

fun com.mediguard.app.data.local.entity.UserEntity.toDto() = ProfileDto(
    id = id,
    displayName = fullName,
    fullName = fullName,
    email = email,
    phone = phone,
    dob = dob,
    gender = gender,
    profilePhotoPath = profilePhotoPath,
    preferredLanguage = preferredLanguage,
    bloodGroup = bloodGroup,
    createdAt = java.time.Instant.ofEpochMilli(createdAt).toString(),
    updatedAt = java.time.Instant.ofEpochMilli(updatedAt).toString()
)

fun ProfileDto.toEntity(syncStatus: String = "SYNCED"): com.mediguard.app.data.local.entity.UserEntity {
    val createdMs = createdAt?.let { try { java.time.Instant.parse(it).toEpochMilli() } catch (e: Exception) { null } } ?: System.currentTimeMillis()
    val updatedMs = updatedAt?.let { try { java.time.Instant.parse(it).toEpochMilli() } catch (e: Exception) { null } } ?: System.currentTimeMillis()
    return com.mediguard.app.data.local.entity.UserEntity(
        id = id,
        fullName = fullName ?: displayName ?: "",
        email = email ?: "",
        gender = gender ?: "",
        phone = phone ?: "",
        dob = dob,
        profilePhotoPath = profilePhotoPath ?: "",
        bloodGroup = bloodGroup,
        passwordHash = "", // Intentionally wiped, as we shouldn't sync passwords
        preferredLanguage = preferredLanguage ?: "English",
        syncStatus = syncStatus,
        createdAt = createdMs,
        updatedAt = updatedMs
    )
}
