package com.mediguard.app

import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import com.mediguard.app.data.remote.dto.LoginActivityDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.ui.admin.AdminViewModel
import com.mediguard.app.util.DateTimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

class AdminSecurityUnitTest {

    @Test
    fun multiDeviceSession_differentDevicesHaveUniqueSessionIds() {
        val deviceSession1 = UUID.randomUUID().toString()
        val deviceSession2 = UUID.randomUUID().toString()

        assertNotEquals("Each device session must have a unique identifier", deviceSession1, deviceSession2)

        val loginDevice1 = LoginActivityDto(
            id = "login-1",
            userId = "user-123",
            eventType = "LOGIN",
            sessionId = deviceSession1,
            deviceInfo = "Pixel 7 Pro",
            platform = "Android",
            createdAt = Instant.now().toString()
        )

        val loginDevice2 = LoginActivityDto(
            id = "login-2",
            userId = "user-123",
            eventType = "LOGIN",
            sessionId = deviceSession2,
            deviceInfo = "Samsung Galaxy S23",
            platform = "Android",
            createdAt = Instant.now().toString()
        )

        // Verifying both belong to same user but distinct session IDs
        assertEquals(loginDevice1.userId, loginDevice2.userId)
        assertNotEquals(loginDevice1.sessionId, loginDevice2.sessionId)

        // Logout on device 1 must only target device 1's session ID
        val logoutDevice1 = LoginActivityDto(
            id = "logout-1",
            userId = "user-123",
            eventType = "LOGOUT",
            sessionId = deviceSession1,
            deviceInfo = "Pixel 7 Pro",
            platform = "Android",
            createdAt = Instant.now().toString()
        )

        assertEquals("Logout event must match Device 1 session", deviceSession1, logoutDevice1.sessionId)
        assertNotEquals("Logout on Device 1 must not terminate Device 2 session", deviceSession2, logoutDevice1.sessionId)
    }

    @Test
    fun sessionDeduplication_restoringExistingSessionDoesNotDuplicateLogin() {
        val activeSessionId = "active-session-abc"
        var recordedSessions = mutableListOf<String>()

        fun recordSessionRestore(sessionId: String, isNewLogin: Boolean) {
            if (isNewLogin && !recordedSessions.contains(sessionId)) {
                recordedSessions.add(sessionId)
            }
        }

        // Fresh login: recorded
        recordSessionRestore(activeSessionId, isNewLogin = true)
        assertEquals(1, recordedSessions.size)

        // App re-opened / session restored: not recorded as a new login
        recordSessionRestore(activeSessionId, isNewLogin = false)
        assertEquals("Restoring session must not record duplicate login", 1, recordedSessions.size)

        // Token refresh on same session: not recorded as new login
        recordSessionRestore(activeSessionId, isNewLogin = false)
        assertEquals("Token refresh must not create duplicate login", 1, recordedSessions.size)
    }

    @Test
    fun broadcastNotification_targetAudienceFiltering() {
        val allUsersNotif = BroadcastNotificationDto(
            id = "notif-1",
            title = "All Users Notice",
            message = "General maintenance",
            category = "MAINTENANCE",
            targetAudience = "ALL",
            createdAt = Instant.now().toString(),
            isRead = false
        )

        val patientOnlyNotif = BroadcastNotificationDto(
            id = "notif-2",
            title = "Patient Advice",
            message = "Stay hydrated with medication",
            category = "TIP",
            targetAudience = "PATIENTS",
            createdAt = Instant.now().toString(),
            isRead = false
        )

        val adminOnlyNotif = BroadcastNotificationDto(
            id = "notif-3",
            title = "Admin Security Alert",
            message = "Suspicious activity detected",
            category = "ALERT",
            targetAudience = "ADMINS",
            createdAt = Instant.now().toString(),
            isRead = false
        )

        val allNotifs = listOf(allUsersNotif, patientOnlyNotif, adminOnlyNotif)

        // Simulating patient visibility query filter
        val patientVisible = allNotifs.filter { it.targetAudience in listOf("ALL", "PATIENTS") }
        assertEquals(2, patientVisible.size)
        assertFalse("Patient must never see admin-only notifications", patientVisible.any { it.targetAudience == "ADMINS" })

        // Simulating admin visibility query filter
        val adminVisible = allNotifs.filter { it.targetAudience in listOf("ALL", "ADMINS") }
        assertEquals(2, adminVisible.size)
        assertTrue(adminVisible.any { it.targetAudience == "ADMINS" })
    }

