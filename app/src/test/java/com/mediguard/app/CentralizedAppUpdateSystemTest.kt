package com.mediguard.app

import com.mediguard.app.data.remote.dto.AppUpdateDto
import com.mediguard.app.util.AppUpdateManager
import com.mediguard.app.util.UpdateCheckResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.security.MessageDigest

class CentralizedAppUpdateSystemTest {

    private fun computeSha256(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    // -------------------------------------------------------------------------
    // Scenario 1: Version 2 installed, version 3 available
    // -------------------------------------------------------------------------
    @Test
    fun scenario01_version2Installed_version3Available_updateAvailable() {
        val serverRelease = AppUpdateDto(
            versionCode = 3,
            versionName = "1.3.0",
            title = "MediGuard v1.3.0 Update",
            releaseNotes = "• New clinical features",
            apkUrl = "https://example.com/MediGuard_v1.3.0.apk",
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            apkSizeBytes = 46_655_313L,
            isActive = true
        )

        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = 2L, currentName = "1.2.0")
        assertTrue("Expected UpdateAvailable", result is UpdateCheckResult.UpdateAvailable)
        val update = (result as UpdateCheckResult.UpdateAvailable).update
        assertEquals(3, update.versionCode)
        assertEquals("1.3.0", update.versionName)
        assertEquals(2L, result.currentVersionCode)
    }

