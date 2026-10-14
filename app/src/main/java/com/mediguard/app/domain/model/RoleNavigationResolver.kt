package com.mediguard.app.domain.model

import com.mediguard.app.data.remote.dto.ProfileDto

enum class RoleNavigationDestination {
    ADMIN_DASHBOARD,
    PATIENT_HOME,
    PATIENT_COMPLETE_PROFILE,
    ACCOUNT_SUSPENDED,
    VERIFICATION_FAILED_RETRY,
    VERIFICATION_FAILED_TERMINAL
}

object RoleNavigationResolver {

    /**
     * Resolves the navigation destination strictly from the authenticated user's server profile.
     * Never grants administrator access based on email address, local flag, or missing data.
     */
    fun resolve(
        profile: ProfileDto?,
        isNetworkError: Boolean = false,
        cachedPatientExists: Boolean = false
    ): RoleNavigationDestination {
        if (isNetworkError) {
            return if (cachedPatientExists) {
                // Allow offline access ONLY for previously verified regular patients
                RoleNavigationDestination.PATIENT_HOME
            } else {
                // Fail closed: never grant admin or unverified access offline
                RoleNavigationDestination.VERIFICATION_FAILED_RETRY
            }
        }

        if (profile == null) {
            // Missing server profile record: Fail closed
            return RoleNavigationDestination.VERIFICATION_FAILED_RETRY
        }

        if (profile.isSuspended == true) {
            // Block all normal app navigation and route to suspended view
            return RoleNavigationDestination.ACCOUNT_SUSPENDED
        }

        return when (profile.role) {
            "ADMIN" -> RoleNavigationDestination.ADMIN_DASHBOARD
            "USER" -> {
                val isComplete = !profile.phone.isNullOrBlank() && !profile.dob.isNullOrBlank()
                if (isComplete) {
                    RoleNavigationDestination.PATIENT_HOME
                } else {
                    RoleNavigationDestination.PATIENT_COMPLETE_PROFILE
                }
            }
            else -> {
                // Invalid or unassigned role: Fail closed
                RoleNavigationDestination.VERIFICATION_FAILED_TERMINAL
            }
        }
    }
}
