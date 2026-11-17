package com.mediguard.app.ui.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.remote.dto.AdminAuditLogDto
import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.data.remote.dto.LoginActivityDto
import com.mediguard.app.data.remote.dto.MedicineDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.domain.model.AdminDashboardStats
import com.mediguard.app.domain.model.ChartPoint
import com.mediguard.app.domain.model.FeedbackCategoryStat
import com.mediguard.app.domain.repository.AdminRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AdminViewModel(
    private val adminRepository: AdminRepository
) : ViewModel() {

    private val _dashboardStats = MutableStateFlow(AdminDashboardStats())
    val dashboardStats: StateFlow<AdminDashboardStats> = _dashboardStats.asStateFlow()

    private val _growthChartPoints = MutableStateFlow<List<ChartPoint>>(emptyList())
    val growthChartPoints: StateFlow<List<ChartPoint>> = _growthChartPoints.asStateFlow()

    private val _feedbackCategoryStats = MutableStateFlow<List<FeedbackCategoryStat>>(emptyList())
    val feedbackCategoryStats: StateFlow<List<FeedbackCategoryStat>> = _feedbackCategoryStats.asStateFlow()

    private val _usersList = MutableStateFlow<List<ProfileDto>>(emptyList())
    val usersList: StateFlow<List<ProfileDto>> = _usersList.asStateFlow()

    private val _selectedUser = MutableStateFlow<ProfileDto?>(null)
    val selectedUser: StateFlow<ProfileDto?> = _selectedUser.asStateFlow()

    private val _selectedUserMedicinesCount = MutableStateFlow(0)
    val selectedUserMedicinesCount: StateFlow<Int> = _selectedUserMedicinesCount.asStateFlow()

    private val _selectedUserMedicines = MutableStateFlow<List<MedicineDto>>(emptyList())
    val selectedUserMedicines: StateFlow<List<MedicineDto>> = _selectedUserMedicines.asStateFlow()

    private val _selectedUserFeedbackCount = MutableStateFlow(0)
    val selectedUserFeedbackCount: StateFlow<Int> = _selectedUserFeedbackCount.asStateFlow()

    private val _selectedUserFeedback = MutableStateFlow<List<FeedbackDto>>(emptyList())
    val selectedUserFeedback: StateFlow<List<FeedbackDto>> = _selectedUserFeedback.asStateFlow()

    private val _userActivityTimeline = MutableStateFlow<List<LoginActivityDto>>(emptyList())
    val userActivityTimeline: StateFlow<List<LoginActivityDto>> = _userActivityTimeline.asStateFlow()

    private val _userTimelineError = MutableStateFlow<String?>(null)
    val userTimelineError: StateFlow<String?> = _userTimelineError.asStateFlow()

    private val _feedbackList = MutableStateFlow<List<FeedbackDto>>(emptyList())
    val feedbackList: StateFlow<List<FeedbackDto>> = _feedbackList.asStateFlow()

    private val _feedbackError = MutableStateFlow<String?>(null)
    val feedbackError: StateFlow<String?> = _feedbackError.asStateFlow()

    private val _notificationsList = MutableStateFlow<List<BroadcastNotificationDto>>(emptyList())
    val notificationsList: StateFlow<List<BroadcastNotificationDto>> = _notificationsList.asStateFlow()

    private val _unreadNotifCount = MutableStateFlow(0L)
    val unreadNotifCount: StateFlow<Long> = _unreadNotifCount.asStateFlow()

    private val _loginActivityReport = MutableStateFlow<List<LoginActivityDto>>(emptyList())
    val loginActivityReport: StateFlow<List<LoginActivityDto>> = _loginActivityReport.asStateFlow()

    private val _adminAuditLogs = MutableStateFlow<List<AdminAuditLogDto>>(emptyList())
    val adminAuditLogs: StateFlow<List<AdminAuditLogDto>> = _adminAuditLogs.asStateFlow()

    private val _reportsError = MutableStateFlow<String?>(null)
    val reportsError: StateFlow<String?> = _reportsError.asStateFlow()

    private val _systemHealth = MutableStateFlow<Map<String, String>>(emptyMap())
    val systemHealth: StateFlow<Map<String, String>> = _systemHealth.asStateFlow()

    private val _adminDocuments = MutableStateFlow<List<com.mediguard.app.data.remote.dto.DocumentDto>>(emptyList())
    val adminDocuments: StateFlow<List<com.mediguard.app.data.remote.dto.DocumentDto>> = _adminDocuments.asStateFlow()

    private val _documentsLoading = MutableStateFlow(false)
    val documentsLoading: StateFlow<Boolean> = _documentsLoading.asStateFlow()

    private val _documentsError = MutableStateFlow<String?>(null)
    val documentsError: StateFlow<String?> = _documentsError.asStateFlow()

    private val _adminChatUsers = MutableStateFlow<List<com.mediguard.app.data.remote.dto.AdminChatUserSummary>>(emptyList())
    val adminChatUsers: StateFlow<List<com.mediguard.app.data.remote.dto.AdminChatUserSummary>> = _adminChatUsers.asStateFlow()

    private val _chatUsersLoading = MutableStateFlow(false)
    val chatUsersLoading: StateFlow<Boolean> = _chatUsersLoading.asStateFlow()

    private val _chatUsersError = MutableStateFlow<String?>(null)
    val chatUsersError: StateFlow<String?> = _chatUsersError.asStateFlow()

    private val _adminChatMessages = MutableStateFlow<List<com.mediguard.app.data.remote.dto.MessageDto>>(emptyList())
    val adminChatMessages: StateFlow<List<com.mediguard.app.data.remote.dto.MessageDto>> = _adminChatMessages.asStateFlow()

    private val _chatMessagesLoading = MutableStateFlow(false)
    val chatMessagesLoading: StateFlow<Boolean> = _chatMessagesLoading.asStateFlow()

    private val _chatMessagesError = MutableStateFlow<String?>(null)
    val chatMessagesError: StateFlow<String?> = _chatMessagesError.asStateFlow()

    private val _currentRangeDays = MutableStateFlow(30)
    val currentRangeDays: StateFlow<Int> = _currentRangeDays.asStateFlow()

    private val _currentChartDays = MutableStateFlow(10)
    val currentChartDays: StateFlow<Int> = _currentChartDays.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _messageEvent = MutableSharedFlow<String>()
    val messageEvent: SharedFlow<String> = _messageEvent.asSharedFlow()

    fun sanitizeErrorMessage(throwable: Throwable?): String = Companion.sanitizeErrorMessage(throwable)

    companion object {
        fun sanitizeErrorMessage(throwable: Throwable?): String {
            if (throwable == null) return "An unexpected error occurred."
            val raw = throwable.message.orEmpty()

            // 1. Strip URLs and Headers (including Ktor's Authorization: Bearer ...)
            // so that auth headers attached to HTTP errors do not cause false classification or leak tokens.
            var cleaned = if (raw.contains("URL:", ignoreCase = true)) {
                raw.substringBefore("URL:").trim()
            } else {
                raw.trim()
            }
            if (cleaned.contains("Headers:", ignoreCase = true)) {
                cleaned = cleaned.substringBefore("Headers:").trim()
            }
            if (cleaned.contains("RestException:", ignoreCase = true)) {
                cleaned = cleaned.substringAfter("RestException:").trim()
            }
            if (cleaned.contains("HttpRequestException:", ignoreCase = true)) {
                cleaned = cleaned.substringAfter("HttpRequestException:").trim()
            }

            // Scrub any remaining raw URLs, tokens, keys or JWTs
            cleaned = cleaned.replace(Regex("""https?://\S+"""), "")
            cleaned = cleaned.replace(Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE), "")
            cleaned = cleaned.replace(Regex("""sb_[a-zA-Z0-9_-]+"""), "")
            cleaned = cleaned.replace(Regex("""eyJ[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+\.[a-zA-Z0-9_-]+"""), "")
            cleaned = cleaned.trim()

            // 2. Classify: Schema Cache / Missing Table / Missing RPC
            if (cleaned.contains("schema cache", ignoreCase = true) ||
                cleaned.contains("PGRST200", ignoreCase = true) ||
                cleaned.contains("Could not find the table", ignoreCase = true) ||
                (cleaned.contains("relation", ignoreCase = true) && cleaned.contains("does not exist", ignoreCase = true)) ||
                cleaned.contains("42P01", ignoreCase = true) ||
                cleaned.contains("Could not find the function", ignoreCase = true) ||
                cleaned.contains("PGRST202", ignoreCase = true)
            ) {
                return "Database table or resource is not accessible in the schema cache. Please verify database migrations and table grants."
            }

            // 3. Classify: Database table grants missing on broadcast_notifications or profiles
            if (cleaned.contains("broadcast_notifications", ignoreCase = true) &&
                (cleaned.contains("permission denied", ignoreCase = true) || cleaned.contains("42501", ignoreCase = true))
            ) {
                return "Database permission missing: Run Migration 13 in Supabase SQL Editor to enable broadcast deletion."
            }
            if (cleaned.contains("profiles", ignoreCase = true) &&
                (cleaned.contains("permission denied", ignoreCase = true) || cleaned.contains("42501", ignoreCase = true))
            ) {
                return "Database permission missing: Run Migration 16 in Supabase SQL Editor to enable user deletion."
            }

            // 4. Classify: Authorization / Row-Level Security / Forbidden (403)
            if (cleaned.contains("violates row-level security", ignoreCase = true) ||
                cleaned.contains("row level security", ignoreCase = true) ||
                cleaned.contains("42501", ignoreCase = true) ||
                cleaned.contains("permission denied", ignoreCase = true) ||
                cleaned.contains("Access Denied", ignoreCase = true) ||
                cleaned.contains("403")
            ) {
                return "Access restricted: Your account does not have administrator privileges for this resource."
            }

            // 4. Classify: Authentication / Session Expired (401)
            if (cleaned.contains("JWT expired", ignoreCase = true) ||
                cleaned.contains("invalid JWT", ignoreCase = true) ||
                cleaned.contains("session expired", ignoreCase = true) ||
                cleaned.contains("claim 'exp'", ignoreCase = true) ||
                cleaned.contains("401") ||
                cleaned.contains("PGRST301", ignoreCase = true) ||
                cleaned.contains("token is expired", ignoreCase = true)
            ) {
                return "Session expired. Please sign in again to continue."
            }

            // 5. Classify: Network / Timeout / Host resolution
            if (cleaned.contains("timeout", ignoreCase = true) ||
                cleaned.contains("timed out", ignoreCase = true) ||
                cleaned.contains("SocketTimeoutException", ignoreCase = true)
            ) {
                return "Request timed out. Please check your internet connection."
            }
            if (cleaned.contains("Unable to resolve host", ignoreCase = true) ||
                cleaned.contains("ConnectException", ignoreCase = true) ||
                cleaned.contains("No route to host", ignoreCase = true)
            ) {
                return "Unable to reach database server. Please check your network connection."
            }

            // 6. Return sanitized first line
            val firstLine = cleaned.lines().firstOrNull { it.isNotBlank() } ?: "Operation failed."
            return firstLine.take(150).trim()
        }
    }

    fun setDateRange(days: Int) {
        _currentRangeDays.value = days
        loadDashboard()
    }

    fun setChartRange(days: Int) {
        _currentChartDays.value = days
        loadDashboard()
    }

    fun loadDashboard() {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.getDashboardStats(_currentRangeDays.value).onSuccess {
                _dashboardStats.value = it
            }.onFailure {
                _messageEvent.emit(sanitizeErrorMessage(it))
            }

            adminRepository.getUserGrowthPoints(_currentChartDays.value).onSuccess {
                _growthChartPoints.value = it
            }

            adminRepository.getFeedbackCategoryStats().onSuccess {
                _feedbackCategoryStats.value = it
            }

            adminRepository.getUnreadNotificationCount().onSuccess {
                _unreadNotifCount.value = it
            }
            _isLoading.value = false
        }
    }

    fun loadUsers(searchQuery: String? = null, filter: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.getUsers(searchQuery, filter)
                .onSuccess { _usersList.value = it }
                .onFailure { _messageEvent.emit("Failed to load users: ${sanitizeErrorMessage(it)}") }
            _isLoading.value = false
        }
    }

    fun loadUserDetails(userId: String) {
        viewModelScope.launch {
            _isLoading.value = true
            _selectedUser.value = null
            _selectedUserMedicines.value = emptyList()
            _selectedUserMedicinesCount.value = 0
            _selectedUserFeedback.value = emptyList()
            _selectedUserFeedbackCount.value = 0
            _userActivityTimeline.value = emptyList()
            _userTimelineError.value = null

            adminRepository.getUserDetails(userId).onSuccess {
                _selectedUser.value = it
            }.onFailure {
                _messageEvent.emit(sanitizeErrorMessage(it))
            }

            adminRepository.getUserMedicinesCount(userId).onSuccess {
                _selectedUserMedicinesCount.value = it
            }

            adminRepository.getUserMedicines(userId).onSuccess {
                _selectedUserMedicines.value = it
            }.onFailure {
                _selectedUserMedicines.value = emptyList()
            }

            adminRepository.getUserFeedbackCount(userId).onSuccess {
                _selectedUserFeedbackCount.value = it
            }

            adminRepository.getUserFeedback(userId).onSuccess {
                _selectedUserFeedback.value = it
            }.onFailure {
                _selectedUserFeedback.value = emptyList()
            }

            adminRepository.getUserActivityTimeline(userId).onSuccess {
                _userActivityTimeline.value = it
                _userTimelineError.value = null
            }.onFailure {
                val sanitized = sanitizeErrorMessage(it)
                _userTimelineError.value = sanitized
                _userActivityTimeline.value = emptyList()
            }
            _isLoading.value = false
        }
    }

    fun updateUserRole(userId: String, newRole: String, isSuspended: Boolean) {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.updateUserRole(userId, newRole, isSuspended)
                .onSuccess {
                    _messageEvent.emit("User updated successfully")
                    loadUserDetails(userId)
                    loadUsers()
                    loadDashboard()
                }
                .onFailure {
                    _messageEvent.emit("Update failed: ${sanitizeErrorMessage(it)}")
                }
            _isLoading.value = false
        }
    }

    fun deleteUserAccount(userId: String, reason: String = "Deleted by administrator", onComplete: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.deleteUserAccount(userId, reason)
                .onSuccess {
                    _usersList.value = _usersList.value.filter { it.id != userId }
                    _messageEvent.emit("User account deleted successfully")
                    loadDashboard()
                    onComplete?.invoke(true)
                }
                .onFailure {
                    _messageEvent.emit("Failed to delete user account: ${sanitizeErrorMessage(it)}")
                    onComplete?.invoke(false)
                }
            _isLoading.value = false
        }
    }

    fun loadFeedback(category: String? = null, status: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            _feedbackError.value = null
            adminRepository.getFeedbackList(category, status)
                .onSuccess {
                    _feedbackList.value = it
                    _feedbackError.value = null
                }
                .onFailure {
                    val sanitized = sanitizeErrorMessage(it)
                    _feedbackError.value = sanitized
                    _feedbackList.value = emptyList()
                    _messageEvent.emit("Feedback error: $sanitized")
                }
            _isLoading.value = false
        }
    }

    fun updateFeedbackStatus(feedbackId: String, newStatus: String, notes: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.updateFeedbackStatus(feedbackId, newStatus, notes)
                .onSuccess {
                    _messageEvent.emit("Feedback status updated to $newStatus")
                    loadFeedback()
                    loadDashboard()
                }
                .onFailure {
                    _messageEvent.emit("Update failed: ${sanitizeErrorMessage(it)}")
                }
            _isLoading.value = false
        }
    }

    fun sendBroadcast(title: String, message: String, category: String, targetAudience: String, scheduledAt: String? = null, expiresAt: String? = null, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.sendBroadcastNotification(title, message, category, targetAudience, scheduledAt, expiresAt)
                .onSuccess {
                    _messageEvent.emit("Notification broadcast successfully")
                    loadNotifications()
                    onComplete(true)
                }
                .onFailure {
                    _messageEvent.emit("Broadcast failed: ${sanitizeErrorMessage(it)}")
                    onComplete(false)
                }
            _isLoading.value = false
        }
    }

    fun loadNotifications(filter: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.getBroadcastNotifications(filter)
                .onSuccess { _notificationsList.value = it }
                .onFailure { _messageEvent.emit("Failed to load notifications: ${sanitizeErrorMessage(it)}") }
            refreshUnreadBadge()
            _isLoading.value = false
        }
    }

    fun refreshUnreadBadge() {
        viewModelScope.launch {
            adminRepository.getUnreadNotificationCount().onSuccess {
                _unreadNotifCount.value = it
            }
        }
    }

    fun markNotificationAsRead(notificationId: String) {
        viewModelScope.launch {
            adminRepository.markNotificationAsRead(notificationId).onSuccess {
                refreshUnreadBadge()
                // Update local list state
                _notificationsList.value = _notificationsList.value.map {
                    if (it.id == notificationId) it.copy(isRead = true) else it
                }
            }
        }
    }

    fun deleteBroadcastNotification(notificationId: String, onComplete: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            adminRepository.deleteBroadcastNotification(notificationId)
                .onSuccess {
                    _notificationsList.value = _notificationsList.value.filter { it.id != notificationId }
                    _messageEvent.emit("Broadcast notification deleted")
                    refreshUnreadBadge()
                    onComplete?.invoke(true)
                }
                .onFailure {
                    _messageEvent.emit("Failed to delete notification: ${sanitizeErrorMessage(it)}")
                    onComplete?.invoke(false)
                }
            _isLoading.value = false
        }
    }

    fun loadReports(filterUserId: String? = null) {
        viewModelScope.launch {
            _isLoading.value = true
            _reportsError.value = null
            var capturedError: String? = null

            adminRepository.getRecentLoginActivity(50, filterUserId).onSuccess {
                _loginActivityReport.value = it
            }.onFailure {
                capturedError = sanitizeErrorMessage(it)
            }

            adminRepository.getAdminAuditLogs(50, filterUserId).onSuccess {
                _adminAuditLogs.value = it
            }.onFailure {
                if (capturedError == null) {
                    capturedError = sanitizeErrorMessage(it)
                }
            }

            _reportsError.value = capturedError
            if (capturedError != null) {
                _messageEvent.emit("Reports error: $capturedError")
            }

            loadSystemHealth()
            _isLoading.value = false
        }
    }

    fun loadSystemHealth() {
        viewModelScope.launch {
            adminRepository.checkSystemHealth().onSuccess {
                _systemHealth.value = it
            }
        }
    }

    fun loadAdminDocuments(searchQuery: String? = null, filterUserId: String? = null) {
        viewModelScope.launch {
            _documentsLoading.value = true
            _documentsError.value = null
            adminRepository.getAdminDocuments(searchQuery, filterUserId).onSuccess {
                _adminDocuments.value = it
            }.onFailure {
                val err = sanitizeErrorMessage(it)
                _documentsError.value = err
                _messageEvent.emit("Prescriptions error: $err")
            }
            _documentsLoading.value = false
        }
    }

    suspend fun getAdminSignedPrescriptionUrl(objectPath: String, targetUserId: String, reason: String): Result<String> {
        return adminRepository.getAdminSignedPrescriptionUrl(objectPath, targetUserId, reason)
    }

    fun loadAdminChatUsers() {
        viewModelScope.launch {
            _chatUsersLoading.value = true
            _chatUsersError.value = null
            adminRepository.getAdminChatUsers().onSuccess {
                _adminChatUsers.value = it
            }.onFailure {
                val err = sanitizeErrorMessage(it)
                _chatUsersError.value = err
                _messageEvent.emit("Chat threads error: $err")
            }
            _chatUsersLoading.value = false
        }
    }

    fun loadAdminChatMessages(targetUserId: String, reason: String) {
        viewModelScope.launch {
            _chatMessagesLoading.value = true
            _chatMessagesError.value = null
            // Log access attempt with reason
            adminRepository.logAdminContentAccess(
                targetUserId = targetUserId,
                contentType = "CHAT_VIEW",
                resourceId = targetUserId,
                reason = reason,
                outcome = "SUCCESS"
            )
            adminRepository.getAdminChatMessages(targetUserId).onSuccess {
                _adminChatMessages.value = it
            }.onFailure {
                val err = sanitizeErrorMessage(it)
                _chatMessagesError.value = err
                _messageEvent.emit("Chat messages error: $err")
            }
            _chatMessagesLoading.value = false
        }
    }
}
