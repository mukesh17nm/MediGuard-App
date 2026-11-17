package com.mediguard.app.data.repository

import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.domain.repository.AuthRepository
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.gotrue.providers.builtin.Email
import io.github.jan.supabase.gotrue.OtpType
import io.github.jan.supabase.gotrue.providers.Google
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import io.github.jan.supabase.gotrue.SignOutScope

class AuthRepositoryImpl(private val context: android.content.Context) : AuthRepository {
    private val auth = SupabaseService.client.auth

    private fun sanitizeErrorMessage(e: Exception): String {
        val raw = e.message ?: return "An unexpected error occurred. Please try again."
        var cleaned = if (raw.contains("URL:")) raw.substringBefore("URL:").trim() else raw.trim()
        if (cleaned.contains("Headers:", ignoreCase = true)) {
            cleaned = cleaned.substringBefore("Headers:").trim()
        }
        if (cleaned.contains("RestException:", ignoreCase = true)) {
            cleaned = cleaned.substringAfter("RestException:").trim()
        }
        if (cleaned.contains("HttpRequestException:", ignoreCase = true)) {
            cleaned = cleaned.substringAfter("HttpRequestException:").trim()
        }

        // Clean any remaining URLs, tokens, keys or brackets
        cleaned = cleaned.replace(Regex("""https?://\S+"""), "")
        cleaned = cleaned.replace(Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE), "")
        cleaned = cleaned.replace(Regex("""sb_[a-zA-Z0-9_-]+"""), "")
        cleaned = cleaned.trim()