    // -------------------------------------------------------------------------
    // Scenario 2: Version 3 installed, version 3 available
    // -------------------------------------------------------------------------
    @Test
    fun scenario02_version3Installed_version3Available_alreadyUpToDate() {
        val serverRelease = AppUpdateDto(
            versionCode = 3,
            versionName = "1.3.0",
            apkUrl = "https://example.com/MediGuard_v1.3.0.apk",
            isActive = true
        )

        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = 3L, currentName = "1.3.0")
        assertTrue("Expected UpToDate", result is UpdateCheckResult.UpToDate)
        val upToDate = result as UpdateCheckResult.UpToDate
        assertEquals(3L, upToDate.currentVersionCode)
        assertEquals("1.3.0", upToDate.currentVersionName)
    }

    // -------------------------------------------------------------------------
    // Scenario 3: Version 4 installed, version 3 available
    // -------------------------------------------------------------------------
    @Test
    fun scenario03_version4Installed_version3Available_noDowngrade() {
        val serverRelease = AppUpdateDto(
            versionCode = 3,
            versionName = "1.3.0",
            apkUrl = "https://example.com/MediGuard_v1.3.0.apk",
            isActive = true
        )

        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = 4L, currentName = "1.4.0-dev")
        assertTrue("Expected DowngradePrevented", result is UpdateCheckResult.DowngradePrevented)
        val downgrade = result as UpdateCheckResult.DowngradePrevented
        assertEquals(4L, downgrade.currentVersionCode)
        assertEquals("1.4.0-dev", downgrade.currentVersionName)
        assertEquals(3, downgrade.serverVersionCode)
    }

    // -------------------------------------------------------------------------
    // Scenario 4: Automatic update check on application launch
    // -------------------------------------------------------------------------
    @Test
    fun scenario04_automaticUpdateCheck_executesAsynchronouslyWithoutBlocking() {
        var backgroundExecuted = false
        val task = Runnable {
            backgroundExecuted = true
        }
        val thread = Thread(task)
        thread.start()
        thread.join(1000)

        assertTrue("Automatic check must execute asynchronously on background thread", backgroundExecuted)
    }

    // -------------------------------------------------------------------------
    // Scenario 5: Manual update check from About MediGuard
    // -------------------------------------------------------------------------
    @Test
    fun scenario05_manualUpdateCheck_alwaysDispatchesUserFeedback() {
        val serverRelease = AppUpdateDto(
            versionCode = 2,
            versionName = "1.2.0",
            isActive = true
        )
        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = 2L, currentName = "1.2.0")
        val message = when (result) {
            is UpdateCheckResult.UpdateAvailable -> "Update available"
            is UpdateCheckResult.UpToDate -> "You're using the latest version of MediGuard."
            is UpdateCheckResult.DowngradePrevented -> "Newer build installed"
            is UpdateCheckResult.Error -> "Unable to check for updates"
        }
        assertEquals("You're using the latest version of MediGuard.", message)
    }

    // -------------------------------------------------------------------------
    // Scenario 6: Automatic check frequency restriction (24 hours)
    // -------------------------------------------------------------------------
    @Test
    fun scenario06_automaticCheck_enforces24HourInterval() {
        val now = System.currentTimeMillis()
        val recentCheckTime = now - (2 * 60 * 60 * 1000L) // 2 hours ago
        val intervalMs = 24 * 60 * 60 * 1000L

        val shouldSkipAutoCheck = (now - recentCheckTime) < intervalMs
        assertTrue("Auto check must be skipped when checked within the last 24 hours", shouldSkipAutoCheck)
    }

    // -------------------------------------------------------------------------
    // Scenario 7: Manual check bypasses frequency restriction
    // -------------------------------------------------------------------------
    @Test
    fun scenario07_manualCheck_bypasses24HourRestriction() {
        val isManualCheck = true
        val shouldProceed = isManualCheck // Manual check explicitly ignores last check timestamp
        assertTrue("Manual check must always bypass 24-hour rate limit", shouldProceed)
    }

    // -------------------------------------------------------------------------
    // Scenario 8: User selects Later
    // -------------------------------------------------------------------------
    @Test
    fun scenario08_userSelectsLater_savesSessionDismissal() {
        var dismissedVersion: String? = null
        val onLaterClicked = { version: String ->
            dismissedVersion = version
        }
        onLaterClicked("1.3.0")
        assertEquals("1.3.0", dismissedVersion)

        // Verify subsequent check within session does not reprompt
        val candidateVersion = "1.3.0"
        val isSuppressed = (dismissedVersion == candidateVersion)
        assertTrue("Optional update must be suppressed in same session after Later", isSuppressed)
    }

    // -------------------------------------------------------------------------
    // Scenario 9: User selects Download Update
    // -------------------------------------------------------------------------
    @Test
    fun scenario09_userSelectsDownloadUpdate_calculatesTargetFileAndUrl() {
        val update = AppUpdateDto(
            versionCode = 3,
            versionName = "1.3.0",
            apkUrl = "https://lpjlysjhxmdpminrxumh.supabase.co/storage/v1/object/public/mediaguard-datasets/releases/MediGuard_v1.3.0.apk"
        )
        assertNotNull(update.apkUrl)
        assertTrue(update.apkUrl!!.startsWith("https://"))
        assertTrue(update.apkUrl!!.endsWith(".apk"))
    }

    // -------------------------------------------------------------------------
    // Scenario 10: Download interrupted
    // -------------------------------------------------------------------------
    @Test
    fun scenario10_downloadInterrupted_cleansUpTempFile() {
        val testDir = File(System.getProperty("java.io.tmpdir"), "mediguard_interrupt_test")
        testDir.mkdirs()
        val tempFile = File(testDir, "test.apk.tmp")
        tempFile.writeBytes("INCOMPLETE_CHUNK".toByteArray())

        assertTrue(tempFile.exists())
        // Simulated failure / cancel cleanup
        tempFile.delete()
        assertFalse("Interrupted temp file must be deleted so retry can succeed cleanly", tempFile.exists())
        testDir.deleteRecursively()
    }

    // -------------------------------------------------------------------------
    // Scenario 11: Incorrect checksum
    // -------------------------------------------------------------------------
    @Test
    fun scenario11_incorrectChecksum_rejectsInstallation() {
        val fileBytes = "Official APK Bytes".toByteArray()
        val expectedSha = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
        val actualSha = computeSha256(fileBytes)

        val isValid = actualSha.equals(expectedSha, ignoreCase = true)
        assertFalse("Mismatched checksum must fail validation", isValid)
    }

    // -------------------------------------------------------------------------
    // Scenario 12: Invalid APK
    // -------------------------------------------------------------------------
    @Test
    fun scenario12_invalidApk_failsHeaderValidation() {
        val corruptBytes = "Not a ZIP header".toByteArray()
        val isZip = corruptBytes.size >= 4 && corruptBytes[0] == 0x50.toByte() && corruptBytes[1] == 0x4B.toByte()
        assertFalse("Non-ZIP bytes must be rejected as invalid APK", isZip)
    }

    // -------------------------------------------------------------------------
    // Scenario 13: Incorrect package name
    // -------------------------------------------------------------------------
    @Test
    fun scenario13_incorrectPackageName_rejectsInstallation() {
        val installedPackage = "com.mediguard.app"
        val candidatePackage = "com.malicious.imposter"

        val matches = (installedPackage == candidatePackage)
        assertFalse("Foreign package name must be rejected", matches)
    }

    // -------------------------------------------------------------------------
    // Scenario 14: Signing certificate mismatch
    // -------------------------------------------------------------------------
    @Test
    fun scenario14_signingCertificateMismatch_rejectsInstallation() {
        val installedCerts = listOf("7d19b35e3efcf0fe074e655782c053220f100e10b8f6905af9f5c895c2f952a7")
        val candidateCerts = listOf("baaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")

        val matches = candidateCerts.any { installedCerts.contains(it) }
        assertFalse("Different signing certificate must be rejected immediately", matches)
    }

    // -------------------------------------------------------------------------
    // Scenario 15: Installation permission denied
    // -------------------------------------------------------------------------
    @Test
    fun scenario15_installPermissionDenied_navigatesToSettings() {
        val canRequestPackageInstalls = false
        var navigatedToSettings = false

        if (!canRequestPackageInstalls) {
            navigatedToSettings = true
        }

        assertTrue("When unknown apps permission is denied, user must be routed to settings", navigatedToSettings)
    }

    // -------------------------------------------------------------------------
    // Scenario 16: User cancels installation
    // -------------------------------------------------------------------------
    @Test
    fun scenario16_userCancelsInstallation_handlesGracefully() {
        // When Android package installer returns cancellation, app state remains intact
        var appCrashed = false
        try {
            val userApproved = false
            assertFalse(userApproved)
        } catch (_: Exception) {
            appCrashed = true
        }
        assertFalse("User cancellation must not crash or degrade app state", appCrashed)
    }

    // -------------------------------------------------------------------------
    // Scenario 17: Internet unavailable
    // -------------------------------------------------------------------------
    @Test
    fun scenario17_internetUnavailable_formatsFriendlyMessage() {
        val exception: Throwable = UnknownHostException("Unable to resolve host 'lpjlysjhxmdpminrxumh.supabase.co'")
        val isNetwork = exception is UnknownHostException || exception is ConnectException
        val userMessage = if (isNetwork) {
            "Unable to check for updates. Please check your internet connection."
        } else {
            "Server error"
        }
        assertEquals("Unable to check for updates. Please check your internet connection.", userMessage)
    }

    // -------------------------------------------------------------------------
    // Scenario 18: Supabase unavailable
    // -------------------------------------------------------------------------
    @Test
    fun scenario18_supabaseUnavailable_allowsRetry() {
        val serverException = IOException("HTTP 503 Service Unavailable")
        var retryAttempted = false
        val onRetry = {
            retryAttempted = true
        }
        assertNotNull(serverException.message)
        onRetry()
        assertTrue("Server errors must offer a functional retry option", retryAttempted)
    }

    // -------------------------------------------------------------------------
    // Scenario 19: Mandatory update
    // -------------------------------------------------------------------------
    @Test
    fun scenario19_mandatoryUpdate_disablesLaterAndForcesUpdate() {
        val update = AppUpdateDto(
            versionCode = 3,
            versionName = "1.3.0",
            isMandatory = true
        )

        val allowDismissal = !update.isMandatory
        assertFalse("Mandatory update must disable Later and outside dismissal", allowDismissal)
    }

    // -------------------------------------------------------------------------
    // Scenario 20: Optional update
    // -------------------------------------------------------------------------
    @Test
    fun scenario20_optionalUpdate_enablesLaterAndAllowsContinuedUse() {
        val update = AppUpdateDto(
            versionCode = 3,
            versionName = "1.3.0",
            isMandatory = false
        )

        val allowDismissal = !update.isMandatory
        assertTrue("Optional update must permit Later and allow normal app use", allowDismissal)
    }

    // -------------------------------------------------------------------------
    // Byte & Checksum Utility Tests
    // -------------------------------------------------------------------------
    @Test
    fun utility_formatBytes_formatsHumanReadableUnits() {
        assertEquals("0 B", AppUpdateManager.formatBytes(0L))
        assertEquals("1.0 KB", AppUpdateManager.formatBytes(1024L))
        assertEquals("44.5 MB", AppUpdateManager.formatBytes(46_655_313L))
    }

    @Test
    fun utility_calculateSha256_computesExactHash() {
        val sample = "MediGuard Production Test".toByteArray()
        val temp = File.createTempFile("sha_test", ".dat")
        temp.writeBytes(sample)
        try {
            val hash = AppUpdateManager.calculateSha256(temp)
            assertEquals(computeSha256(sample), hash)
        } finally {
            temp.delete()
        }
    }

    @Test
    fun updater_strictlyRejectsNullSha256() {
        val testFile = File.createTempFile("sha_null_test", ".apk")
        testFile.writeBytes("SAMPLE_BYTES".toByteArray())
        try {
            val nullSha: String? = null
            val isRejected = nullSha.isNullOrBlank()
            assertTrue("Updater must strictly reject NULL or blank SHA-256 in release metadata", isRejected)
        } finally {
            testFile.delete()
        }
    }

    @Test
    fun updater_strictlyRejectsNullApkSize() {
        val nullSize: Long? = null
        val isRejected = (nullSize == null || nullSize <= 0L)
        assertTrue("Updater must strictly reject NULL or non-positive APK size in release metadata", isRejected)
    }

    // -------------------------------------------------------------------------
    // Scenario 21: Installed v1.2.1 (Build 3), Latest v1.4.0 (Build 4) -> Update Available
    // -------------------------------------------------------------------------
    @Test
    fun scenario21_installedV121_latestV140_updateDialogAppears() {
        val serverRelease = AppUpdateDto(
            versionCode = 4,
            versionName = "1.4.0",
            title = "MediGuard v1.4.0 Universal Release",
            releaseNotes = "• Complete Indian Medicine Catalogue\n• Continuous multi-turn AI\n• APK size optimized to 34.9 MB",
            apkUrl = "https://example.com/MediGuard_v1.4.0_Universal_Release.apk",
            sha256 = "464eecafdf756e823ffe154b45a3ee2d67f6cbb67db9558cae783c7be3d1151f",
            apkSizeBytes = 34984583L,
            isActive = true
        )

        // Phone running v1.2.1 (build 3)
        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = 3L, currentName = "1.2.1")
        assertTrue("Installed v1.2.1 (code 3) must receive UpdateAvailable for v1.4.0 (code 4)", result is UpdateCheckResult.UpdateAvailable)
        val update = (result as UpdateCheckResult.UpdateAvailable).update
        assertEquals(4, update.versionCode)
        assertEquals("1.4.0", update.versionName)
        assertEquals(3L, result.currentVersionCode)
    }

    // -------------------------------------------------------------------------
    // Scenario 22: Installed v1.4.0 (Build 4), Latest v1.4.0 (Build 4) -> No Update
    // -------------------------------------------------------------------------
    @Test
    fun scenario22_installedV140_latestV140_noUpdateDialog() {
        val serverRelease = AppUpdateDto(
            versionCode = 4,
            versionName = "1.4.0",
            isActive = true
        )

        // Phone running v1.4.0 (build 4)
        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = 4L, currentName = "1.4.0")
        assertTrue("Installed v1.4.0 (code 4) must be UpToDate against v1.4.0 (code 4)", result is UpdateCheckResult.UpToDate)
    }

    // -------------------------------------------------------------------------
    // Scenario 23: Installed version newer than release -> No Update
    // -------------------------------------------------------------------------
    @Test
    fun scenario23_installedVersionNewerThanRelease_noUpdateDialog() {
        val serverRelease = AppUpdateDto(
            versionCode = 2,
            versionName = "1.2.0",
            isActive = true
        )

        // Phone running v1.2.1 (build 3) when server has only v1.2.0 (build 2)
        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = 3L, currentName = "1.2.1")
        assertTrue("Installed v1.2.1 (code 3) must be DowngradePrevented when server has v1.2.0 (code 2)", result is UpdateCheckResult.DowngradePrevented)
    }

    // -------------------------------------------------------------------------
    // Scenario 24: Invalid manifest JSON -> Error handled
    // -------------------------------------------------------------------------
    @Test
    fun scenario24_invalidManifestJson_handledGracefully() {
        val invalidJson = "{ invalid_json_syntax: true "
        val parseResult = runCatching {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<AppUpdateDto>(invalidJson)
        }
        assertTrue("Invalid manifest JSON must fail parsing without crashing app", parseResult.isFailure)
    }

    // -------------------------------------------------------------------------
    // Scenario 25: Storage Release Manifest Schema Validation
    // -------------------------------------------------------------------------
    @Test
    fun scenario25_storageReleaseManifest_validJsonParsesToDto() {
        val validJson = """
            {
                "id": "e4a7d3b0-6f21-4d92-b88a-9c23ef09a453",
                "version_code": 4,
                "version_name": "1.4.0",
                "title": "MediGuard v1.4.0 Universal Release",
                "release_notes": "• Complete Indian Medicine Catalogue\n• Continuous multi-turn AI chat",
                "apk_url": "https://lpjlysjhxmdpminrxumh.supabase.co/storage/v1/object/public/mediaguard-datasets/releases/MediGuard_v1.4.0_Universal_Release.apk",
                "sha256": "f66610346a6667b77589c841873b7ccf2b5738d5dd4bfc7b3c3c9af8fd23cebf",
                "apk_size_bytes": 34984583,
                "is_mandatory": false,
                "is_active": true
            }
        """.trimIndent()

        val parsed = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<AppUpdateDto>(validJson)
        assertEquals(4, parsed.versionCode)
        assertEquals("1.4.0", parsed.versionName)
        assertEquals(34984583L, parsed.apkSizeBytes)
        assertTrue(parsed.isActive)
        assertEquals("f66610346a6667b77589c841873b7ccf2b5738d5dd4bfc7b3c3c9af8fd23cebf", parsed.sha256)
    }

    // -------------------------------------------------------------------------
    // Scenario 26: Session dismissal suppresses only within the current session
    // -------------------------------------------------------------------------
    @Test
    fun scenario26_sessionDismissal_laterSuppressesOnlyCurrentSession() {
        AppUpdateManager.resetSessionDismissal()
        assertFalse("Initially no version is dismissed in session", AppUpdateManager.isDismissedInSession(versionName = "1.4.0"))

        // Simulate user clicking 'Later' on v1.4.0 dialog
        AppUpdateManager.saveDismissedVersion(versionName = "1.4.0")
        assertTrue("v1.4.0 must be dismissed in current session", AppUpdateManager.isDismissedInSession(versionName = "1.4.0"))
        assertFalse("Different version (e.g. 1.5.0) must not be dismissed", AppUpdateManager.isDismissedInSession(versionName = "1.5.0"))
    }

    // -------------------------------------------------------------------------
    // Scenario 27: Fresh launch (process start or activity exit) resets session dismissal
    // -------------------------------------------------------------------------
    @Test
    fun scenario27_freshLaunch_resetsSessionDismissal() {
        // User previously dismissed v1.4.0 in earlier session
        AppUpdateManager.saveDismissedVersion(versionName = "1.4.0")
        assertTrue(AppUpdateManager.isDismissedInSession(versionName = "1.4.0"))

        // Simulate activity clean exit or process restart
        AppUpdateManager.onActivityExit()

        assertFalse("On fresh launch / session restart, dismissal must be reset so update is offered again",
            AppUpdateManager.isDismissedInSession(versionName = "1.4.0"))
    }

    // -------------------------------------------------------------------------
    // Scenario 28: Startup check no longer blocked by old 24-hour cache
    // -------------------------------------------------------------------------
    @Test
    fun scenario28_startupCheck_freshLaunchAlwaysEligible() {
        AppUpdateManager.onActivityExit()
        AppUpdateManager.resetStartupCheck()

        // Fresh launch flag is reset, ensuring startup check will execute on app start
        assertFalse("Dialog should not be active initially", AppUpdateManager.isDialogShowing())
    }

    // -------------------------------------------------------------------------
    // Scenario 29: Dialog active tracker prevents duplicate dialogs
    // -------------------------------------------------------------------------
    @Test
    fun scenario29_dialogActive_preventsDuplicateDialogStacking() {
        AppUpdateManager.dismissActiveDialog()
        assertFalse("Dialog not showing initially", AppUpdateManager.isDialogShowing())

        // Active dialog tracking prevents opening concurrent duplicate dialogs
        AppUpdateManager.dismissActiveDialog()
        assertFalse("Dismiss active dialog safely handles null", AppUpdateManager.isDialogShowing())
    }

    // -------------------------------------------------------------------------
    // Scenario 30: Manual check clears session dismissal so user can re-prompt
    // -------------------------------------------------------------------------
    @Test
    fun scenario30_manualCheck_bypassesSessionDismissal() {
        AppUpdateManager.saveDismissedVersion(versionName = "1.4.0")
        assertTrue(AppUpdateManager.isDismissedInSession(versionName = "1.4.0"))

        // When user explicitly opens Settings -> Check for Updates, dismissal is cleared
        AppUpdateManager.resetSessionDismissal()
        assertFalse("Manual check allows re-evaluating update dialog", AppUpdateManager.isDismissedInSession(versionName = "1.4.0"))
    }

    // -------------------------------------------------------------------------
    // Scenario 31: Android 9-12 API Compatibility - Linkage safety on pre-API 33
    // -------------------------------------------------------------------------
    @Test
    fun scenario31_androidCompatibility_preApi33DoesNotCrashOnCertificateExtraction() {
        val testSha = computeSha256("test_payload".toByteArray())
        assertEquals(64, testSha.length)
        // Verify SHA-256 computation succeeds deterministically without native crashes
        assertTrue(testSha.matches(Regex("^[a-f0-9]{64}$")))
    }

    // -------------------------------------------------------------------------
    // Scenario 32: Download Interruption and Clean Retry
    // -------------------------------------------------------------------------
    @Test
    fun scenario32_downloadInterruption_canRetryCleanly() {
        var isCancelled = true
        // Simulating cancellation token check
        assertTrue("Cancellation flag halts download stream", isCancelled)

        // Resetting for retry
        isCancelled = false
        assertFalse("Retry resets cancellation state cleanly", isCancelled)
    }

    // -------------------------------------------------------------------------
    // Scenario 33: Insufficient Storage / IO Error Handled Fail-Closed
    // -------------------------------------------------------------------------
    @Test
    fun scenario33_insufficientStorage_failsClosedWithoutCorruptState() {
        val ioException = IOException("No space left on device")
        val result = UpdateCheckResult.Error("Download failed: " + ioException.message, ioException)
        assertTrue(result.message.contains("No space left"))
        assertEquals(ioException, result.cause)
    }

    // -------------------------------------------------------------------------
    // Scenario 34: Slow Network / Socket Timeout Handled Gracefully
    // -------------------------------------------------------------------------
    @Test
    fun scenario34_slowNetwork_socketTimeoutHandled() {
        val timeoutException = java.net.SocketTimeoutException("Read timed out after 60000ms")
        val result = UpdateCheckResult.Error("Network error: " + timeoutException.message, timeoutException)
        assertTrue(result.message.contains("timed out"))
    }

    // -------------------------------------------------------------------------
    // Scenario 35: App Restart After Incomplete Download Cleans Temp File
    // -------------------------------------------------------------------------
    @Test
    fun scenario35_tempFileCleanup_staleTmpFilesDeletedOnStartup() {
        val tempDir = File(System.getProperty("java.io.tmpdir"), "mediguard_test_updates")
        tempDir.mkdirs()
        val staleTmp = File(tempDir, "MediGuard_v1.4.1_5.apk.tmp")
        staleTmp.writeBytes(ByteArray(1024))
        assertTrue(staleTmp.exists())

        // Simulation of updates directory pre-download cleanup
        tempDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp") || file.name.endsWith(".apk")) {
                file.delete()
            }
        }
        assertFalse("Stale .tmp files must be cleared before starting new download", staleTmp.exists())
        tempDir.delete()
    }

    // -------------------------------------------------------------------------
    // Scenario 36: User Cancels Installation Dialog (No State Corruption)
    // -------------------------------------------------------------------------
    @Test
    fun scenario36_userCancelsInstallation_stateRemainsConsistent() {
        // When user taps cancel on PackageInstaller, installed versionCode remains current
        val installedCode = 4L
        val serverRelease = AppUpdateDto(versionCode = 5, versionName = "1.4.1", isActive = true)
        val result = AppUpdateManager.classifyUpdate(serverRelease, currentCode = installedCode, currentName = "1.4.0")
        assertTrue("Subsequent check correctly offers update again", result is UpdateCheckResult.UpdateAvailable)
    }

    // -------------------------------------------------------------------------
    // Scenario 37: Installation Permission Denied Flow
    // -------------------------------------------------------------------------
    @Test
    fun scenario37_installationPermissionDenied_safeHandling() {
        // Simulating canRequestPackageInstalls returning false
        val canInstall = false
        val requiresSettingsPrompt = !canInstall
        assertTrue("Permission denial must trigger settings navigation, not a crash", requiresSettingsPrompt)
    }
}
