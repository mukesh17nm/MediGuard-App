package com.mediguard.app.util

import android.content.Context
import android.graphics.BitmapFactory
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.SupabaseService
import io.github.jan.supabase.gotrue.user.UserInfo
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object GoogleAvatarHelper {

    /**
     * Checks if the user is logging in with Google OAuth for the first time and has no profile avatar.
     * If so, sets their initial profile photo to their Google account photo.
     *
     * IMPORTANT: If the user already has a local avatar or a remote profile photo path,
     * this method NEVER touches or overwrites it on subsequent logins.
     */
    suspend fun syncGoogleAvatarOnFirstLogin(context: Context, user: UserInfo) = withContext(Dispatchers.IO) {
        try {
            val userId = user.id
            if (userId.isBlank()) return@withContext

            val userAvatarFile = File(context.filesDir, "users/$userId/profile_avatar.jpg")
            val db = AppDatabase.getDatabase(context)
            val localUser = db.userDao().getUserById(userId)

            // 1. If local avatar already exists or localUser.profilePhotoPath is set, DO NOT overwrite!
            if (userAvatarFile.exists() && userAvatarFile.length() > 0) {
                return@withContext
            }
            val existingLocalPath = localUser?.profilePhotoPath
            if (!existingLocalPath.isNullOrBlank() && File(existingLocalPath).exists()) {
                return@withContext
            }

            // 2. Check remote profile - if remote profile already has a photo configured, DO NOT overwrite!
            val remoteProfile = try {
                SupabaseService.client.postgrest["profiles"]
                    .select { filter { eq("id", userId) } }
                    .decodeSingleOrNull<com.mediguard.app.data.remote.dto.ProfileDto>()
            } catch (_: Exception) {
                null
            }
            if (!remoteProfile?.profilePhotoPath.isNullOrBlank()) {
                return@withContext
            }

            // 3. Extract avatar URL from user metadata (Google OAuth provides "avatar_url" or "picture")
            val rawAvatarUrl = user.userMetadata?.get("avatar_url")?.jsonPrimitive?.contentOrNull
                ?: user.userMetadata?.get("picture")?.jsonPrimitive?.contentOrNull
                ?: user.userMetadata?.get("avatar_url")?.toString()?.trim('"')
                ?: user.userMetadata?.get("picture")?.toString()?.trim('"')

            if (rawAvatarUrl.isNullOrBlank() || (!rawAvatarUrl.startsWith("http://") && !rawAvatarUrl.startsWith("https://"))) {
                return@withContext
            }

            // 4. Download Google account avatar bytes
            val connection = URL(rawAvatarUrl).openConnection() as HttpURLConnection
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.instanceFollowRedirects = true
            val bytes = connection.inputStream.use { it.readBytes() }

            if (bytes.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    userAvatarFile.parentFile?.mkdirs()
                    userAvatarFile.writeBytes(bytes)

                    // Update local Room database with avatar path
                    if (localUser != null) {
                        db.userDao().insertUser(localUser.copy(profilePhotoPath = userAvatarFile.absolutePath))
                    }

                    // Also upload to remote profile so cloud storage reflects initial avatar
                    try {
                        val storagePath = "$userId/avatar.jpg"
                        SupabaseService.client.storage["prescriptions"].upload(
                            path = storagePath,
                            data = bytes,
                            upsert = true
                        )
                        val updateDto = com.mediguard.app.data.remote.dto.ProfileUpdateDto(
                            id = userId,
                            fullName = localUser?.fullName ?: user.userMetadata?.get("full_name")?.jsonPrimitive?.contentOrNull ?: "Patient",
                            phone = localUser?.phone ?: "",
                            dob = localUser?.dob ?: "",
                            gender = localUser?.gender ?: "",
                            bloodGroup = localUser?.bloodGroup ?: "",
                            profilePhotoPath = storagePath
                        )
                        SupabaseService.client.postgrest["profiles"].upsert(updateDto)
                    } catch (_: Exception) {
                        // Remote sync failure is non-fatal; local avatar will still be displayed!
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("GoogleAvatarHelper", "Failed to sync first-time Google avatar: ${e.message}")
        }
    }
}
