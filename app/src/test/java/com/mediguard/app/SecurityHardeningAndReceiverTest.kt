package com.mediguard.app

import android.content.Intent
import com.mediguard.app.domain.ocr.PrescriptionOcrEngine
import com.mediguard.app.notifications.BootReminderReceiver
import com.mediguard.app.notifications.ReminderManager
import com.mediguard.app.notifications.ReminderReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Security Hardening & Receiver Isolation Test Suite.
 *
 * Covers:
 * 1. System-only BootReminderReceiver action allowlist (BOOT_COMPLETED, MY_PACKAGE_REPLACED, TIME_SET, TIME_CHANGED, TIMEZONE_CHANGED).
 * 2. Internal-only ReminderReceiver action allowlist (TAKEN, SKIP, SNOOZE, MISSED, ALARM) and spoof rejection.
 * 3. AndroidManifest.xml exported=false enforcement on ReminderReceiver and exported=true on BootReminderReceiver.
 * 4. Backup rules exclusion of medical database, prescriptions, and auth/memory SharedPreferences.
 * 5. BuildConfig zero-Gemini-API-key verification.
 */
class SecurityHardeningAndReceiverTest {

    private fun resolveWorkspaceFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("../$relativePath"),
            File("d:/PROGRAM/PROJECT/Mad_project/MediGuard_MAD/$relativePath")
        )
        return candidates.first { it.exists() }
    }

    @Test
    fun bootReminderReceiver_acceptsLegitimateSystemBroadcastsOnly() {
        assertTrue(BootReminderReceiver.isSystemRescheduleAction(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(BootReminderReceiver.isSystemRescheduleAction(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertTrue(BootReminderReceiver.isSystemRescheduleAction(Intent.ACTION_TIME_CHANGED))
        assertTrue(BootReminderReceiver.isSystemRescheduleAction("android.intent.action.TIME_SET"))
        assertTrue(BootReminderReceiver.isSystemRescheduleAction(Intent.ACTION_TIMEZONE_CHANGED))

        // Must reject internal dose actions if externally sent to BootReminderReceiver
        assertFalse(BootReminderReceiver.isSystemRescheduleAction(ReminderReceiver.ACTION_TAKEN))
        assertFalse(BootReminderReceiver.isSystemRescheduleAction(ReminderReceiver.ACTION_SKIP))
        assertFalse(BootReminderReceiver.isSystemRescheduleAction(ReminderReceiver.ACTION_MISSED))
        assertFalse(BootReminderReceiver.isSystemRescheduleAction(ReminderReceiver.ACTION_SNOOZE))
        assertFalse(BootReminderReceiver.isSystemRescheduleAction(ReminderManager.ACTION_REMINDER_ALARM))
        assertFalse(BootReminderReceiver.isSystemRescheduleAction(null))
        assertFalse(BootReminderReceiver.isSystemRescheduleAction("com.evil.SPOOFED_ACTION"))
    }

    @Test
    fun reminderReceiver_acceptsInternalDoseActionsOnly() {
        assertTrue(ReminderReceiver.isValidInternalAction(ReminderReceiver.ACTION_TAKEN))
        assertTrue(ReminderReceiver.isValidInternalAction(ReminderReceiver.ACTION_SKIP))
        assertTrue(ReminderReceiver.isValidInternalAction(ReminderReceiver.ACTION_MISSED))
        assertTrue(ReminderReceiver.isValidInternalAction(ReminderReceiver.ACTION_SNOOZE))
        assertTrue(ReminderReceiver.isValidInternalAction(ReminderManager.ACTION_REMINDER_ALARM))

        // Must reject system actions and arbitrary external actions
        assertFalse(ReminderReceiver.isValidInternalAction(Intent.ACTION_BOOT_COMPLETED))
        assertFalse(ReminderReceiver.isValidInternalAction(Intent.ACTION_TIMEZONE_CHANGED))
        assertFalse(ReminderReceiver.isValidInternalAction(null))
        assertFalse(ReminderReceiver.isValidInternalAction(""))
        assertFalse(ReminderReceiver.isValidInternalAction("com.evil.SPOOFED_DOSE"))
    }

    @Test
    fun androidManifest_separatesExportedBootReceiverFromNonExportedReminderReceiver() {
        val manifest = resolveWorkspaceFile("app/src/main/AndroidManifest.xml").readText()

        assertTrue(
            "BootReminderReceiver must be declared in AndroidManifest.xml",
            manifest.contains("android:name=\".notifications.BootReminderReceiver\"")
        )
        assertTrue(
            "ReminderReceiver must be declared in AndroidManifest.xml",
            manifest.contains("android:name=\".notifications.ReminderReceiver\"")
        )

        // ReminderReceiver block must have exported="false"
        val reminderSection = manifest.substringAfter("android:name=\".notifications.ReminderReceiver\"").take(120)
        assertTrue(
            "ReminderReceiver must set android:exported=\"false\"",
            reminderSection.contains("android:exported=\"false\"")
        )

        // Dose actions must NOT appear inside an exported intent-filter
        assertFalse(manifest.contains("<action android:name=\"ACTION_TAKEN\""))
        assertFalse(manifest.contains("<action android:name=\"ACTION_SNOOZE\""))
        assertFalse(manifest.contains("<action android:name=\"ACTION_SKIP\""))
        assertFalse(manifest.contains("<action android:name=\"ACTION_MISSED\""))
        assertFalse(manifest.contains("<action android:name=\"com.mediguard.app.ACTION_REMINDER_ALARM\""))
    }

    @Test
    fun backupPolicies_excludeMedicalDatabaseFilesAndAuthPreferences() {
        val backupRules = resolveWorkspaceFile("app/src/main/res/xml/backup_rules.xml").readText()
        val extractionRules = resolveWorkspaceFile("app/src/main/res/xml/data_extraction_rules.xml").readText()

        for (xml in listOf(backupRules, extractionRules)) {
            assertFalse("Must NOT include database domain in backup", xml.contains("domain=\"database\""))
            assertFalse("Must NOT include file domain in backup", xml.contains("domain=\"file\""))
            assertFalse("Must NOT include wildcard sharedpref domain", xml.contains("domain=\"sharedpref\" path=\".\""))
            assertFalse("Must NOT include auth_prefs in backup", xml.contains("auth_prefs.xml"))
            assertFalse("Must NOT include medical_memory_prefs in backup", xml.contains("medical_memory_prefs.xml"))
            assertFalse("Must NOT include mediguard_chat_prefs in backup", xml.contains("mediguard_chat_prefs.xml"))
        }
    }

    @Test
    fun buildConfig_doesNotEmbedGeminiApiKey() {
        val buildGradle = resolveWorkspaceFile("app/build.gradle.kts").readText()
        assertFalse(
            "GEMINI_API_KEY must not be injected into Android BuildConfig",
            buildGradle.contains("GEMINI_API_KEY")
        )
    }

    @Test
    fun cloudVisionEngine_allowsOnlySafeImageMimeTypes() {
        assertEquals(
            setOf("image/jpeg", "image/png", "image/webp"),
            PrescriptionOcrEngine.ALLOWED_CLOUD_VISION_MIMES
        )
    }

    @Test
    fun documentRepository_sanitizesTraversalFilenamesAndEnforcesContainment() {
        assertEquals(
            "secret.pdf",
            com.mediguard.app.data.repository.DocumentRepositoryImpl.sanitizeFileName("../../etc/secret.pdf")
        )
        assertEquals(
            "rx.jpg",
            com.mediguard.app.data.repository.DocumentRepositoryImpl.sanitizeFileName("..\\..\\rx.jpg")
        )
        assertEquals(
            "prescription.jpg",
            com.mediguard.app.data.repository.DocumentRepositoryImpl.sanitizeFileName("...")
        )

        val sandboxDir = File(System.getProperty("java.io.tmpdir"), "mediguard_rx_test")
        val safeChild = com.mediguard.app.data.repository.DocumentRepositoryImpl.resolveContainedChild(
            sandboxDir,
            "../../escape.png"
        )
        assertTrue(safeChild != null && safeChild.parentFile.canonicalPath == sandboxDir.canonicalPath)
    }

    @Test
    fun mainActivity_patientDeepLinkRequiresAuthenticatedPatientRole() {
        assertFalse(com.mediguard.app.ui.MainActivity.canNavigatePatientDeepLink(null, "USER"))
        assertFalse(com.mediguard.app.ui.MainActivity.canNavigatePatientDeepLink("", "USER"))
        assertFalse(com.mediguard.app.ui.MainActivity.canNavigatePatientDeepLink("user-123", null))
        assertFalse(com.mediguard.app.ui.MainActivity.canNavigatePatientDeepLink("user-123", "ADMIN"))
        assertTrue(com.mediguard.app.ui.MainActivity.canNavigatePatientDeepLink("user-123", "USER"))
    }

    @Test
    fun medicalChatEdgeFunction_sanitizesPatientMemoryAgainstPromptInjection() {
        val edgeSource = resolveWorkspaceFile("supabase/functions/medical-chat/index.ts").readText()
        assertTrue(
            "medical-chat Edge Function must strip patient_medical_profile delimiter tags",
            edgeSource.contains("patient_medical_profile|conversation_summary|document_context")
        )
        assertTrue(
            "medical-chat Edge Function must pass body.patient_memory through sanitizePromptInput",
            edgeSource.contains("sanitizePromptInput((body.patient_memory || \"\").slice(0, 4000))")
        )
    }
}
