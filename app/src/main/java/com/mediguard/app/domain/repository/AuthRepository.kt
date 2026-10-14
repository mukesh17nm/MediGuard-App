package com.mediguard.app.domain.repository

import com.mediguard.app.data.local.entity.UserEntity

interface AuthRepository {
    suspend fun registerUser(fullName: String, email: String, password: String): Result<Unit>
    suspend fun login(email: String, password: String): Result<Unit>
    suspend fun sendOtpToEmail(email: String): Result<Unit>
    suspend fun verifyEmailOtp(email: String, token: String, isSignup: Boolean = false, isForgotPassword: Boolean = false): Result<Unit>
    suspend fun changePassword(newPassword: String): Result<Unit>
    suspend fun getCurrentUserId(): String?
    suspend fun logout()
    suspend fun resetPasswordForEmail(email: String): Result<Unit>
    suspend fun signInWithGoogle(): Result<Unit>
    suspend fun restoreSession(): Boolean
    suspend fun updateProfile(fullName: String, phone: String, dob: String, gender: String, bloodGroup: String, profilePhotoPath: String? = null): Result<Unit>
    suspend fun getEffectiveUserId(): String
}