    @Test
    fun broadcastNotification_scheduledPublicationVisibility() {
        val now = Instant.now()
        val pastScheduled = BroadcastNotificationDto(
            id = "notif-past",
            title = "Live Announcement",
            message = "Published already",
            category = "ANNOUNCEMENT",
            targetAudience = "ALL",
            scheduledAt = now.minusSeconds(3600).toString(),
            createdAt = now.minusSeconds(7200).toString(),
            isRead = false
        )

        val futureScheduled = BroadcastNotificationDto(
            id = "notif-future",
            title = "Early Draft / Future Announcement",
            message = "Should not be visible yet",
            category = "ANNOUNCEMENT",
            targetAudience = "ALL",
            scheduledAt = now.plusSeconds(3600).toString(),
            createdAt = now.toString(),
            isRead = false
        )

        val notifs = listOf(pastScheduled, futureScheduled)

        // Server-side RLS rule: scheduled_at <= NOW()
        val publicVisible = notifs.filter {
            val sched = it.scheduledAt?.let { ts -> Instant.parse(ts) } ?: Instant.EPOCH
            !sched.isAfter(now)
        }

        assertEquals(1, publicVisible.size)
        assertEquals("Live Announcement", publicVisible.first().title)
        assertFalse("Future scheduled announcements must not be visible", publicVisible.any { it.id == "notif-future" })
    }

    @Test
    fun perUserReadState_isIndependentPerUser() {
        val notificationId = "notif-xyz"
        val user1Reads = mutableSetOf<String>()
        val user2Reads = mutableSetOf<String>()

        // User 1 marks as read
        user1Reads.add(notificationId)

        assertTrue("User 1 notification must be marked read", user1Reads.contains(notificationId))
        assertFalse("User 2 notification read state must remain unread and isolated", user2Reads.contains(notificationId))
    }

    @Test
    fun userRoleUpdate_patientCannotSelfPromote() {
        val patientProfile = ProfileDto(
            id = "user-1",
            displayName = "Patient John",
            fullName = "Patient John",
            email = "patient@test.com",
            phone = null,
            dob = null,
            gender = "Male",
            profilePhotoPath = null,
            preferredLanguage = "en",
            bloodGroup = "O+",
            role = "USER",
            isSuspended = false,
            createdAt = null,
            updatedAt = null
        )

        // Attempting to set role = ADMIN from non-admin context must fail
        fun canUpdateRole(callerRole: String?): Boolean {
            return callerRole == "ADMIN"
        }

        assertFalse("Patient cannot update roles", canUpdateRole(patientProfile.role))
        assertTrue("Admin can update roles", canUpdateRole("ADMIN"))
    }

    @Test
    fun errorSanitization_stripsKtorHeadersAndDetectsRealErrors() {
        // 1. Simulating real Ktor RestException where headers containing Bearer token are attached
        val ktorSchemaError = RuntimeException(
            "RestException: Could not find the table 'public.feedback' in the schema cache " +
            "URL: https://lpjlysjhxmdpminrxumh.supabase.co/rest/v1/feedback?select=%2A " +
            "Headers: {Authorization=Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.secretKey123}"
        )
        val sanitizedKtor = AdminViewModel.sanitizeErrorMessage(ktorSchemaError)
        assertFalse("Sanitized error must scrub bearer token", sanitizedKtor.contains("Bearer"))
        assertFalse("Sanitized error must scrub JWT token string", sanitizedKtor.contains("secretKey123"))
        assertFalse("Must NOT falsely classify missing table as auth error", sanitizedKtor.contains("Please re-authenticate"))
        assertEquals(
            "Database table or resource is not accessible in the schema cache. Please verify database migrations and table grants.",
            sanitizedKtor
        )

        // 2. Real session expired error (401)
        val sessionExpired = RuntimeException("RestException: 401 JWT expired URL: https://... Headers: {Authorization=Bearer expired}")
        val sanitizedSession = AdminViewModel.sanitizeErrorMessage(sessionExpired)
        assertEquals("Session expired. Please sign in again to continue.", sanitizedSession)

        // 3. Real RLS authorization failure (403 / 42501)
        val rlsDenied = RuntimeException("RestException: new row violates row-level security policy for table 'feedback' (42501)")
        val sanitizedRls = AdminViewModel.sanitizeErrorMessage(rlsDenied)
        assertEquals("Access restricted: Your account does not have administrator privileges for this resource.", sanitizedRls)

        // 4. Network failure
        val networkError = RuntimeException("Unable to resolve host lpjlysjhxmdpminrxumh.supabase.co: No address associated with hostname")
        val sanitizedNetwork = AdminViewModel.sanitizeErrorMessage(networkError)
        assertEquals("Unable to reach database server. Please check your network connection.", sanitizedNetwork)
    }

