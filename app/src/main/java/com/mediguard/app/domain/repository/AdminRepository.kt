package com.mediguard.app.domain.repository

import com.mediguard.app.data.remote.dto.AdminAuditLogDto
import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.data.remote.dto.LoginActivityDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.data.remote.dto.MedicineDto
import com.mediguard.app.domain.model.AdminDashboardStats
import com.mediguard.app.domain.model.ChartPoint
import com.mediguard.app.domain.model.FeedbackCategoryStat

interface AdminRepository {
    suspend fun getDashboardStats(rangeDays: Int = 30): Result<AdminDashboardStats>
    suspend fun getUserGrowthPoints(days: Int = 10): Result<List<ChartPoint>>
    suspend fun getFeedbackCategoryStats(): Result<List<FeedbackCategoryStat>>
    suspend fun getUsers(searchQuery: String? = null, filter: String? = null): Result<List<ProfileDto>>
    suspend fun getUserDetails(userId: String): Result<ProfileDto>
    suspend fun getUserMedicinesCount(userId: String): Result<Int>
    suspend fun getUserMedicines(userId: String): Result<List<MedicineDto>>
    suspend fun getUserFeedbackCount(userId: String): Result<Int>
    suspend fun getUserFeedback(userId: String): Result<List<FeedbackDto>>
    suspend fun getUserActivityTimeline(userId: String): Result<List<LoginActivityDto>>
    suspend fun updateUserRole(userId: String, newRole: String, isSuspended: Boolean): Result<Unit>
    suspend fun getFeedbackList(category: String? = null, status: String? = null): Result<List<FeedbackDto>>
    suspend fun updateFeedbackStatus(feedbackId: String, newStatus: String, notes: String? = null): Result<Unit>
    suspend fun sendBroadcastNotification(title: String, message: String, category: String, targetAudience: String, scheduledAt: String? = null, expiresAt: String? = null): Result<String>
    suspend fun getBroadcastNotifications(audienceFilter: String? = null): Result<List<BroadcastNotificationDto>>
    suspend fun getUnreadNotificationCount(): Result<Long>
    suspend fun markNotificationAsRead(notificationId: String): Result<Unit>
    suspend fun deleteBroadcastNotification(notificationId: String): Result<Unit>
    suspend fun getRecentLoginActivity(limit: Int = 50, filterUserId: String? = null): Result<List<LoginActivityDto>>
    suspend fun getAdminAuditLogs(limit: Int = 50, filterUserId: String? = null): Result<List<AdminAuditLogDto>>
    suspend fun checkSystemHealth(): Result<Map<String, String>>
    suspend fun getAdminDocuments(searchQuery: String? = null, filterUserId: String? = null): Result<List<com.mediguard.app.data.remote.dto.DocumentDto>>
    suspend fun getAdminSignedPrescriptionUrl(objectPath: String, targetUserId: String, reason: String): Result<String>
    suspend fun getAdminChatUsers(): Result<List<com.mediguard.app.data.remote.dto.AdminChatUserSummary>>
    suspend fun getAdminChatMessages(targetUserId: String, limit: Int = 100): Result<List<com.mediguard.app.data.remote.dto.MessageDto>>
    suspend fun logAdminContentAccess(targetUserId: String, contentType: String, resourceId: String, reason: String, outcome: String = "SUCCESS"): Result<String>
    suspend fun deleteUserAccount(userId: String, reason: String = "Deleted by administrator"): Result<Unit>
}
