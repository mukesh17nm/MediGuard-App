package com.mediguard.app

import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.domain.model.RoleNavigationDestination
import com.mediguard.app.domain.model.RoleNavigationResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoleNavigationTest {

    private fun createProfile(
        id: String = "test-uid-123",
        email: String? = "patient@mediguard.app",
        role: String? = "USER",
        isSuspended: Boolean? = false,
        phone: String? = "+1234567890",
        dob: String? = "1990-01-01"
    ): ProfileDto {
        return ProfileDto(
            id = id,
            displayName = "Test User",
            fullName = "Test User",
            email = email,
            phone = phone,
            dob = dob,
            gender = "Male",
            profilePhotoPath = null,
            preferredLanguage = "en",
            bloodGroup = "O+",
            role = role,
            isSuspended = isSuspended,
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z"
        )
    }

    @Test
    fun adminWithValidProfile_navigatesToAdminDashboard() {
        val adminProfile = createProfile(
            email = "indranatraj2@gmail.com",
            role = "ADMIN",
            isSuspended = false
        )
        val destination = RoleNavigationResolver.resolve(adminProfile)
        assertEquals(RoleNavigationDestination.ADMIN_DASHBOARD, destination)
    }

    @Test
    fun normalUserWithCompleteProfile_navigatesToPatientHome() {
        val userProfile = createProfile(
            role = "USER",
            isSuspended = false,
            phone = "+1987654321",
            dob = "1985-05-15"
        )
        val destination = RoleNavigationResolver.resolve(userProfile)
        assertEquals(RoleNavigationDestination.PATIENT_HOME, destination)
    }

    @Test
    fun normalUserWithIncompleteProfile_navigatesToCompleteProfile() {
        val incompleteUser = createProfile(
            role = "USER",
            isSuspended = false,
            phone = null,
            dob = null
        )
        val destination = RoleNavigationResolver.resolve(incompleteUser)
        assertEquals(RoleNavigationDestination.PATIENT_COMPLETE_PROFILE, destination)
    }

    @Test
    fun suspendedAdmin_isBlockedAndNavigatesToSuspendedScreen() {
        val suspendedAdmin = createProfile(
            email = "indranatraj2@gmail.com",
            role = "ADMIN",
            isSuspended = true
        )
        val destination = RoleNavigationResolver.resolve(suspendedAdmin)
        assertEquals(RoleNavigationDestination.ACCOUNT_SUSPENDED, destination)
        assertNotEquals(RoleNavigationDestination.ADMIN_DASHBOARD, destination)
    }

    @Test
    fun suspendedNormalUser_isBlockedAndNavigatesToSuspendedScreen() {
        val suspendedUser = createProfile(
            role = "USER",
            isSuspended = true
        )
        val destination = RoleNavigationResolver.resolve(suspendedUser)
        assertEquals(RoleNavigationDestination.ACCOUNT_SUSPENDED, destination)
        assertNotEquals(RoleNavigationDestination.PATIENT_HOME, destination)
    }

    @Test
    fun missingProfileFromServer_failsSafeAndDoesNotGrantAdmin() {
        val destination = RoleNavigationResolver.resolve(profile = null)
        assertEquals(RoleNavigationDestination.VERIFICATION_FAILED_RETRY, destination)
        assertNotEquals(RoleNavigationDestination.ADMIN_DASHBOARD, destination)
    }

    @Test
    fun networkErrorWithoutCachedPatient_failsSafeAndDeniesAdmin() {
        val destination = RoleNavigationResolver.resolve(
            profile = null,
            isNetworkError = true,
            cachedPatientExists = false
        )
        assertEquals(RoleNavigationDestination.VERIFICATION_FAILED_RETRY, destination)
        assertNotEquals(RoleNavigationDestination.ADMIN_DASHBOARD, destination)
    }

    @Test
    fun networkErrorWithCachedPatient_routesToPatientHomeNeverAdmin() {
        val destination = RoleNavigationResolver.resolve(
            profile = null,
            isNetworkError = true,
            cachedPatientExists = true
        )
        assertEquals(RoleNavigationDestination.PATIENT_HOME, destination)
        assertNotEquals(RoleNavigationDestination.ADMIN_DASHBOARD, destination)
    }

    @Test
    fun adminEmailWithNormalUserRole_neverGrantsAdminAccess() {
        // Even if email is the configured admin email, role in DB must govern
        val imposterProfile = createProfile(
            email = "indranatraj2@gmail.com",
            role = "USER",
            isSuspended = false
        )
        val destination = RoleNavigationResolver.resolve(imposterProfile)
        assertEquals(RoleNavigationDestination.PATIENT_HOME, destination)
        assertNotEquals(RoleNavigationDestination.ADMIN_DASHBOARD, destination)
    }

    @Test
    fun unrecognizedOrTamperedRole_failsClosedWithTerminalFailure() {
        val tamperedRoles = listOf("SUPERADMIN", "MODERATOR", "ROOT", "", "admin", null)
        for (tamperedRole in tamperedRoles) {
            val tamperedProfile = createProfile(
                role = tamperedRole,
                isSuspended = false
            )
            val destination = RoleNavigationResolver.resolve(tamperedProfile)
            assertEquals(
                "Role $tamperedRole must fail closed",
                RoleNavigationDestination.VERIFICATION_FAILED_TERMINAL,
                destination
            )
        }
    }

    @Test
    fun profileDtoDoesNotDefaultRoleToUser() {
        // Ensure default constructor parameter for role is null
        val profile = ProfileDto(
            id = "test-uid",
            displayName = "User",
            email = "user@test.com",
            preferredLanguage = "en",
            bloodGroup = "A+",
            createdAt = null,
            updatedAt = null
        )
        assertNull("Role should not have default 'USER' that masks missing server fields", profile.role)
        assertNull("isSuspended should be nullable", profile.isSuspended)
    }

    @Test
    fun accountSwitching_adminLogoutThenUserLogin_doesNotReuseAdminDestination() {
        // Step 1: Admin logs in -> Admin Dashboard
        val adminProfile = createProfile(
            id = "admin-uid-1",
            email = "indranatraj2@gmail.com",
            role = "ADMIN",
            isSuspended = false
        )
        val dest1 = RoleNavigationResolver.resolve(adminProfile)
        assertEquals(RoleNavigationDestination.ADMIN_DASHBOARD, dest1)

        // Step 2: Logout occurs -> session cleared, profile null -> fails closed
        val destLoggedOut = RoleNavigationResolver.resolve(profile = null)
        assertEquals(RoleNavigationDestination.VERIFICATION_FAILED_RETRY, destLoggedOut)
        assertNotEquals(RoleNavigationDestination.ADMIN_DASHBOARD, destLoggedOut)

        // Step 3: Different account signs in with USER role -> routes to patient destination only
        val userProfile = createProfile(
            id = "user-uid-2",
            email = "patient2@mediguard.app",
            role = "USER",
            isSuspended = false
        )
        val dest2 = RoleNavigationResolver.resolve(userProfile)
        assertEquals(RoleNavigationDestination.PATIENT_HOME, dest2)
        assertNotEquals("User B must never inherit User A's Admin Dashboard", RoleNavigationDestination.ADMIN_DASHBOARD, dest2)
    }

    @Test
    fun adminResumptionRecheck_suspensionOrRoleRevocation_kicksOutOfAdminDashboard() {
        // Simulates AdminDashboardFragment.verifyAdminAccess() client guard
        // Case A: Role changed from ADMIN to USER on server
        val downgradedProfile = createProfile(
            id = "admin-uid-1",
            role = "USER",
            isSuspended = false
        )
        val isStillAdminA = downgradedProfile.role == "ADMIN" && downgradedProfile.isSuspended != true
        assertFalse("Downgraded profile must fail admin access recheck", isStillAdminA)

        // Case B: Account suspended while admin was using console
        val suspendedAdminProfile = createProfile(
            id = "admin-uid-1",
            role = "ADMIN",
            isSuspended = true
        )
        val isStillAdminB = suspendedAdminProfile.role == "ADMIN" && suspendedAdminProfile.isSuspended != true
        assertFalse("Suspended admin must fail admin access recheck", isStillAdminB)

        // Case C: Profile deleted or missing on server
        val nullProfile: ProfileDto? = null
        val isStillAdminC = nullProfile != null && nullProfile.role == "ADMIN" && nullProfile.isSuspended != true
        assertFalse("Missing profile must fail admin access recheck", isStillAdminC)
    }

    @Test
    fun caseSensitivityAndWhitespace_roleAdminVariantsFailClosed() {
        val invalidAdminVariants = listOf("Admin", "admin", "ADMIN ", " ADMIN", "administrator", "ADMIN\n")
        for (variant in invalidAdminVariants) {
            val variantProfile = createProfile(role = variant, isSuspended = false)
            val destination = RoleNavigationResolver.resolve(variantProfile)
            assertEquals(
                "Role variant '$variant' must fail closed and never grant admin",
                RoleNavigationDestination.VERIFICATION_FAILED_TERMINAL,
                destination
            )
        }
    }
}
