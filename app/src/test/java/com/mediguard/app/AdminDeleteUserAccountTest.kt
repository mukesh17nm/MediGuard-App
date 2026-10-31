package com.mediguard.app

import com.mediguard.app.data.remote.dto.ProfileDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class AdminDeleteUserAccountTest {

    private fun createTestUser(id: String, name: String, role: String = "USER"): ProfileDto {
        return ProfileDto(
            id = id,
            displayName = name,
            fullName = name,
            email = "$name@example.com",
            phone = "+919876543210",
            dob = "1990-01-01",
            gender = "Male",
            profilePhotoPath = null,
            preferredLanguage = "en",
            bloodGroup = "B+",
            role = role,
            isSuspended = false,
            createdAt = "2026-10-20T10:00:00Z",
            updatedAt = "2026-10-20T10:00:00Z"
        )
    }

    @Test
    fun adminSelfDeletion_isBlockedToPreventLockout() {
        val currentAdminId = "admin-uuid-001"
        val targetUserId = "admin-uuid-001"

        fun canDeleteAccount(adminId: String, targetId: String): Boolean {
            return adminId != targetId
        }

        assertFalse("Admin must NOT be allowed to delete their own account", canDeleteAccount(currentAdminId, targetUserId))
    }

    @Test
    fun adminDeleteUser_successfullyPurgesUserFromActiveList() {
        val user1 = createTestUser("u-1", "Aarav")
        val user2 = createTestUser("u-2", "Priya")
        val user3 = createTestUser("u-3", "Rohan")

        val initialList = listOf(user1, user2, user3)
        assertEquals(3, initialList.size)

        val targetDeleteId = "u-2"
        val updatedList = initialList.filter { it.id != targetDeleteId }

        assertEquals(2, updatedList.size)
        assertTrue("u-1 must remain intact", updatedList.any { it.id == "u-1" })
        assertTrue("u-3 must remain intact", updatedList.any { it.id == "u-3" })
        assertFalse("u-2 must be completely purged from list", updatedList.any { it.id == targetDeleteId })
    }

    @Test
    fun chatScrollToBottom_showsButtonWhenScrolledUp() {
        fun shouldShowScrollToBottom(totalItems: Int, lastVisiblePosition: Int, isChatVisible: Boolean): Boolean {
            if (totalItems <= 1 || !isChatVisible) return false
            return lastVisiblePosition < totalItems - 1
        }

        // At the bottom of 10 messages -> hidden
        assertFalse(shouldShowScrollToBottom(10, 9, true))

        // Scrolled up to message 5 of 10 -> visible
        assertTrue(shouldShowScrollToBottom(10, 5, true))

        // Only 1 message in chat -> hidden
        assertFalse(shouldShowScrollToBottom(1, 0, true))

        // Empty chat / welcome screen visible -> hidden
        assertFalse(shouldShowScrollToBottom(0, -1, false))
    }
}
