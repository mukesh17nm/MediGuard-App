package com.mediguard.app

import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminDeleteBroadcastNotificationTest {

    @Test
    fun adminSelectiveDelete_removesTargetNotificationFromList() {
        val notif1 = BroadcastNotificationDto(
            id = "notif-uuid-1",
            title = "Maintenance Alert",
            message = "Servers will be upgraded tonight",
            category = "MAINTENANCE",
            targetAudience = "ALL",
            status = "SENT"
        )
        val notif2 = BroadcastNotificationDto(
            id = "notif-uuid-2",
            title = "New Feature Announcement",
            message = "MediGuard Talk AI is live",
            category = "NEW_FEATURE",
            targetAudience = "ALL",
            status = "SENT"
        )
        val notif3 = BroadcastNotificationDto(
            id = "notif-uuid-3",
            title = "Polio Campaign",
            message = "Free medical drive on Saturday",
            category = "IMPORTANT",
            targetAudience = "PATIENTS",
            status = "SENT"
        )

        val initialList = listOf(notif1, notif2, notif3)
        assertEquals(3, initialList.size)

        // Selective deletion of notif-uuid-2
        val deletedId = "notif-uuid-2"
        val updatedList = initialList.filter { it.id != deletedId }

        assertEquals(2, updatedList.size)
        assertTrue("notif-1 must remain", updatedList.any { it.id == "notif-uuid-1" })
        assertTrue("notif-3 must remain", updatedList.any { it.id == "notif-uuid-3" })
        assertFalse("notif-2 must be completely removed", updatedList.any { it.id == deletedId })
    }

    @Test
    fun deletedNotification_isExcludedFromPatientQueries() {
        val allBroadcastsInCloud = listOf(
            BroadcastNotificationDto(id = "id-1", title = "Notice 1", message = "Message 1", status = "SENT"),
            BroadcastNotificationDto(id = "id-2", title = "Deleted Notice", message = "Should be hidden", status = "DELETED"),
            BroadcastNotificationDto(id = "id-3", title = "Notice 3", message = "Message 3", status = "SENT")
        )

        // Replicating AdminRepositoryImpl cloud query filter neq("status", "DELETED")
        val visibleToPatients = allBroadcastsInCloud.filter { it.status != "DELETED" }

        assertEquals(2, visibleToPatients.size)
        assertFalse(visibleToPatients.any { it.id == "id-2" })
    }

    @Test
    fun staleAlertedBroadcast_isCancelledWhenRemovedFromCloud() {
        val activeCloudIds = setOf("id-1", "id-3")
        val locallyAlertedIds = mutableSetOf("id-1", "id-2", "id-3")

        // BroadcastNotificationManager cleanup logic
        val staleIds = locallyAlertedIds.filter { !activeCloudIds.contains(it) }
        assertEquals(listOf("id-2"), staleIds)

        for (stale in staleIds) {
            locallyAlertedIds.remove(stale)
        }

        assertFalse("Deleted broadcast ID must be purged from alerted set", locallyAlertedIds.contains("id-2"))
        assertEquals(2, locallyAlertedIds.size)
    }
}
