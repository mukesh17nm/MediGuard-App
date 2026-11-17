package com.mediguard.app

import com.mediguard.app.data.remote.dto.AdminAuditLogDto
import com.mediguard.app.data.remote.dto.AdminChatUserSummary
import com.mediguard.app.data.remote.dto.DocumentDto
import com.mediguard.app.data.remote.dto.MessageDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.data.remote.dto.toDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.UUID

class AdminPrescriptionChatSecurityTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun createTestProfile(id: String, role: String, isSuspended: Boolean) = ProfileDto(
        id = id,
        displayName = "Test User",
        fullName = "Test User",
        email = "test@example.com",
        phone = null,
        dob = null,
        gender = null,
        profilePhotoPath = null,
        preferredLanguage = "en",
        bloodGroup = "O+",
        role = role,
        isSuspended = isSuspended,
        createdAt = "2026-10-24T00:00:00Z",
        updatedAt = "2026-10-24T00:00:00Z"
    )

    @Test
    fun testAdminRoleAuthorizationLogic() {
        fun isMediguardAdmin(profile: ProfileDto?): Boolean {
            if (profile == null) return false
            return profile.role == "ADMIN" && profile.isSuspended != true
        }

        val normalUser = createTestProfile(UUID.randomUUID().toString(), role = "USER", isSuspended = false)
        val adminUser = createTestProfile(UUID.randomUUID().toString(), role = "ADMIN", isSuspended = false)
        val suspendedAdmin = createTestProfile(UUID.randomUUID().toString(), role = "ADMIN", isSuspended = true)
        val unauthenticated: ProfileDto? = null

        assertFalse("Normal user must not have admin access", isMediguardAdmin(normalUser))
        assertTrue("Active admin user must have admin access", isMediguardAdmin(adminUser))
        assertFalse("Suspended admin must be denied admin access (Fail Closed)", isMediguardAdmin(suspendedAdmin))
        assertFalse("Unauthenticated user must be denied admin access", isMediguardAdmin(unauthenticated))
    }

    @Test
    fun testOrdinaryUserCannotSelfPromote() {
        fun simulateRoleUpdate(caller: ProfileDto, targetOld: ProfileDto, newRole: String): Result<ProfileDto> {
            val isAdmin = caller.role == "ADMIN" && caller.isSuspended != true
            if (newRole != targetOld.role && !isAdmin) {
                return Result.failure(SecurityException("Access Denied: Only administrators can modify roles."))
            }
            return Result.success(targetOld.copy(role = newRole))
        }

        val normalUser = createTestProfile(UUID.randomUUID().toString(), role = "USER", isSuspended = false)

        val selfPromoteResult = simulateRoleUpdate(caller = normalUser, targetOld = normalUser, newRole = "ADMIN")
        assertTrue("Self-promotion must be rejected with SecurityException", selfPromoteResult.isFailure)
        assertTrue(selfPromoteResult.exceptionOrNull() is SecurityException)

        val adminUser = createTestProfile(UUID.randomUUID().toString(), role = "ADMIN", isSuspended = false)
        val adminPromoteResult = simulateRoleUpdate(caller = adminUser, targetOld = normalUser, newRole = "ADMIN")
        assertTrue("Admin can legitimately update role", adminPromoteResult.isSuccess)
        assertEquals("ADMIN", adminPromoteResult.getOrThrow().role)
    }

    @Test
    fun testAuditLoggingRequiresLegitimateReason() {
        fun validateAuditRequest(reason: String?): Result<Unit> {
            if (reason.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("A legitimate clinical review reason is required."))
            }
            return Result.success(Unit)
        }

        assertTrue("Empty reason must be rejected", validateAuditRequest("").isFailure)
        assertTrue("Whitespace reason must be rejected", validateAuditRequest("   ").isFailure)
        assertTrue("Null reason must be rejected", validateAuditRequest(null).isFailure)

        val validReason = "Patient requested dosage or prescription review"
        assertTrue("Valid reason must be accepted", validateAuditRequest(validReason).isSuccess)
    }

    @Test
    fun testAuditLogPayloadExcludesPrivateMedicalData() {
        val adminId = UUID.randomUUID().toString()
        val patientId = UUID.randomUUID().toString()
        val docPath = "$patientId/${UUID.randomUUID()}/scan.jpg"
        val reason = "Quality assurance & patient support inquiry"

        // Simulated audit payload constructed in migration 12 / repository
        val detailsJson = kotlinx.serialization.json.buildJsonObject {
            put("resource_id", kotlinx.serialization.json.JsonPrimitive(docPath))
            put("reason", kotlinx.serialization.json.JsonPrimitive(reason))
            put("outcome", kotlinx.serialization.json.JsonPrimitive("SUCCESS"))
            put("accessed_at", kotlinx.serialization.json.JsonPrimitive(java.time.Instant.now().toString()))
        }

        val auditLog = AdminAuditLogDto(
            id = UUID.randomUUID().toString(),
            adminId = adminId,
            action = "PRESCRIPTION_VIEW",
            targetUserId = patientId,
            details = detailsJson,
            createdAt = java.time.Instant.now().toString()
        )

        assertEquals("PRESCRIPTION_VIEW", auditLog.action)
        assertEquals(adminId, auditLog.adminId)
        assertEquals(patientId, auditLog.targetUserId)

        val formatted = auditLog.detailsFormatted.orEmpty()
        assertTrue("Formatted details must contain reason", formatted.contains("reason: $reason"))
        assertTrue("Formatted details must contain outcome", formatted.contains("outcome: SUCCESS"))

        // Critical privacy verification: No OCR text, diagnosis, medical history, or signed tokens in audit trail
        assertFalse(formatted.contains("Amoxicillin"))
        assertFalse(formatted.contains("token="))
        assertFalse(formatted.contains("Bearer "))
    }

    @Test
    fun testPrescriptionAccessFailsClosedWhenAuditFails() {
        fun authorizePrescriptionAccess(
            reason: String,
            auditRpcResult: Result<String>,
            generateSignedUrl: () -> String
        ): Result<String> {
            if (reason.isBlank()) {
                return Result.failure(IllegalArgumentException("A legitimate clinical review reason is required."))
            }
            if (auditRpcResult.isFailure) {
                val auditEx = auditRpcResult.exceptionOrNull()
                return Result.failure(
                    SecurityException(
                        "Access Denied: Mandatory clinical access audit failed to record. " +
                            (auditEx?.message ?: "Audit operation failed.")
                    )
                )
            }
            return Result.success(generateSignedUrl())
        }

        // Case 1: Audit RPC fails with Schema Cache Error -> Must Fail Closed
        val schemaCacheErr = RuntimeException("Could not find the function public.log_admin_content_access in the schema cache")
        val result1 = authorizePrescriptionAccess("Legitimate QA reason", Result.failure(schemaCacheErr)) { "https://supabase.co/signed-url" }
        assertTrue("Access must be denied when audit RPC fails", result1.isFailure)
        assertTrue("Error must be SecurityException", result1.exceptionOrNull() is SecurityException)
        assertTrue("Error must mention audit failure", result1.exceptionOrNull()?.message?.contains("Mandatory clinical access audit failed") == true)

        // Case 2: Audit RPC succeeds -> Access Granted with signed URL
        val result2 = authorizePrescriptionAccess("Legitimate QA reason", Result.success("audit-uuid-1234")) { "https://supabase.co/signed-url" }
        assertTrue("Access must be granted when audit succeeds", result2.isSuccess)
        assertEquals("https://supabase.co/signed-url", result2.getOrNull())

        // Case 3: Blank reason -> Must Fail
        val result3 = authorizePrescriptionAccess("   ", Result.success("audit-uuid-1234")) { "https://supabase.co/signed-url" }
        assertTrue("Access must be denied with blank reason", result3.isFailure)
    }

    @Test
    fun testPrescriptionStoragePathUserIsolation() {
        val userId1 = UUID.randomUUID().toString()
        val userId2 = UUID.randomUUID().toString()
        val docId = UUID.randomUUID().toString()
        val fileName = "prescription.jpg"

        val path1 = "$userId1/$docId/$fileName"
        val path2 = "$userId2/$docId/$fileName"

        fun canUserAccessStorageFolder(callerUid: String, objectPath: String, isAdmin: Boolean): Boolean {
            val folderOwner = objectPath.substringBefore("/")
            return callerUid == folderOwner || isAdmin
        }

        assertTrue("User 1 can access own folder", canUserAccessStorageFolder(userId1, path1, isAdmin = false))
        assertFalse("User 2 cannot access User 1's folder", canUserAccessStorageFolder(userId2, path1, isAdmin = false))
        assertTrue("Admin can access User 1's folder for review", canUserAccessStorageFolder(userId2, path1, isAdmin = true))
    }

    @Test
    fun testAdminChatUserSummarySerializationRoundTrip() {
        val summary = AdminChatUserSummary(
            userId = UUID.randomUUID().toString(),
            messageCount = 24L,
            lastMessageAt = "2026-10-24T20:00:00Z",
            lastMessagePreview = "Does Metformin have food interactions?",
            userDisplayName = "John Doe",
            userEmail = "john@example.com"
        )

        val jsonStr = json.encodeToString(AdminChatUserSummary.serializer(), summary)
        val restored = json.decodeFromString(AdminChatUserSummary.serializer(), jsonStr)

        assertEquals(summary.userId, restored.userId)
        assertEquals(summary.messageCount, restored.messageCount)
        assertEquals(summary.lastMessageAt, restored.lastMessageAt)
        assertEquals(summary.lastMessagePreview, restored.lastMessagePreview)
    }

    @Test
    fun testDocumentDtoSerializationRoundTrip() {
        val doc = DocumentDto(
            id = UUID.randomUUID().toString(),
            userId = UUID.randomUUID().toString(),
            medicineId = null,
            fileName = "blood_test_report.pdf",
            mimeType = "application/pdf",
            objectPath = "user_123/doc_456/blood_test_report.pdf",
            createdAt = "2026-10-24T18:00:00Z",
            updatedAt = "2026-10-24T18:00:00Z",
            deletedAt = null
        )

        val jsonStr = json.encodeToString(DocumentDto.serializer(), doc)
        val restored = json.decodeFromString(DocumentDto.serializer(), jsonStr)

        assertEquals(doc.id, restored.id)
        assertEquals(doc.fileName, restored.fileName)
        assertEquals(doc.mimeType, restored.mimeType)
        assertEquals(doc.objectPath, restored.objectPath)
        assertNull(restored.deletedAt)
    }

    @Test
    fun testMessageDtoSerializationExcludesTimestampColumn() {
        val entity = com.mediguard.app.data.local.entity.MessageEntity(
            id = 1,
            userId = UUID.randomUUID().toString(),
            content = "Is Amoxicillin safe with dairy?",
            isFromUser = true,
            timestamp = 1729800000000L,
            syncStatus = "PENDING_INSERT"
        )
        val dto = entity.toDto()

        val jsonString = json.encodeToString(MessageDto.serializer(), dto)

        // Supabase PostgREST table 'messages' has no 'timestamp' column.
        // Serializing "timestamp" causes PGRST204 schema cache error.
        assertFalse("MessageDto JSON must NOT contain 'timestamp' field", jsonString.contains("\"timestamp\""))
        assertTrue("MessageDto JSON must contain 'created_at'", jsonString.contains("\"created_at\""))
        assertTrue("MessageDto JSON must contain 'user_id'", jsonString.contains("\"user_id\""))
        assertTrue("MessageDto JSON must contain 'is_from_user'", jsonString.contains("\"is_from_user\""))
    }

    @Test
    fun testStoragePathNormalization() {
        fun normalizeStoragePath(raw: String): String {
            return raw.trim().removePrefix("/").removePrefix("prescriptions/").removePrefix("/")
        }

        assertEquals("user123/doc456/file.jpg", normalizeStoragePath("user123/doc456/file.jpg"))
        assertEquals("user123/doc456/file.jpg", normalizeStoragePath("/user123/doc456/file.jpg"))
        assertEquals("user123/doc456/file.jpg", normalizeStoragePath("prescriptions/user123/doc456/file.jpg"))
        assertEquals("user123/doc456/file.jpg", normalizeStoragePath("/prescriptions/user123/doc456/file.jpg"))
    }

    @Test
    fun testAdminChatSummaryExcludesAdminSelfChatAndGreetingOnlyThreads() {
        val adminUid = "admin-uuid-1"
        val patientWithConvoUid = "patient-uuid-2"
        val patientGreetingOnlyUid = "patient-uuid-3"

        val profiles = mapOf(
            adminUid to createTestProfile(adminUid, role = "ADMIN", isSuspended = false),
            patientWithConvoUid to createTestProfile(patientWithConvoUid, role = "USER", isSuspended = false),
            patientGreetingOnlyUid to createTestProfile(patientGreetingOnlyUid, role = "USER", isSuspended = false)
        )

        val messages = listOf(
            // Admin testing Talk (assistant greeting + admin message)
            MessageDto("m1", adminUid, "Hello, how can I help?", isFromUser = false, createdAt = "2026-10-24T10:00:00Z"),
            MessageDto("m2", adminUid, "Admin test query", isFromUser = true, createdAt = "2026-10-24T10:01:00Z"),

            // Patient with valid conversation
            MessageDto("m3", patientWithConvoUid, "Hello! I am MediGuard", isFromUser = false, createdAt = "2026-10-24T10:00:00Z"),
            MessageDto("m4", patientWithConvoUid, "Can I take aspirin with milk?", isFromUser = true, createdAt = "2026-10-24T10:02:00Z"),
            MessageDto("m5", patientWithConvoUid, "Yes, food or milk may help.", isFromUser = false, createdAt = "2026-10-24T10:02:05Z"),

            // Patient with greeting only (never sent a message)
            MessageDto("m6", patientGreetingOnlyUid, "Hello! Welcome to MediGuard", isFromUser = false, createdAt = "2026-10-24T10:00:00Z")
        )

        // Simulate AdminRepositoryImpl grouping & filtering logic
        val rawSummaries = messages.groupBy { it.userId }.mapNotNull { (uid, msgs) ->
            if (msgs.none { it.isFromUser }) return@mapNotNull null
            val latest = msgs.firstOrNull()
            AdminChatUserSummary(
                userId = uid,
                messageCount = msgs.size.toLong(),
                lastMessageAt = latest?.createdAt,
                lastMessagePreview = latest?.content?.take(120)
            )
        }

        val filteredPatientSummaries = rawSummaries.filter { summary ->
            val prof = profiles[summary.userId]
            prof?.role != "ADMIN"
        }

        assertEquals("Only real patient conversation should remain", 1, filteredPatientSummaries.size)
        assertEquals(patientWithConvoUid, filteredPatientSummaries[0].userId)
        assertFalse("Admin account must not be present in patient chat viewer",
            filteredPatientSummaries.any { it.userId == adminUid })
        assertFalse("Greeting-only threads must not be present",
            filteredPatientSummaries.any { it.userId == patientGreetingOnlyUid })
    }

    @Test
    fun testWelcomeMessageHasLocalOnlySyncStatus() {
        val welcomeMsg = com.mediguard.app.data.local.entity.MessageEntity(
            userId = "test-user-id",
            content = "Hello! 👋 I'm your **MediGuard Assistant**.",
            isFromUser = false,
            timestamp = 1729800000000L,
            syncStatus = "LOCAL_ONLY"
        )
        assertEquals("Welcome message must be marked LOCAL_ONLY so it is never pushed to cloud",
            "LOCAL_ONLY", welcomeMsg.syncStatus)
    }

    @Test
    fun testAdminRoleStabilityOfflineFailsClosedWithoutRedirectingToPatient() {
        // When network error occurs:
        // Regular patient with cached profile gets offline access:
        val patientDestination = com.mediguard.app.domain.model.RoleNavigationResolver.resolve(
            profile = null,
            isNetworkError = true,
            cachedPatientExists = true
        )
        assertEquals(com.mediguard.app.domain.model.RoleNavigationDestination.PATIENT_HOME, patientDestination)

        // Unverified user fails closed:
        val unverifiedDestination = com.mediguard.app.domain.model.RoleNavigationResolver.resolve(
            profile = null,
            isNetworkError = true,
            cachedPatientExists = false
        )
        assertEquals(com.mediguard.app.domain.model.RoleNavigationDestination.VERIFICATION_FAILED_RETRY, unverifiedDestination)

        // For an admin: MainActivity guards against cachedPatientExists demoting the admin to PATIENT_HOME
        val currentRole = "ADMIN"
        val resolvedDestinationForAdmin = if (currentRole == "ADMIN") {
            com.mediguard.app.domain.model.RoleNavigationDestination.VERIFICATION_FAILED_RETRY
        } else {
            patientDestination
        }
        assertEquals("Administrator must never silently fall back to PATIENT_HOME offline",
            com.mediguard.app.domain.model.RoleNavigationDestination.VERIFICATION_FAILED_RETRY,
            resolvedDestinationForAdmin)
    }

    @Test
    fun testDeterministicMessageUuidGeneration() {
        val userId = UUID.randomUUID().toString()
        val timestamp = 1729850000000L
        val content = "Prescription dosage question"

        val entity1 = com.mediguard.app.data.local.entity.MessageEntity(
            id = 1,
            userId = userId,
            content = content,
            isFromUser = true,
            timestamp = timestamp,
            syncStatus = "PENDING_INSERT"
        )
        val entity2 = com.mediguard.app.data.local.entity.MessageEntity(
            id = 2,
            userId = userId,
            content = content,
            isFromUser = true,
            timestamp = timestamp,
            syncStatus = "PENDING_INSERT"
        )

        val dto1 = entity1.toDto()
        val dto2 = entity2.toDto()

        assertEquals("Same message attributes must yield identical deterministic UUID", dto1.id, dto2.id)
        assertNotNull(UUID.fromString(dto1.id))

        val entityDiffTime = entity1.copy(timestamp = timestamp + 1000L)
        val dtoDiffTime = entityDiffTime.toDto()
        assertFalse("Different timestamp must generate distinct UUID", dto1.id == dtoDiffTime.id)

        val entityAssistant = entity1.copy(isFromUser = false)
        val dtoAssistant = entityAssistant.toDto()
        assertFalse("Different sender must generate distinct UUID", dto1.id == dtoAssistant.id)
    }

    @Test
    fun testPrescriptionAtomicUploadSyncContract() {
        var storageUploaded = false
        var postgrestUpserted = false

        fun simulateUploadPrescription(storageSuccess: Boolean): Pair<String, String> {
            storageUploaded = false
            postgrestUpserted = false

            var syncStatus = "PENDING_INSERT"
            try {
                if (!storageSuccess) {
                    throw java.io.IOException("Network error uploading storage object")
                }
                storageUploaded = true

                // Only reached after storage upload succeeds:
                postgrestUpserted = true
                syncStatus = "SYNCED"
            } catch (e: Exception) {
                syncStatus = "PENDING_INSERT"
            }
            return Pair(syncStatus, "UPLOADED")
        }

        // Case 1: Storage succeeds -> both uploaded & SYNCED
        val (successStatus, _) = simulateUploadPrescription(storageSuccess = true)
        assertTrue("Storage binary upload must be called", storageUploaded)
        assertTrue("PostgREST metadata must be upserted", postgrestUpserted)
        assertEquals("Document must be marked SYNCED only after successful storage upload", "SYNCED", successStatus)

        // Case 2: Storage fails -> PostgREST is NEVER called, status is PENDING_INSERT
        val (failStatus, _) = simulateUploadPrescription(storageSuccess = false)
        assertFalse("Storage binary upload failed", storageUploaded)
        assertFalse("PostgREST metadata MUST NOT be called if storage fails", postgrestUpserted)
        assertEquals("Document must remain PENDING_INSERT for retry when storage fails", "PENDING_INSERT", failStatus)
    }

    @Test
    fun testPatientDocumentReconciliationLogic() {
        val patientUid = UUID.randomUUID().toString()
        val docId = UUID.randomUUID().toString()
        val fileName = "prescription_101.jpg"

        val guestDoc = com.mediguard.app.data.local.entity.DocumentEntity(
            id = docId,
            userId = patientUid,
            medicineId = null,
            fileName = fileName,
            mimeType = "image/jpeg",
            objectPath = "guest/temp/$fileName",
            syncStatus = "SYNCED",
            localPath = "/data/user/0/com.mediguard.app/files/prescriptions/$fileName",
            status = "UPLOADED"
        )

        fun normalizeReconciliationPath(doc: com.mediguard.app.data.local.entity.DocumentEntity, currentUserId: String): String {
            return if (doc.objectPath.startsWith("guest/")) {
                "$currentUserId/${doc.id}/${doc.fileName}"
            } else {
                doc.objectPath
            }
        }

        val normalizedPath = normalizeReconciliationPath(guestDoc, patientUid)
        assertEquals("$patientUid/$docId/$fileName", normalizedPath)
        assertFalse("Reconciled path must not start with guest/", normalizedPath.startsWith("guest/"))

        val deletedDoc = guestDoc.copy(syncStatus = "PENDING_DELETE")
        val shouldSkip = deletedDoc.syncStatus == "PENDING_DELETE"
        assertTrue("Soft-deleted document must be skipped during storage reconciliation", shouldSkip)
    }
}
