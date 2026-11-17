package com.mediguard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateAndNotificationBadgeTest {

    // 1. Version Comparison Logic Test
    private fun isVersionNewer(remoteVersion: String, currentVersion: String): Boolean {
        val cleanRemote = remoteVersion.trim().removePrefix("v").removePrefix("V")
        val cleanCurrent = currentVersion.trim().removePrefix("v").removePrefix("V")

        val remoteParts = cleanRemote.split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = cleanCurrent.split(".").mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    @Test
    fun versionComparison_correctlyIdentifiesNewerVersions() {
        assertTrue("v1.2.0 should be newer than 1.0", isVersionNewer("v1.2.0", "1.0"))
        assertTrue("1.2.1 should be newer than 1.2.0", isVersionNewer("1.2.1", "1.2.0"))
        assertTrue("2.0.0 should be newer than 1.9.9", isVersionNewer("2.0.0", "1.9.9"))
        assertFalse("1.0 should NOT be newer than 1.0", isVersionNewer("1.0", "1.0"))
        assertFalse("1.0 should NOT be newer than 1.2.0", isVersionNewer("1.0", "1.2.0"))
        assertFalse("v1.2.0 should NOT be newer than 1.2.0", isVersionNewer("v1.2.0", "1.2.0"))
    }

    // 2. Notification Badge Display Format Test
    private fun formatBadge(count: Long): Pair<Boolean, String> {
        return if (count > 0) {
            true to if (count > 99) "99+" else if (count == 1L) "+1" else count.toString()
        } else {
            false to ""
        }
    }

    @Test
    fun notificationBadge_formatsCorrectly() {
        val (visible0, text0) = formatBadge(0L)
        assertFalse("Badge must be hidden when count is 0", visible0)
        assertEquals("", text0)

        val (visible1, text1) = formatBadge(1L)
        assertTrue(visible1)
        assertEquals("+1", text1)

        val (visible5, text5) = formatBadge(5L)
        assertTrue(visible5)
        assertEquals("5", text5)

        val (visible100, text100) = formatBadge(100L)
        assertTrue(visible100)
        assertEquals("99+", text100)
    }

    // 3. Direct Message Recipient Name Resolver Test
    private fun resolveAudienceTag(audience: String, userNamesMap: Map<String, String>): String {
        val aud = audience.trim()
        return if (aud.startsWith("USER:", ignoreCase = true) ||
            (!aud.equals("ALL", ignoreCase = true) &&
             !aud.equals("PATIENTS", ignoreCase = true) &&
             !aud.equals("ADMINS", ignoreCase = true))) {
            val targetUserId = if (aud.startsWith("USER:", ignoreCase = true)) {
                aud.substring(5).trim()
            } else {
                aud
            }
            val recipientName = userNamesMap[targetUserId]
            if (!recipientName.isNullOrBlank()) {
                "👤 To: $recipientName"
            } else {
                "👤 Direct Message"
            }
        } else if (aud.equals("PATIENTS", ignoreCase = true)) {
            "👥 Patients Only"
        } else if (aud.equals("ADMINS", ignoreCase = true)) {
            "🛡️ Admins Only"
        } else {
            ""
        }
    }

    @Test
    fun recipientNameTag_displaysResolvedUserName() {
        val userMap = mapOf(
            "user-101" to "John Doe",
            "user-102" to "Jane Smith"
        )

        val tag1 = resolveAudienceTag("USER:user-101", userMap)
        assertEquals("👤 To: John Doe", tag1)

        val tag2 = resolveAudienceTag("USER:user-102", userMap)
        assertEquals("👤 To: Jane Smith", tag2)

        val tagUnknown = resolveAudienceTag("USER:unknown-id", userMap)
        assertEquals("👤 Direct Message", tagUnknown)

        val tagPatients = resolveAudienceTag("PATIENTS", userMap)
        assertEquals("👥 Patients Only", tagPatients)

        val tagAdmins = resolveAudienceTag("ADMINS", userMap)
        assertEquals("🛡️ Admins Only", tagAdmins)

        val tagAll = resolveAudienceTag("ALL", userMap)
        assertEquals("", tagAll)
    }

    // 4. Admin Target Audience 4-Option Selection and Deselect Test
    @Test
    fun adminTargetAudience_allowsSelectingAllFourOptionsAndDeselecting() {
        var currentSelectedId = 100 // 100 = All Users, 101 = Patients, 102 = Admins, 103 = Individual

        fun handleAudienceClick(clickedId: Int): Int {
            val targetId = if (clickedId == currentSelectedId && clickedId != 100) {
                100 // Tapping an already selected non-default option deselects back to All Users
            } else {
                clickedId
            }
            currentSelectedId = targetId
            return currentSelectedId
        }

        // Default
        assertEquals(100, currentSelectedId)

        // Select Patients Only
        assertEquals(101, handleAudienceClick(101))

        // Select Admins Only (Patients deselects)
        assertEquals(102, handleAudienceClick(102))

        // Select Specific User (Admins deselects)
        assertEquals(103, handleAudienceClick(103))

        // Tapping Specific User again deselects back to All Users!
        assertEquals(100, handleAudienceClick(103))

        // Select Patients again
        assertEquals(101, handleAudienceClick(101))

        // Select All Users explicitly (Patients deselects)
        assertEquals(100, handleAudienceClick(100))
    }

    // 5. Update Notification URL Extraction and Direct Browser Redirection Test
    @Test
    fun updateNotification_extractsUrlAndEnablesDirectBrowserRedirection() {
        fun extractUrl(text: String): String? {
            val regex = "(https?://[\\w\\d:#@%/;$()~_?\\+-=\\\\.&]+)".toRegex()
            return regex.find(text)?.value
        }

        val testMessageWithUrl = """
            A new version of MediGuard (v1.4.0) is available!
            Download and install now:
            https://lpjlysjhxmdpminrxumh.supabase.co/storage/v1/object/public/mediaguard-datasets/releases/MediGuard_v1.4.0_Universal_Release.apk
        """.trimIndent()

        val extracted = extractUrl(testMessageWithUrl)
        assertEquals(
            "https://lpjlysjhxmdpminrxumh.supabase.co/storage/v1/object/public/mediaguard-datasets/releases/MediGuard_v1.4.0_Universal_Release.apk",
            extracted
        )

        // Verify that update category triggers direct browser intent
        fun isUpdateCategory(category: String, title: String): Boolean {
            return category.equals("NEW_FEATURE", ignoreCase = true) ||
                   category.equals("APP_UPDATE", ignoreCase = true) ||
                   title.contains("Update", ignoreCase = true)
        }

        assertTrue(isUpdateCategory("NEW_FEATURE", "MediGuard Update"))
        assertTrue(isUpdateCategory("APP_UPDATE", "Critical Fix"))
        assertTrue(isUpdateCategory("GENERAL", "MediGuard v1.4.0 Update Available"))
        assertFalse(isUpdateCategory("GENERAL", "Happy Diwali"))
    }
}
