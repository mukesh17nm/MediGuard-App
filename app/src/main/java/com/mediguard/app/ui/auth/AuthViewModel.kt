package com.mediguard.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.local.entity.UserEntity
import com.mediguard.app.domain.repository.AuthRepository
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class AuthState {
    object Idle : AuthState()
    object Loading : AuthState()
    object Success : AuthState()
    data class OtpSent(val email: String, val isSignup: Boolean, val isForgotPassword: Boolean = false) : AuthState()
    object PasswordChanged : AuthState()
    object SignedOut : AuthState()
    object PasswordResetSuccess : AuthState()
    data class Error(val message: String) : AuthState()
}

class AuthViewModel(private val repository: AuthRepository) : ViewModel() {

    private val _authState = MutableStateFlow<AuthState>(AuthState.Idle)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    fun login(email: String, passwordHash: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.login(email, passwordHash)
            result.onSuccess {
                _authState.value = AuthState.Success
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Login failed")
            }
        }
    }

    fun register(fullName: String, email: String, passwordHash: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.registerUser(fullName, email, passwordHash)
            result.onSuccess {
                val sessionUser = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user
                val isEmailConfirmed = sessionUser?.emailConfirmedAt != null
                if (repository.restoreSession() && isEmailConfirmed) {
                    _authState.value = AuthState.Success
                } else {
                    _authState.value = AuthState.OtpSent(email, isSignup = true)
                }
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Registration failed")
            }
        }
    }

    fun sendOtp(email: String, isSignup: Boolean = false) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.sendOtpToEmail(email)
            result.onSuccess {
                _authState.value = AuthState.OtpSent(email, isSignup = isSignup)
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Failed to send OTP")
            }
        }
    }

    fun sendForgotPasswordOtp(email: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.resetPasswordForEmail(email)
            result.onSuccess {
                _authState.value = AuthState.OtpSent(email, isSignup = false, isForgotPassword = true)
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Failed to send reset code")
            }
        }
    }

    fun resetPassword(email: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.resetPasswordForEmail(email)
            result.onSuccess {
                _authState.value = AuthState.PasswordResetSuccess
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Failed to send reset email")
            }
        }
    }

    fun verifyOtp(email: String, token: String, isSignup: Boolean = false, isForgotPassword: Boolean = false) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.verifyEmailOtp(email, token, isSignup, isForgotPassword)
            result.onSuccess {
                _authState.value = AuthState.Success
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Invalid OTP")
            }
        }
    }

    fun changePassword(newPassword: String) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.changePassword(newPassword)
            result.onSuccess {
                _authState.value = AuthState.PasswordChanged
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Failed to update password")
            }
        }
    }

    fun signInWithGoogle() {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.signInWithGoogle()
            // On success, the Supabase Auth plugin will handle the redirect back to the app via Deep Link
            // We just set loading state. If it fails before launching browser, we show error.
            result.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Google Sign-In failed to start")
            }
        }
    }

    fun updateProfile(fullName: String, phone: String, dob: String, gender: String, bloodGroup: String, profilePhotoPath: String? = null) {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            val result = repository.updateProfile(fullName, phone, dob, gender, bloodGroup, profilePhotoPath)
            result.onSuccess {
                _authState.value = AuthState.Success
            }.onFailure {
                _authState.value = AuthState.Error(it.message ?: "Failed to update profile")
            }
        }
    }
    
    fun logout() {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                repository.logout()
                _authState.value = AuthState.SignedOut
            } catch (e: Exception) {
                // If the error message contains LOCAL_DATA_WARNING, we might want to prompt the user
                _authState.value = AuthState.Error(e.message ?: "Logout failed")
            }
        }
    }

    fun forceLogout() {
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                if (repository is com.mediguard.app.data.repository.AuthRepositoryImpl) {
                    repository.forceLogoutAcknowledgeLocalDataLoss()
                    _authState.value = AuthState.SignedOut
                }
            } catch (e: Exception) {
                _authState.value = AuthState.Error(e.message ?: "Logout failed")
            }
        }
    }
    
    fun resetState() {
        _authState.value = AuthState.Idle
    }
}
