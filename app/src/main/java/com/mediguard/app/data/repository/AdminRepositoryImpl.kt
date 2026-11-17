package com.mediguard.app.data.repository

import android.content.Context
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.AdminAuditLogDto
import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.data.remote.dto.LoginActivityDto
import com.mediguard.app.data.remote.dto.NotificationReadDto
import com.mediguard.app.data.remote.dto.MedicineDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.domain.model.AdminDashboardStats
import com.mediguard.app.domain.model.ChartPoint
import com.mediguard.app.domain.model.FeedbackCategoryStat
import com.mediguard.app.domain.repository.AdminRepository
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.storage.storage
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class AdminRepositoryImpl(private val context: Context) : AdminRepository {

    override suspend fun getDashboardStats(rangeDays: Int): Result<AdminDashboardStats> = withContext(Dispatchers.IO) {
        try {
            val profiles = SupabaseService.client.postgrest["profiles"]
                .select()
                .decodeList<ProfileDto>()

            val totalUsers = profiles.size
            val suspendedUsers = profiles.count { it.isSuspended == true }
            val activeUsers = totalUsers - suspendedUsers
            val activeRate = if (totalUsers > 0) (activeUsers * 100 / totalUsers) else 0

            // Real user growth calculation within range
            val now = Instant.now()
            val rangeThreshold = now.minusSeconds(rangeDays.toLong() * 86400L)
            val newUsersInRange = profiles.count {
                val created = it.createdAt?.let { ts ->
                    try { Instant.parse(ts) } catch (_: Exception) { null }
                }
                created != null && created.isAfter(rangeThreshold)
            }
            val growthSign = if (newUsersInRange >= 0) "+" else ""
            val userGrowthPercent = "$growthSign$newUsersInRange new"

            // Graceful feedback count handling (doesn't fail if feedback table is pending migration)
            var totalFeedback = 0
            var feedbackGrowth = "0 new"
            try {
                val feedback = SupabaseService.client.postgrest["feedback"]
                    .select()
                    .decodeList<FeedbackDto>()
                totalFeedback = feedback.size
                val newFeedbackInRange = feedback.count {
                    val created = it.createdAt?.let { ts ->
                        try { Instant.parse(ts) } catch (_: Exception) { null }
                    }
                    created != null && created.isAfter(rangeThreshold)
                }
                feedbackGrowth = "+$newFeedbackInRange new"
            } catch (_: Exception) {
                // Table might not exist yet or lack permissions; keep stats intact
            }

            val suspendedPercent = if (totalUsers > 0) "${(suspendedUsers * 100 / totalUsers)}% suspended" else "0%"

            Result.success(
                AdminDashboardStats(
                    totalUsers = totalUsers,
                    activeUsers = activeUsers,
                    suspendedUsers = suspendedUsers,
                    totalFeedback = totalFeedback,
                    userGrowthPercent = userGrowthPercent,
                    activeRatePercent = "$activeRate% active",
                    suspendedPercent = suspendedPercent,
                    feedbackGrowthPercent = feedbackGrowth
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUserGrowthPoints(days: Int): Result<List<ChartPoint>> = withContext(Dispatchers.IO) {
        try {
            val profiles = SupabaseService.client.postgrest["profiles"]
                .select()
                .decodeList<ProfileDto>()

            val zone = ZoneId.systemDefault()
            val formatter = DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())
            val now = java.time.LocalDate.now(zone)

            val points = mutableListOf<ChartPoint>()
            for (i in (days - 1) downTo 0 step 2) {
                val targetDate = now.minusDays(i.toLong())
                val label = targetDate.format(formatter)

                val countUntilDate = profiles.count { profile ->
                    val created = profile.createdAt?.let {
                        try { Instant.parse(it).atZone(zone).toLocalDate() } catch (_: Exception) { null }
                    }
                    created != null && !created.isAfter(targetDate)
                }
                points.add(ChartPoint(label, countUntilDate.toFloat().coerceAtLeast(1f)))
            }

            if (points.isEmpty()) {
                points.add(ChartPoint("Today", profiles.size.toFloat()))
            }

            Result.success(points)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getFeedbackCategoryStats(): Result<List<FeedbackCategoryStat>> = withContext(Dispatchers.IO) {
        try {
            val feedback = SupabaseService.client.postgrest["feedback"]
                .select()
                .decodeList<FeedbackDto>()

            val total = feedback.size.coerceAtLeast(1)
            val bugCount = feedback.count { it.category.contains("BUG", ignoreCase = true) }
            val featCount = feedback.count { it.category.contains("FEATURE", ignoreCase = true) }
            val uxCount = feedback.count { it.category.contains("USABILITY", ignoreCase = true) || it.category.contains("UI", ignoreCase = true) }
            val genCount = feedback.count { it.category.contains("GENERAL", ignoreCase = true) }
            val otherCount = (total - (bugCount + featCount + uxCount + genCount)).coerceAtLeast(0)

            val list = listOf(
                FeedbackCategoryStat("Bug Report", bugCount, (bugCount * 100 / total), "#EF4444"),
                FeedbackCategoryStat("Feature Request", featCount, (featCount * 100 / total), "#F59E0B"),
                FeedbackCategoryStat("UI/UX", uxCount, (uxCount * 100 / total), "#3B82F6"),
                FeedbackCategoryStat("General", genCount, (genCount * 100 / total), "#10B981"),
                FeedbackCategoryStat("Other", otherCount, (otherCount * 100 / total), "#8B5CF6")
            )
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUsers(searchQuery: String?, filter: String?): Result<List<ProfileDto>> = withContext(Dispatchers.IO) {
        try {
            val profiles = SupabaseService.client.postgrest["profiles"]
                .select {
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<ProfileDto>()

            var filtered = profiles
            if (!filter.isNullOrBlank()) {
                filtered = when (filter.uppercase(Locale.ROOT)) {
                    "PATIENTS" -> filtered.filter { it.role != "ADMIN" }
                    "ADMINS" -> filtered.filter { it.role == "ADMIN" }
                    "SUSPENDED" -> filtered.filter { it.isSuspended == true }
                    else -> filtered
                }
            }

            if (!searchQuery.isNullOrBlank()) {
                val q = searchQuery.trim()
                filtered = filtered.filter {
                    (it.fullName?.contains(q, ignoreCase = true) == true) ||
                    (it.displayName?.contains(q, ignoreCase = true) == true) ||
                    (it.email?.contains(q, ignoreCase = true) == true) ||
                    (it.phone?.contains(q, ignoreCase = true) == true)
                }
            }

            Result.success(filtered)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUserDetails(userId: String): Result<ProfileDto> = withContext(Dispatchers.IO) {
        try {
            val profile = SupabaseService.client.postgrest["profiles"]
                .select { filter { eq("id", userId) } }
                .decodeSingle<ProfileDto>()
            Result.success(profile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUserMedicinesCount(userId: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val count = SupabaseService.client.postgrest["medicines"]
                .select { filter { eq("user_id", userId) } }
                .decodeList<com.mediguard.app.data.remote.dto.MedicineDto>()
                .size
            Result.success(count)
        } catch (e: Exception) {
            Result.success(0)
        }
    }

    override suspend fun getUserMedicines(userId: String): Result<List<MedicineDto>> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseService.client.postgrest["medicines"]
                .select {
                    filter { eq("user_id", userId) }
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<MedicineDto>()
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUserFeedbackCount(userId: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val count = SupabaseService.client.postgrest["feedback"]
                .select { filter { eq("user_id", userId) } }
                .decodeList<FeedbackDto>()
                .size
            Result.success(count)
        } catch (e: Exception) {
            Result.success(0)
        }
    }

    override suspend fun getUserFeedback(userId: String): Result<List<FeedbackDto>> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseService.client.postgrest["feedback"]
                .select {
                    filter { eq("user_id", userId) }
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<FeedbackDto>()
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUserActivityTimeline(userId: String): Result<List<LoginActivityDto>> = withContext(Dispatchers.IO) {
        try {
            val userActivityList = try {
                SupabaseService.client.postgrest["user_activity_logs"]
                    .select {
                        filter { eq("user_id", userId) }
                        order("created_at", Order.DESCENDING)
                        limit(50)
                    }
                    .decodeList<com.mediguard.app.util.UserActivityRecord>()
            } catch (_: Exception) {
                emptyList()
            }

            val loginList = try {
                SupabaseService.client.postgrest["login_activity"]
                    .select {
                        filter { eq("user_id", userId) }
                        order("created_at", Order.DESCENDING)
                        limit(50)
                    }
                    .decodeList<LoginActivityDto>()
            } catch (_: Exception) {
                emptyList()
            }

            val convertedLogs = userActivityList.map { act ->
                LoginActivityDto(
                    id = act.id,
                    sessionId = "",
                    userId = act.userId,
                    eventType = act.eventType,
                    platform = act.title,
                    deviceInfo = act.details,
                    city = null,
                    sessionStatus = "COMPLETED",
                    createdAt = act.createdAt
                )
            }

            val combined = (convertedLogs + loginList)
                .distinctBy { "${it.eventType}_${it.createdAt?.take(16)}" }
                .sortedByDescending { it.createdAt.orEmpty() }
                .take(50)
            Result.success(combined)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateUserRole(userId: String, newRole: String, isSuspended: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val params = buildJsonObject {
                put("target_user_id", userId)
                put("new_role", newRole)
                put("new_is_suspended", isSuspended)
            }
            SupabaseService.client.postgrest.rpc("set_mediguard_user_role", params)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getFeedbackList(category: String?, status: String?): Result<List<FeedbackDto>> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseService.client.postgrest["feedback"]
                .select {
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<FeedbackDto>()

            var filtered = list
            if (!category.isNullOrBlank() && category != "All Categories") {
                filtered = filtered.filter { it.category.contains(category, ignoreCase = true) }
            }
            if (!status.isNullOrBlank() && status != "ALL") {
                filtered = filtered.filter { it.status.equals(status, ignoreCase = true) }
            }
            Result.success(filtered)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateFeedbackStatus(feedbackId: String, newStatus: String, notes: String?): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val params = buildJsonObject {
                put("p_feedback_id", feedbackId)
                put("p_new_status", newStatus)
                notes?.let { put("p_admin_notes", it) }
            }
            SupabaseService.client.postgrest.rpc("update_feedback_status_with_audit", params)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun sendBroadcastNotification(
        title: String,
        message: String,
        category: String,
        targetAudience: String,
        scheduledAt: String?,
        expiresAt: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            // Strategy 1: Attempt secure RPC send_broadcast_notification
            try {
                val params = buildJsonObject {
                    put("p_title", title)
                    put("p_message", message)
                    put("p_category", category)
                    put("p_target_audience", targetAudience)
                    scheduledAt?.let { put("p_scheduled_at", it) }
                    expiresAt?.let { put("p_expires_at", it) }
                }
                val notifId = SupabaseService.client.postgrest.rpc("send_broadcast_notification", params).decodeAs<String>()
                return@withContext Result.success(notifId)
            } catch (rpcErr: Exception) {
                android.util.Log.w("AdminRepository", "RPC send broadcast fallback: ${rpcErr.message?.take(80)}")
            }

            // Strategy 2: Direct PostgREST insert fallback for individual user targets
            val currentAdminId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
            val generatedId = java.util.UUID.randomUUID().toString()
            val payload = buildJsonObject {
                put("id", generatedId)
                put("title", title)
                put("message", message)
                put("category", category)
                put("target_audience", targetAudience)
                put("status", "SENT")
                scheduledAt?.let { put("scheduled_at", it) }
                expiresAt?.let { put("expires_at", it) }
                currentAdminId?.let { put("created_by", it) }
            }
            SupabaseService.client.postgrest["broadcast_notifications"].insert(payload)
            Result.success(generatedId)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getBroadcastNotifications(audienceFilter: String?): Result<List<BroadcastNotificationDto>> = withContext(Dispatchers.IO) {
        try {
            val notifications = SupabaseService.client.postgrest["broadcast_notifications"]
                .select {
                    filter {
                        neq("status", "DELETED")
                    }
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<BroadcastNotificationDto>()

            val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
            val readIds = if (!currentUserId.isNullOrBlank()) {
                try {
                    SupabaseService.client.postgrest["notification_reads"]
                        .select { filter { eq("user_id", currentUserId) } }
                        .decodeList<NotificationReadDto>()
                        .map { it.notificationId }
                        .toSet()
                } catch (_: Exception) {
                    emptySet()
                }
            } else emptySet()

            notifications.forEach { notif ->
                notif.isRead = readIds.contains(notif.id)
            }

            // Check if current user is admin
            val isUserAdmin = if (!currentUserId.isNullOrBlank()) {
                try {
                    val profile = SupabaseService.client.postgrest["profiles"]
                        .select { filter { eq("id", currentUserId) } }
                        .decodeSingleOrNull<ProfileDto>()
                    profile?.role.equals("ADMIN", ignoreCase = true)
                } catch (_: Exception) {
                    false
                }
            } else false

            var filtered = notifications
            // Regular patients should only see broadcasts addressed to ALL, PATIENTS, or specifically to them
            if (!isUserAdmin && !currentUserId.isNullOrBlank()) {
                filtered = filtered.filter { notif ->
                    val aud = notif.targetAudience.trim()
                    aud.equals("ALL", ignoreCase = true) ||
                    aud.equals("PATIENTS", ignoreCase = true) ||
                    aud == currentUserId ||
                    aud.equals("USER:$currentUserId", ignoreCase = true)
                }
            }

            if (!audienceFilter.isNullOrBlank() && audienceFilter != "All") {
                filtered = filtered.filter { it.category.equals(audienceFilter, ignoreCase = true) }
            }
            Result.success(filtered)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUnreadNotificationCount(): Result<Long> = withContext(Dispatchers.IO) {
        try {
            val count = SupabaseService.client.postgrest.rpc("get_unread_notification_count").decodeAs<Long>()
            Result.success(count)
        } catch (e: Exception) {
            Result.success(0L)
        }
    }

    override suspend fun markNotificationAsRead(notificationId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val params = buildJsonObject {
                put("p_notification_id", notificationId)
            }
            SupabaseService.client.postgrest.rpc("mark_notification_as_read", params)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteBroadcastNotification(notificationId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Strategy 1: Call secure RPC delete_broadcast_notification
            try {
                val params = buildJsonObject {
                    put("p_notification_id", notificationId)
                }
                SupabaseService.client.postgrest.rpc("delete_broadcast_notification", params)
                return@withContext Result.success(Unit)
            } catch (rpcErr: Exception) {
                android.util.Log.w("AdminRepository", "RPC delete fallback: ${rpcErr.message?.take(80)}")
            }

            // Strategy 2: Direct PostgREST delete
            try {
                SupabaseService.client.postgrest["broadcast_notifications"].delete {
                    filter {
                        eq("id", notificationId)
                    }
                }
                return@withContext Result.success(Unit)
            } catch (directErr: Exception) {
                android.util.Log.w("AdminRepository", "Direct delete fallback: ${directErr.message?.take(80)}")
            }

            // Strategy 3: Soft delete fallback setting status to 'DELETED'
            val payload = buildJsonObject {
                put("status", "DELETED")
            }
            SupabaseService.client.postgrest["broadcast_notifications"].update(payload) {
                filter {
                    eq("id", notificationId)
                }
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getRecentLoginActivity(limit: Int, filterUserId: String?): Result<List<LoginActivityDto>> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseService.client.postgrest["login_activity"]
                .select {
                    if (!filterUserId.isNullOrBlank()) {
                        filter { eq("user_id", filterUserId) }
                    }
                    order("created_at", Order.DESCENDING)
                    limit(limit.toLong())
                }
                .decodeList<LoginActivityDto>()

            val userIds = list.map { it.userId }.distinct()
            val profilesMap = if (userIds.isNotEmpty()) {
                try {
                    SupabaseService.client.postgrest["profiles"]
                        .select { filter { isIn("id", userIds) } }
                        .decodeList<ProfileDto>()
                        .associateBy { it.id }
                } catch (_: Exception) {
                    emptyMap()
                }
            } else emptyMap()

            val enriched = list.map { item ->
                val profile = profilesMap[item.userId]
                if (profile != null) {
                    item.copy(userEmail = profile.email, userName = profile.fullName ?: profile.displayName)
                } else item
            }
            Result.success(enriched)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getAdminAuditLogs(limit: Int, filterUserId: String?): Result<List<AdminAuditLogDto>> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseService.client.postgrest["admin_audit_logs"]
                .select {
                    if (!filterUserId.isNullOrBlank()) {
                        filter {
                            or {
                                eq("target_user_id", filterUserId)
                                eq("admin_id", filterUserId)
                            }
                        }
                    }
                    order("created_at", Order.DESCENDING)
                    limit(limit.toLong())
                }
                .decodeList<AdminAuditLogDto>()

            val allUserIds = (list.mapNotNull { it.adminId } + list.mapNotNull { it.targetUserId }).distinct()
            val profilesMap = if (allUserIds.isNotEmpty()) {
                try {
                    SupabaseService.client.postgrest["profiles"]
                        .select { filter { isIn("id", allUserIds) } }
                        .decodeList<ProfileDto>()
                        .associateBy { it.id }
                } catch (_: Exception) {
                    emptyMap()
                }
            } else emptyMap()

            val enriched = list.map { item ->
                val adminEmail = profilesMap[item.adminId]?.email
                val targetEmail = profilesMap[item.targetUserId]?.email
                item.copy(adminEmail = adminEmail, targetEmail = targetEmail)
            }
            Result.success(enriched)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun checkSystemHealth(): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        val health = mutableMapOf<String, String>()

        // 1. PostgreSQL / PostgREST connectivity ping
        try {
            SupabaseService.client.postgrest["profiles"].select { limit(1) }
            health["postgres"] = "Operational"
        } catch (e: Exception) {
            val msg = e.message ?: "Failed"
            health["postgres"] = if (msg.contains("schema cache", ignoreCase = true)) "Schema Stale" else "Unreachable"
        }

        // 2. Supabase GoTrue Auth session ping
        try {
            val session = SupabaseService.client.auth.currentSessionOrNull()
            if (session != null) {
                health["gotrue"] = "Active"
            } else {
                health["gotrue"] = "No Session"
            }
        } catch (_: Exception) {
            health["gotrue"] = "Unreachable"
        }

        // 3. Broadcast Notification Service table ping
        try {
            SupabaseService.client.postgrest["broadcast_notifications"].select { limit(1) }
            health["broadcast"] = "Operational"
        } catch (e: Exception) {
            val msg = e.message ?: ""
            health["broadcast"] = if (msg.contains("schema cache", ignoreCase = true) || msg.contains("does not exist", ignoreCase = true)) {
                "Pending Migration"
            } else {
                "Unreachable"
            }
        }

        // 4. Session Pipeline (login_activity) ping
        try {
            SupabaseService.client.postgrest["login_activity"].select { limit(1) }
            health["sessions"] = "Operational"
        } catch (e: Exception) {
            val msg = e.message ?: ""
            health["sessions"] = if (msg.contains("schema cache", ignoreCase = true) || msg.contains("does not exist", ignoreCase = true)) {
                "Pending Migration"
            } else {
                "Unreachable"
            }
        }

        Result.success(health)
    }

    override suspend fun getAdminDocuments(
        searchQuery: String?,
        filterUserId: String?
    ): Result<List<com.mediguard.app.data.remote.dto.DocumentDto>> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseService.client.postgrest["documents"]
                .select {
                    if (!filterUserId.isNullOrBlank()) {
                        filter { eq("user_id", filterUserId) }
                    }
                    order("created_at", Order.DESCENDING)
                }
                .decodeList<com.mediguard.app.data.remote.dto.DocumentDto>()

            var filtered = list
            if (!searchQuery.isNullOrBlank()) {
                val q = searchQuery.trim().lowercase(Locale.ROOT)
                filtered = filtered.filter {
                    it.fileName.lowercase(Locale.ROOT).contains(q) ||
                    it.userId.lowercase(Locale.ROOT).contains(q)
                }
            }
            Result.success(filtered)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getAdminSignedPrescriptionUrl(
        objectPath: String,
        targetUserId: String,
        reason: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanPath = objectPath.trim().removePrefix("/").removePrefix("prescriptions/").removePrefix("/")
        try {
            if (reason.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("A legitimate clinical review reason is required."))
            }

            // 1. Mandatory server-side authorization and audit logging
            val auditResult = logAdminContentAccess(
                targetUserId = targetUserId,
                contentType = "PRESCRIPTION_VIEW",
                resourceId = cleanPath,
                reason = reason,
                outcome = "SUCCESS"
            )

            // Mandatory Fail-Closed Security: Stop immediately if the required audit operation fails.
            // An administrator is NEVER permitted to access patient prescriptions without a durable audit record.
            if (auditResult.isFailure) {
                val auditEx = auditResult.exceptionOrNull()
                return@withContext Result.failure(
                    SecurityException(
                        "Access Denied: Mandatory clinical access audit failed to record. " +
                            (auditEx?.message ?: "Audit operation failed.")
                    )
                )
            }

            // 2. Short-lived signed URL generation (10 minutes)
            val signedUrl = SupabaseService.client.storage["prescriptions"]
                .createSignedUrl(cleanPath, expiresIn = 10.minutes)

            Result.success(signedUrl)
        } catch (e: Exception) {
            val isNotFound = e.message?.contains("not_found", ignoreCase = true) == true ||
                e.message?.contains("Object not found", ignoreCase = true) == true ||
                e.message?.contains("NoSuchKey", ignoreCase = true) == true ||
                e.message?.contains("404", ignoreCase = true) == true

            val outcome = if (isNotFound) "FILE_NOT_FOUND" else "DENIED: ${e.message?.take(100)}"

            // Audit access failure
            try {
                logAdminContentAccess(
                    targetUserId = targetUserId,
                    contentType = "PRESCRIPTION_VIEW",
                    resourceId = cleanPath,
                    reason = reason,
                    outcome = outcome
                )
            } catch (_: Exception) {}

            if (isNotFound) {
                Result.failure(java.io.FileNotFoundException("Prescription image file not found in storage ($cleanPath)"))
            } else {
                Result.failure(e)
            }
        }
    }

    override suspend fun getAdminChatUsers(): Result<List<com.mediguard.app.data.remote.dto.AdminChatUserSummary>> = withContext(Dispatchers.IO) {
        try {
            // 1. Try dedicated high-performance aggregation RPC
            var summaries: List<com.mediguard.app.data.remote.dto.AdminChatUserSummary> = try {
                SupabaseService.client.postgrest.rpc("get_admin_chat_users")
                    .decodeList<com.mediguard.app.data.remote.dto.AdminChatUserSummary>()
            } catch (_: Exception) {
                // Fallback: group from messages table directly
                val allMsgs = SupabaseService.client.postgrest["messages"]
                    .select {
                        order("created_at", Order.DESCENDING)
                        limit(500)
                    }
                    .decodeList<com.mediguard.app.data.remote.dto.MessageDto>()

                allMsgs.groupBy { it.userId }.mapNotNull { (uid, msgs) ->
                    // Exclude empty threads or threads where user hasn't sent any messages
                    if (msgs.none { it.isFromUser }) return@mapNotNull null
                    val latest = msgs.firstOrNull()
                    com.mediguard.app.data.remote.dto.AdminChatUserSummary(
                        userId = uid,
                        messageCount = msgs.size.toLong(),
                        lastMessageAt = latest?.createdAt,
                        lastMessagePreview = latest?.content?.take(120)
                    )
                }
            }

            // 2. Enrich summaries with user profile names and emails
            val profiles = try {
                SupabaseService.client.postgrest["profiles"]
                    .select()
                    .decodeList<com.mediguard.app.data.remote.dto.ProfileDto>()
                    .associateBy { it.id }
            } catch (_: Exception) {
                emptyMap()
            }

            // Filter out administrator accounts from patient talk viewer
            val patientSummaries = summaries.filter { summary ->
                val prof = profiles[summary.userId]
                prof?.role != "ADMIN"
            }

            patientSummaries.forEach { summary ->
                val prof = profiles[summary.userId]
                summary.userDisplayName = prof?.fullName ?: prof?.displayName ?: "Patient (${summary.userId.take(8)})"
                summary.userEmail = prof?.email
            }

            Result.success(patientSummaries)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getAdminChatMessages(
        targetUserId: String,
        limit: Int
    ): Result<List<com.mediguard.app.data.remote.dto.MessageDto>> = withContext(Dispatchers.IO) {
        try {
            val list = SupabaseService.client.postgrest["messages"]
                .select {
                    filter { eq("user_id", targetUserId) }
                    order("created_at", Order.ASCENDING)
                    limit(limit.toLong())
                }
                .decodeList<com.mediguard.app.data.remote.dto.MessageDto>()
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun logAdminContentAccess(
        targetUserId: String,
        contentType: String,
        resourceId: String,
        reason: String,
        outcome: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val params = buildJsonObject {
                put("p_target_user_id", targetUserId)
                put("p_content_type", contentType)
                put("p_resource_id", resourceId)
                put("p_reason", reason)
                put("p_outcome", outcome)
            }
            val result = SupabaseService.client.postgrest.rpc("log_admin_content_access", params)
            val logId = result.data
            Result.success(logId)
        } catch (e: Exception) {
            // If Migration 12 has not yet been applied, catch gracefully
            Result.failure(e)
        }
    }

    override suspend fun deleteUserAccount(userId: String, reason: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Strategy 1: Call secure RPC admin_delete_user_account
            try {
                val params = buildJsonObject {
                    put("p_target_user_id", userId)
                    put("p_audit_reason", reason)
                }
                SupabaseService.client.postgrest.rpc("admin_delete_user_account", params)
                return@withContext Result.success(Unit)
            } catch (rpcErr: Exception) {
                android.util.Log.w("AdminRepository", "admin_delete_user_account RPC fallback: ${rpcErr.message?.take(80)}")
            }

            // Strategy 2: Direct PostgREST delete from profiles table
            try {
                SupabaseService.client.postgrest["profiles"].delete {
                    filter {
                        eq("id", userId)
                    }
                }
                val currentAdminId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
                if (!currentAdminId.isNullOrBlank()) {
                    try {
                        val auditPayload = buildJsonObject {
                            put("admin_id", currentAdminId)
                            put("action", "DELETE_USER_ACCOUNT")
                            put("target_user_id", userId)
                            put("details", buildJsonObject {
                                put("reason", reason)
                                put("deleted_at", java.time.Instant.now().toString())
                            })
                        }
                        SupabaseService.client.postgrest["admin_audit_logs"].insert(auditPayload)
                    } catch (_: Exception) {}
                }
                return@withContext Result.success(Unit)
            } catch (postgrestErr: Exception) {
                android.util.Log.w("AdminRepository", "Direct delete profiles fallback: ${postgrestErr.message?.take(80)}")
            }

            // Strategy 3: Soft-delete / suspend fallback if hard-delete is restricted
            val suspendParams = buildJsonObject {
                put("target_user_id", userId)
                put("new_role", "USER")
                put("new_is_suspended", true)
            }
            SupabaseService.client.postgrest.rpc("set_mediguard_user_role", suspendParams)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
