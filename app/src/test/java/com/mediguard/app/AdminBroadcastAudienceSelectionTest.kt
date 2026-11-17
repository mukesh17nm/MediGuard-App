package com.mediguard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit test validating mutual exclusion and deselect logic for Admin broadcast target audiences.
 * Ensures that selecting one audience deselects all others, tapping an already selected
 * audience deselects it back to ALL, and preselected user arguments properly deselect ALL.
 */
class AdminBroadcastAudienceSelectionTest {

    enum class AudienceOption {
        ALL,
        PATIENTS,
        ADMINS,
        INDIVIDUAL
    }

    class AudienceStateManager(initialOption: AudienceOption = AudienceOption.ALL) {
        var currentSelection: AudienceOption = initialOption
            private set

        fun handleAudienceClick(clicked: AudienceOption) {
            // Tapping an already selected non-default audience toggles/deselects back to ALL
            currentSelection = if (clicked == currentSelection && clicked != AudienceOption.ALL) {
                AudienceOption.ALL
            } else {
                clicked
            }
        }

        fun selectAudience(option: AudienceOption) {
            currentSelection = option
        }

        fun isIndividualPickerVisible(): Boolean {
            return currentSelection == AudienceOption.INDIVIDUAL
        }

        fun resolveAudiencePayload(targetUserId: String?): Pair<String, String> {
            return when (currentSelection) {
                AudienceOption.INDIVIDUAL -> {
                    require(!targetUserId.isNullOrBlank()) { "Please select a recipient patient" }
                    "USER:$targetUserId" to "Specific User"
                }
                AudienceOption.PATIENTS -> "PATIENTS" to "All Patients"
                AudienceOption.ADMINS -> "ADMINS" to "All Admins"
                AudienceOption.ALL -> "ALL" to "All Users"
            }
        }
    }

    @Test
    fun defaultState_onlyAllUsersIsSelected() {
        val manager = AudienceStateManager()
        assertEquals(AudienceOption.ALL, manager.currentSelection)
        assertFalse(manager.isIndividualPickerVisible())
    }

    @Test
    fun selectingPatients_deselectsAllUsers() {
        val manager = AudienceStateManager()
        manager.handleAudienceClick(AudienceOption.PATIENTS)

        assertEquals(AudienceOption.PATIENTS, manager.currentSelection)
        assertFalse(manager.isIndividualPickerVisible())
    }

    @Test
    fun selectingAdmins_deselectsPatients() {
        val manager = AudienceStateManager()
        manager.handleAudienceClick(AudienceOption.PATIENTS)
        assertEquals(AudienceOption.PATIENTS, manager.currentSelection)

        manager.handleAudienceClick(AudienceOption.ADMINS)
        assertEquals(AudienceOption.ADMINS, manager.currentSelection)
        assertFalse(manager.isIndividualPickerVisible())
    }

    @Test
    fun selectingIndividual_showsPickerAndDeselectsPrevious() {
        val manager = AudienceStateManager()
        manager.handleAudienceClick(AudienceOption.INDIVIDUAL)

        assertEquals(AudienceOption.INDIVIDUAL, manager.currentSelection)
        assertTrue(manager.isIndividualPickerVisible())
    }

    @Test
    fun tappingIndividualAgain_deselectsBackToAllUsers() {
        val manager = AudienceStateManager()
        // First tap: Selects INDIVIDUAL
        manager.handleAudienceClick(AudienceOption.INDIVIDUAL)
        assertEquals(AudienceOption.INDIVIDUAL, manager.currentSelection)
        assertTrue(manager.isIndividualPickerVisible())

        // Second tap: Deselects back to ALL
        manager.handleAudienceClick(AudienceOption.INDIVIDUAL)
        assertEquals(AudienceOption.ALL, manager.currentSelection)
        assertFalse("Picker must be hidden when deselected back to ALL", manager.isIndividualPickerVisible())
    }

    @Test
    fun tappingPatientsAgain_deselectsBackToAllUsers() {
        val manager = AudienceStateManager()
        manager.handleAudienceClick(AudienceOption.PATIENTS)
        assertEquals(AudienceOption.PATIENTS, manager.currentSelection)

        // Second tap deselects
        manager.handleAudienceClick(AudienceOption.PATIENTS)
        assertEquals(AudienceOption.ALL, manager.currentSelection)
    }

    @Test
    fun tappingAdminsAgain_deselectsBackToAllUsers() {
        val manager = AudienceStateManager()
        manager.handleAudienceClick(AudienceOption.ADMINS)
        assertEquals(AudienceOption.ADMINS, manager.currentSelection)

        // Second tap deselects
        manager.handleAudienceClick(AudienceOption.ADMINS)
        assertEquals(AudienceOption.ALL, manager.currentSelection)
    }

    @Test
    fun tappingAllUsersWhenAlreadySelected_remainsAllUsers() {
        val manager = AudienceStateManager()
        manager.handleAudienceClick(AudienceOption.ALL)
        assertEquals(AudienceOption.ALL, manager.currentSelection)
    }

    @Test
    fun preselectedUserArgument_setsIndividualAndDeselectsAll() {
        val manager = AudienceStateManager()
        // Simulate navigation from AdminUserDetailsFragment with targetUserId
        manager.selectAudience(AudienceOption.INDIVIDUAL)

        assertEquals(AudienceOption.INDIVIDUAL, manager.currentSelection)
        assertTrue(manager.isIndividualPickerVisible())

        val (audienceKey, _) = manager.resolveAudiencePayload("user-abc-123")
        assertEquals("USER:user-abc-123", audienceKey)
    }

    @Test(expected = IllegalArgumentException::class)
    fun individualAudience_requiresValidTargetUserId() {
        val manager = AudienceStateManager()
        manager.selectAudience(AudienceOption.INDIVIDUAL)
        manager.resolveAudiencePayload(null)
    }

    @Test
    fun switchingAwayFromIndividual_hidesPicker() {
        val manager = AudienceStateManager()
        manager.selectAudience(AudienceOption.INDIVIDUAL)
        assertTrue(manager.isIndividualPickerVisible())

        // Admin switches to Patients Only
        manager.handleAudienceClick(AudienceOption.PATIENTS)
        assertEquals(AudienceOption.PATIENTS, manager.currentSelection)
        assertFalse(manager.isIndividualPickerVisible())
    }
}
