package com.mediguard.app.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AppUpdateDto(
    @SerialName("id") val id: String? = null,
    @SerialName("version_code") val versionCode: Int = 1,
    @SerialName("version_name") val versionName: String = "1.0",
    @SerialName("title") val title: String = "App Update Available",
    @SerialName("release_notes") val releaseNotes: String = "",
    @SerialName("apk_url") val apkUrl: String? = null,
    @SerialName("sha256") val sha256: String? = null,
    @SerialName("apk_size_bytes") val apkSizeBytes: Long? = null,
    @SerialName("is_mandatory") val isMandatory: Boolean = false,
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("created_at") val createdAt: String? = null
)