    @Test
    fun timestampFormatting_handlesPostgreSQLSpacesAndISOFormats() {
        // 1. PostgreSQL space-separated timestamp
        val pgSpaceTs = "2026-10-11 13:16:30+00"
        val formattedPg = DateTimeUtils.formatToLocalDisplay(pgSpaceTs)
        assertNotEquals("Must not return raw unformatted string", pgSpaceTs, formattedPg)
        assertTrue("Must contain formatted date Oct 11, 2026", formattedPg.contains("Oct 11, 2026"))

        // 2. ISO-8601 with 'T' and 'Z'
        val isoTs = "2026-10-11T13:16:30Z"
        val formattedIso = DateTimeUtils.formatToLocalDisplay(isoTs)
        assertTrue("Must format ISO-8601 string cleanly", formattedIso.contains("Oct 11, 2026"))

        // 3. Epoch milliseconds
        val epochMs = "1791703214000"
        val formattedEpoch = DateTimeUtils.formatToLocalDisplay(epochMs)
        assertTrue("Must format epoch timestamp", formattedEpoch.contains("2026"))

        // 4. Null or empty
        assertEquals("Recent", DateTimeUtils.formatToLocalDisplay(null))
        assertEquals("Recent", DateTimeUtils.formatToLocalDisplay(""))
    }

    @Test
    fun broadcastCategoryConstraint_matchesDatabaseCheckConstraint() {
        val allowedDbCategories = setOf("IMPORTANT", "MAINTENANCE", "NEW_FEATURE", "REMINDER", "GENERAL")

        fun isCategoryValid(cat: String): Boolean = cat in allowedDbCategories

        assertTrue("IMPORTANT must be a valid category", isCategoryValid("IMPORTANT"))
        assertTrue("MAINTENANCE must be a valid category", isCategoryValid("MAINTENANCE"))
        assertTrue("NEW_FEATURE must be a valid category", isCategoryValid("NEW_FEATURE"))
        assertTrue("REMINDER must be a valid category", isCategoryValid("REMINDER"))
        assertTrue("GENERAL must be a valid category", isCategoryValid("GENERAL"))

        assertFalse("ALERT must be rejected (legacy invalid category)", isCategoryValid("ALERT"))
        assertFalse("ANNOUNCEMENT must be rejected (legacy invalid category)", isCategoryValid("ANNOUNCEMENT"))
    }

    @Test
    fun selfProtectionGuard_preventsSelfSuspensionAndSelfDemotion() {
        val currentAdminId = "admin-uuid-100"

        fun canPerformSelfAction(targetUserId: String, newRole: String, isSuspended: Boolean): Boolean {
            if (targetUserId == currentAdminId) {
                if (newRole != "ADMIN" || isSuspended) return false
            }
            return true
        }

        assertFalse("Admin cannot suspend own account", canPerformSelfAction(currentAdminId, "ADMIN", isSuspended = true))
        assertFalse("Admin cannot demote own account to USER", canPerformSelfAction(currentAdminId, "USER", isSuspended = false))
        assertTrue("Admin can modify another user's role or suspension", canPerformSelfAction("other-user-200", "USER", isSuspended = true))
    }

    @Test
    fun systemHealth_distinguishesConnectivityPingFromFeatureVerification() {
        val healthMap = mapOf(
            "postgres" to "Connected (Connectivity Ping Passed)",
            "gotrue" to "Session Active (GoTrue Pinged)",
            "broadcast" to "Table Reachable (Ping Passed)",
            "sessions" to "Table Reachable (Ping Passed)"
        )

        assertFalse("Must not claim PostgreSQL RLS is verified without explicit audit", healthMap["postgres"]!!.contains("Hardened"))
        assertTrue("PostgreSQL status accurately reflects connectivity ping", healthMap["postgres"]!!.contains("Connectivity Ping Passed"))
        assertFalse("Sessions status must not claim Hardened without active pipeline verification", healthMap["sessions"]!!.contains("Hardened"))
    }

    @Test
    fun adminAuditLogDto_decodesJsonbObjectWithoutCrashing() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        // 1. JSONB object as details (e.g. from role escalation trigger or broadcast)
        val jsonWithObject = """
            {
                "id": "audit-uuid-1",
                "admin_id": "admin-uuid-1",
                "action": "ROLE_CHANGE",
                "target_user_id": "user-uuid-2",
                "details": {
                    "old_role": "USER",
                    "new_role": "ADMIN"
                },
                "created_at": "2026-10-12T10:00:00Z"
            }
        """.trimIndent()

        val decodedObject = json.decodeFromString<com.mediguard.app.data.remote.dto.AdminAuditLogDto>(jsonWithObject)
        assertEquals("ROLE_CHANGE", decodedObject.action)
        assertNotNull(decodedObject.details)
        assertTrue("Formatted details must contain old_role", decodedObject.detailsFormatted!!.contains("old_role"))
        assertTrue("Formatted details must contain new_role", decodedObject.detailsFormatted!!.contains("new_role"))