        return when {
            cleaned.contains("For security purposes", ignoreCase = true) || 
            cleaned.contains("rate limit", ignoreCase = true) ||
            cleaned.contains("over_email_send_rate_limit", ignoreCase = true) -> {
                val seconds = Regex("""(\d+)\s*seconds""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
                if (seconds != null) {
                    "For security purposes, you can only request this after $seconds seconds."
                } else {
                    "Too many requests. Please wait a moment before trying again."
                }
            }
            cleaned.contains("already registered", ignoreCase = true) || 
            cleaned.contains("already exists", ignoreCase = true) ||
            cleaned.contains("user_already_exists", ignoreCase = true) ->
                "An account with this email already exists. Please sign in."
            cleaned.contains("Invalid login credentials", ignoreCase = true) || 
            cleaned.contains("invalid_credentials", ignoreCase = true) ->
                "Invalid email or password."
            cleaned.contains("Email not confirmed", ignoreCase = true) ->
                "Please verify your email with the OTP code sent to your inbox."
            cleaned.contains("535") || cleaned.contains("SMTP") || cleaned.contains("Error sending confirmation", ignoreCase = true) ->
                "Email delivery error. Please check your Supabase project SMTP configuration or try logging in."
            cleaned.contains("Token has expired", ignoreCase = true) || 
            cleaned.contains("invalid token", ignoreCase = true) || 
            cleaned.contains("otp_expired", ignoreCase = true) ->
                "Invalid or expired verification code. Please request a new code."
            cleaned.contains("password", ignoreCase = true) && cleaned.contains("least", ignoreCase = true) ->
                "Password must be at least 6 characters."
            else -> {
                val firstLine = cleaned.lines().firstOrNull { it.isNotBlank() } ?: "Operation failed. Please try again."
                if (firstLine.contains("http", ignoreCase = true) || firstLine.contains("apikey", ignoreCase = true)) {
                    "An unexpected error occurred. Please try again."
                } else {
                    firstLine.take(120).trim()
                }
            }
        }
    }

    override suspend fun registerUser(fullName: String, email: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            auth.signUpWith(Email) {
                this.email = email
                this.password = password
                data = kotlinx.serialization.json.buildJsonObject {
                    put("full_name", kotlinx.serialization.json.JsonPrimitive(fullName))
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }

    override suspend fun login(email: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            val userId = getCurrentUserId()
            if (!userId.isNullOrBlank()) {
                try {
                    com.mediguard.app.notifications.ReminderManager(context).rescheduleUserActiveReminders(userId)
                } catch (rErr: Exception) {
                    android.util.Log.w("AuthRepository", "Failed to schedule user reminders on login: ${rErr.message}")
                }
            }
            com.mediguard.app.data.remote.LoginActivityTracker.recordLogin(context)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }

    override suspend fun sendOtpToEmail(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            auth.signInWith(io.github.jan.supabase.gotrue.providers.builtin.OTP) {
                this.email = email
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }

    override suspend fun getCurrentUserId(): String? {
        return auth.currentSessionOrNull()?.user?.id
    }

    override suspend fun getEffectiveUserId(): String {
        return auth.currentSessionOrNull()?.user?.id ?: "guest"
    }

    override suspend fun logout() = withContext(Dispatchers.IO) {
        val userId = getCurrentUserId()
        if (userId.isNullOrBlank()) {
            performSafeSignOut()
            return@withContext
        }
        
        // 1. Cancel pending SyncWorker jobs for this account
        com.mediguard.app.data.sync.SyncManager.cancelAllSync(context)
        
        // 2. Safely acquire mutex to coordinate with any active sync
        com.mediguard.app.data.sync.SyncManager.syncMutex.withLock {
            val db = com.mediguard.app.data.local.AppDatabase.getDatabase(context)
            
            // Check remote-syncable pending data for this account only
            val unsyncedMeds = db.medicineDao().getUnsyncedCount(userId)
            val unsyncedDocs = db.documentDao().getUnsyncedCount(userId)
            if (unsyncedMeds > 0 || unsyncedDocs > 0) {
                throw Exception("LOCAL_DATA_WARNING: You have pending offline changes ($unsyncedMeds medicines, $unsyncedDocs documents). Please connect to the internet and wait for them to sync before logging out.")
            }

            // Check local-only data limitations for this account only
            val localHistory = db.doseHistoryDao().getLocalOnlyCount(userId)
            val localMessages = db.messageDao().getLocalOnlyCount(userId)
            if (localHistory > 0 || localMessages > 0) {
                throw Exception("LOCAL_DATA_WARNING: Logging out will permanently delete $localHistory dose logs and $localMessages chat messages because they are not backed up. Please confirm you want to proceed.")
            }
            
            performSafeSignOut()
        }
    }

    // Bypass method for when user explicitly confirms logout
    suspend fun forceLogoutAcknowledgeLocalDataLoss() = withContext(Dispatchers.IO) {
        com.mediguard.app.data.sync.SyncManager.cancelAllSync(context)
        com.mediguard.app.data.sync.SyncManager.syncMutex.withLock {
            performSafeSignOut()
        }
    }

    private suspend fun performSafeSignOut() {
        try {
            val userId = getCurrentUserId()
            val reminderManager = com.mediguard.app.notifications.ReminderManager(context)
            if (!userId.isNullOrBlank()) {
                reminderManager.cancelRemindersForUser(userId)
            } else {
                reminderManager.cancelAllReminders()
            }
            val nm = context.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            nm?.cancelAll()
        } catch (alarmErr: Exception) {
            android.util.Log.w("AuthRepository", "Failed to cancel alarms on logout: ${alarmErr.message}")
        }
        try {
            val userId = getCurrentUserId()
            if (!userId.isNullOrBlank()) {
                val db = com.mediguard.app.data.local.AppDatabase.getDatabase(context)
                val memoryRepo = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(
                    memoryDao = db.medicalMemoryDao(),
                    userDao = db.userDao(),
                    context = context
                )
                // Safely purge local Room medical memory cache on logout (preserves Supabase cloud records)
                memoryRepo.clearLocalRoomCache(userId)
            }
        } catch (memErr: Exception) {
            android.util.Log.w("AuthRepository", "Failed to clear local medical memory cache on logout: ${memErr.message}")
        }
        try {
            com.mediguard.app.data.remote.LoginActivityTracker.recordLogout(context)
        } catch (logErr: Exception) {
            android.util.Log.w("AuthRepository", "Failed to record logout event: ${logErr.message}")
        }
        try {
            auth.signOut(SignOutScope.LOCAL)
        } catch (e: Exception) {
            val safeMessage = sanitizeErrorMessage(e)
            android.util.Log.w("AuthRepository", "Remote signOut call failed ($safeMessage). Proceeding to clear local session.")
        } finally {
            try {
                auth.clearSession()
            } catch (clearError: Exception) {
                val safeClearMessage = sanitizeErrorMessage(clearError)
                android.util.Log.e("AuthRepository", "Failed to clear local session: $safeClearMessage")
            }
        }
    }

    override suspend fun resetPasswordForEmail(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            auth.resetPasswordForEmail(email)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }

    override suspend fun verifyEmailOtp(
        email: String,
        token: String,
        isSignup: Boolean,
        isForgotPassword: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val cleanToken = token.trim()
            val otpType = when {
                isForgotPassword -> OtpType.Email.RECOVERY
                isSignup -> OtpType.Email.EMAIL
                else -> OtpType.Email.EMAIL
            }
            try {
                auth.verifyEmailOtp(
                    type = otpType,
                    email = email.trim(),
                    token = cleanToken
                )
            } catch (firstError: Exception) {
                @Suppress("DEPRECATION")
                if (isSignup) {
                    auth.verifyEmailOtp(
                        type = OtpType.Email.SIGNUP,
                        email = email.trim(),
                        token = cleanToken
                    )
                } else if (isForgotPassword) {
                    auth.verifyEmailOtp(
                        type = OtpType.Email.MAGIC_LINK,
                        email = email.trim(),
                        token = cleanToken
                    )
                } else {
                    throw firstError
                }
            }
            if (!isForgotPassword) {
                com.mediguard.app.data.remote.LoginActivityTracker.recordLogin(context)
                val verifiedUserId = getCurrentUserId()
                if (!verifiedUserId.isNullOrBlank()) {
                    try {
                        com.mediguard.app.notifications.ReminderManager(context).rescheduleUserActiveReminders(verifiedUserId)
                    } catch (_: Exception) {}
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }

    override suspend fun changePassword(newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            auth.modifyUser {
                this.password = newPassword
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }

    override suspend fun signInWithGoogle(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            auth.signInWith(Google, redirectUrl = "mediguard://login-callback")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }

    override suspend fun restoreSession(): Boolean = withContext(Dispatchers.IO) {
        try {
            val session = auth.currentSessionOrNull()
            session != null
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun updateProfile(
        fullName: String,
        phone: String,
        dob: String,
        gender: String,
        bloodGroup: String,
        profilePhotoPath: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val session = auth.currentSessionOrNull() ?: return@withContext Result.failure(Exception("Not logged in"))
            val userId = session.user?.id ?: return@withContext Result.failure(Exception("No user id"))
            val isUuid = runCatching { java.util.UUID.fromString(userId) }.isSuccess
            if (!isUuid) {
                return@withContext Result.failure(Exception("Cannot persist profile for non-authenticated user."))
            }

            val db = com.mediguard.app.data.local.AppDatabase.getDatabase(context)
            var remoteWriteSucceeded = false
            var remoteStoragePath: String? = null

            // If a local profile photo exists, upload it to Supabase Storage bucket 'prescriptions' under user's folder
            if (!profilePhotoPath.isNullOrBlank()) {
                val photoFile = java.io.File(profilePhotoPath)
                if (photoFile.exists()) {
                    try {
                        val storagePath = "$userId/avatar.jpg"
                        com.mediguard.app.data.remote.SupabaseService.client.storage["prescriptions"].upload(
                            path = storagePath,
                            data = photoFile.readBytes(),
                            upsert = true
                        )
                        remoteStoragePath = storagePath
                    } catch (e: Exception) {
                        android.util.Log.w("AuthRepo", "Supabase storage avatar upload warning: ${e.message}")
                    }
                }
            }

            // 1. Update Supabase public.profiles table using typed DTO
            try {
                val existingLocal = db.userDao().getUserById(userId)
                val finalRemotePath = remoteStoragePath ?: if (existingLocal?.profilePhotoPath?.startsWith(userId) == true) existingLocal.profilePhotoPath else null

                val updateData = com.mediguard.app.data.remote.dto.ProfileUpdateDto(
                    id = userId,
                    displayName = fullName,
                    fullName = fullName,
                    phone = phone,
                    dob = dob,
                    gender = gender,
                    bloodGroup = bloodGroup,
                    profilePhotoPath = finalRemotePath,
                    updatedAt = java.time.Instant.now().toString()
                )
                com.mediguard.app.data.remote.SupabaseService.client.postgrest["profiles"].upsert(updateData)
                remoteWriteSucceeded = true
            } catch (e: Exception) {
                android.util.Log.e("AuthRepo", "Remote profile update failed: ${e.message}")
                val msg = e.message ?: ""
                if (msg.contains("violates row-level security", ignoreCase = true) || msg.contains("401") || msg.contains("403")) {
                    return@withContext Result.failure(Exception("Security error: Not authorized to update this profile."))
                }
            }

            // 2. Also save to Supabase Auth user metadata
            try {
                auth.modifyUser {
                    data = kotlinx.serialization.json.buildJsonObject {
                        put("full_name", kotlinx.serialization.json.JsonPrimitive(fullName))
                        put("phone", kotlinx.serialization.json.JsonPrimitive(phone))
                        put("dob", kotlinx.serialization.json.JsonPrimitive(dob))
                        put("gender", kotlinx.serialization.json.JsonPrimitive(gender))
                        put("blood_group", kotlinx.serialization.json.JsonPrimitive(bloodGroup))
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("AuthRepo", "Metadata update deferred: ${e.message}")
            }

            // 3. Update local DB with verified syncStatus
            val user = db.userDao().getUserById(userId)
            val syncStatus = if (remoteWriteSucceeded) "SYNCED" else "PENDING_UPDATE"
            val effectiveLocalPhotoPath = profilePhotoPath ?: user?.profilePhotoPath ?: ""
            if (user != null) {
                val updatedUser = user.copy(
                    fullName = fullName,
                    phone = phone,
                    dob = dob,
                    gender = gender,
                    bloodGroup = bloodGroup,
                    profilePhotoPath = effectiveLocalPhotoPath,
                    syncStatus = syncStatus,
                    updatedAt = System.currentTimeMillis()
                )
                db.userDao().insertUser(updatedUser)
            } else {
                val newUser = com.mediguard.app.data.local.entity.UserEntity(
                    id = userId,
                    fullName = fullName,
                    email = session.user?.email ?: "",
                    phone = phone,
                    gender = gender,
                    bloodGroup = bloodGroup,
                    dob = dob,
                    profilePhotoPath = effectiveLocalPhotoPath,
                    passwordHash = "",
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                    preferredLanguage = "en",
                    syncStatus = syncStatus
                )
                db.userDao().insertUser(newUser)
            }
            
            try {
                com.mediguard.app.util.UserActivityTracker.recordEvent(
                    userId = userId,
                    eventType = "PROFILE_UPDATED",
                    title = "Profile Updated",
                    details = "Personal and clinical profile updated"
                )
            } catch (_: Exception) {}
            
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(sanitizeErrorMessage(e)))
        }
    }
}
