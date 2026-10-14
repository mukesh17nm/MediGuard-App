package com.mediguard.app

import com.mediguard.app.domain.model.RoleNavigationDestination
import com.mediguard.app.domain.model.RoleNavigationResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogoutSecurityTest {

    // Helper simulating the sanitized error logging in AuthRepositoryImpl
    private fun sanitizeErrorMessage(raw: String): String {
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
        cleaned = cleaned.replace(Regex("""https?://\S+"""), "")
        cleaned = cleaned.replace(Regex("""Bearer\s+\S+""", RegexOption.IGNORE_CASE), "")
        cleaned = cleaned.replace(Regex("""sb_[a-zA-Z0-9_-]+"""), "")
        return cleaned.trim()
    }

    /**
     * Resilient logout handler simulating the logic in AuthRepositoryImpl.performSafeSignOut()
     */
    class MockSignOutHandler(
        var remoteSignOutThrows: Exception? = null
    ) {
        var remoteSignOutCalled = false
        var localClearSessionCalled = false
        var safeLoggedMessage: String? = null

        fun performSignOut() {
            try {
                remoteSignOutCalled = true
                remoteSignOutThrows?.let { throw it }
            } catch (e: Exception) {
                // Log safe diagnostic message without credentials
                safeLoggedMessage = e.message?.let {
                    if (it.contains("session_id claim", ignoreCase = true)) {
                        "Session from session_id claim in JWT does not exist"
                    } else "Remote signOut failed"
                }
            } finally {
                // ALWAYS clear local session unconditionally
                localClearSessionCalled = true
            }
        }
    }

    @Test
    fun testLogoutSuccessWithValidSession() {
        val handler = MockSignOutHandler(remoteSignOutThrows = null)
        handler.performSignOut()

        assertTrue("Remote signOut must be called", handler.remoteSignOutCalled)
        assertTrue("Local clearSession must be called", handler.localClearSessionCalled)
        assertEquals("No error should be logged on clean logout", null, handler.safeLoggedMessage)
    }

    @Test
    fun testLogoutHandlesStaleOrInvalidSessionGracefully() {
        // Simulates the exact Supabase backend error observed:
        // "Session from session_id claim in JWT does not exist"
        val staleSessionException = RuntimeException("Session from session_id claim in JWT does not exist")
        val handler = MockSignOutHandler(remoteSignOutThrows = staleSessionException)

        // Must not throw an unhandled exception to the caller
        handler.performSignOut()

        assertTrue("Remote signOut was attempted", handler.remoteSignOutCalled)
        assertTrue("Local session must be cleared even when server session is missing", handler.localClearSessionCalled)
        assertEquals(
            "Safe diagnostic message recorded",
            "Session from session_id claim in JWT does not exist",
            handler.safeLoggedMessage
        )
    }

    @Test
    fun testAdminCannotRemainOnAdminScreenAfterLogout() {
        // After logout, session is cleared and profile is null
        val destination = RoleNavigationResolver.resolve(profile = null)

        // Must resolve to verification failure, NEVER Admin Dashboard
        assertNotEquals(
            "User must never be allowed on Admin Dashboard after logout",
            RoleNavigationDestination.ADMIN_DASHBOARD,
            destination
        )
        assertEquals(RoleNavigationDestination.VERIFICATION_FAILED_RETRY, destination)
    }

    @Test
    fun testSanitizeErrorMessageRemovesTokensAndUrls() {
        val dirtyError = "RestException: Session from session_id claim in JWT does not exist URL: https://lpjlysjhxmdpminrxumh.supabase.co/auth/v1/logout?scope=local Headers: {Authorization=Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.secretToken}"
        val sanitized = sanitizeErrorMessage(dirtyError)

        assertFalse("Sanitized message must not contain URLs", sanitized.contains("https://"))
        assertFalse("Sanitized message must not contain Bearer tokens", sanitized.contains("Bearer"))
        assertFalse("Sanitized message must not contain secretToken", sanitized.contains("secretToken"))
        assertFalse("Sanitized message must not contain Headers", sanitized.contains("Headers"))
        assertTrue("Sanitized message must preserve the core error reason", sanitized.contains("Session from session_id claim in JWT does not exist"))
    }
}