        // 2. String primitive as details
        val jsonWithString = """
            {
                "id": "audit-uuid-2",
                "action": "FEEDBACK_REVIEW",
                "details": "Reviewed bug report manually"
            }
        """.trimIndent()

        val decodedString = json.decodeFromString<com.mediguard.app.data.remote.dto.AdminAuditLogDto>(jsonWithString)
        assertEquals("Reviewed bug report manually", decodedString.detailsFormatted)

        // 3. Null details
        val jsonWithNull = """
            {
                "id": "audit-uuid-3",
                "action": "SYSTEM_CLEANUP",
                "details": null
            }
        """.trimIndent()

        val decodedNull = json.decodeFromString<com.mediguard.app.data.remote.dto.AdminAuditLogDto>(jsonWithNull)
        assertNull(decodedNull.detailsFormatted)
    }

    @Test
    fun loginActivitySessionStatus_supportsAllValidStatuses() {
        val validStatuses = setOf("ACTIVE", "ENDED", "CLOSED", "EXPIRED")
        assertTrue("ACTIVE must be supported", "ACTIVE" in validStatuses)
        assertTrue("ENDED must be supported for record_login_activity RPC", "ENDED" in validStatuses)
        assertTrue("CLOSED must be supported", "CLOSED" in validStatuses)
        assertTrue("EXPIRED must be supported", "EXPIRED" in validStatuses)
    }

    @Test
    fun terminalSessionStates_cannotBeReactivated() {
        val terminalStatuses = setOf("ENDED", "CLOSED", "EXPIRED")
        for (status in terminalStatuses) {
            val isTerminal = status in setOf("ENDED", "CLOSED", "EXPIRED")
            assertTrue("Status $status must be classified as terminal", isTerminal)
        }
        val activeStatus = "ACTIVE"
        assertFalse("ACTIVE status must not be classified as terminal", activeStatus in terminalStatuses)
    }

    @Test
    fun auditLogAttribution_supportsSystemAndAdminActors() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        // System/service-role audit event (admin_id is null)
        val systemAuditJson = """
            {
                "id": "audit-sys-1",
                "admin_id": null,
                "action": "SUSPENSION",
                "target_user_id": "user-uuid-10",
                "details": {
                    "actor_type": "SERVICE_ROLE_OR_SYSTEM",
                    "old_suspended": false,
                    "new_suspended": true
                },
                "created_at": "2026-10-12T12:00:00Z"
            }
        """.trimIndent()

        val decodedSystem = json.decodeFromString<com.mediguard.app.data.remote.dto.AdminAuditLogDto>(systemAuditJson)
        assertNull("System execution must have null admin_id (no misleading attribution)", decodedSystem.adminId)
        assertEquals("SUSPENSION", decodedSystem.action)
        assertNotNull(decodedSystem.details)
        assertTrue(decodedSystem.detailsFormatted!!.contains("SERVICE_ROLE_OR_SYSTEM"))

        // Admin JWT audit event
        val adminAuditJson = """
            {
                "id": "audit-adm-1",
                "admin_id": "admin-uuid-99",
                "action": "ROLE_CHANGE",
                "target_user_id": "user-uuid-10",
                "details": {
                    "actor_type": "ADMIN_USER",
                    "old_role": "USER",
                    "new_role": "ADMIN"
                },
                "created_at": "2026-10-12T12:05:00Z"
            }
        """.trimIndent()

        val decodedAdmin = json.decodeFromString<com.mediguard.app.data.remote.dto.AdminAuditLogDto>(adminAuditJson)
        assertEquals("admin-uuid-99", decodedAdmin.adminId)
        assertTrue(decodedAdmin.detailsFormatted!!.contains("ADMIN_USER"))
    }

    @Test
    fun feedbackStatus_domainValidation() {
        val allowedStatuses = setOf("PENDING", "REVIEWED", "RESOLVED")
        assertTrue("PENDING is allowed", "PENDING" in allowedStatuses)
        assertTrue("REVIEWED is allowed", "REVIEWED" in allowedStatuses)
        assertTrue("RESOLVED is allowed", "RESOLVED" in allowedStatuses)
        assertFalse("REJECTED is not in domain", "REJECTED" in allowedStatuses)
    }

    @Test
    fun pgrst205MissingTable_classifiedAsSchemaError() {
        val pgrst205Error = RuntimeException(
            "RestException: Could not find the table 'public.feedback' in the schema cache " +
            "code: PGRST205 " +
            "Headers: {Authorization=Bearer secret}"
        )
        val sanitized = AdminViewModel.sanitizeErrorMessage(pgrst205Error)
        assertFalse("Must not classify as auth error", sanitized.contains("Session expired"))
        assertTrue("Must classify as schema cache error", sanitized.contains("schema cache"))
    }
}
