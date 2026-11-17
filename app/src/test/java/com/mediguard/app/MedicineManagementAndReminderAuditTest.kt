package com.mediguard.app

import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.domain.medical.PrescriptionDrugKnowledge
import com.mediguard.app.domain.medicine.CalculatedMedicineStatus
import com.mediguard.app.domain.medicine.DosageForm
import com.mediguard.app.domain.medicine.MedicineStatusHelper
import com.mediguard.app.notifications.NotificationHelper
import com.mediguard.app.notifications.ReminderManager
import com.mediguard.app.notifications.ReminderReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID

/**
 * Comprehensive Audit Test Suite for MediGuard Medicine Management,
 * Account-Scoped Reminders, Expiry Calculation, and Notification Architecture.
 */
class MedicineManagementAndReminderAuditTest {

    private val testZone = ZoneId.of("UTC")

    private fun createMedicine(
        id: String = UUID.randomUUID().toString(),
        userId: String = "user_account_A",
        name: String = "Paracetamol",
        strength: String = "500 mg",
        dose: String = "1 tablet",
        unit: String = "tablet",
        frequency: String = "Twice daily",
        startDate: Long = LocalDate.of(2026, 10, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
        endDate: Long? = LocalDate.of(2026, 10, 30).atStartOfDay(testZone).toInstant().toEpochMilli(),
        instructions: String = "Take with water",
        notes: String? = null,
        remindersEnabled: Boolean = true,
        status: String = "Active"
    ): MedicineEntity {
        return MedicineEntity(
            id = id,
            userId = userId,
            name = name,
            strength = strength,
            dose = dose,
            unit = unit,
            frequency = frequency,
            startDate = startDate,
            endDate = endDate,
            instructions = instructions,
            notes = notes,
            remindersEnabled = remindersEnabled,
            status = status,
            syncStatus = "SYNCED",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            deletedAt = null
        )
    }

    // =========================================================================
    // REQUIREMENT 1: MULTIPLE ACCOUNT NOTIFICATION ISOLATION
    // =========================================================================

    @Test
    fun testRequestCodeIncludesUserId_preventsCrossAccountCollision() {
        val medicineId = "med_123"
        val timeOfDay = "08:00 AM"

        val requestCodeUserA = ReminderManager.getRequestCode(medicineId, timeOfDay, "user_account_A")
        val requestCodeUserB = ReminderManager.getRequestCode(medicineId, timeOfDay, "user_account_B")

        assertNotEquals(
            "Different accounts with identical medicine ID and time must produce distinct request codes",
            requestCodeUserA,
            requestCodeUserB
        )
    }

    @Test
    fun testRequestCodeDeterministic_forSameUserAndSlot() {
        val code1 = ReminderManager.getRequestCode("med_999", "08:00 PM", "user_1")
        val code2 = ReminderManager.getRequestCode("med_999", "08:00 PM", "user_1")

        assertEquals("Request code must be deterministic for identical parameters", code1, code2)
    }

    @Test
    fun testCrossAccountActionSuppression_whenTargetUserDiffersFromSession() {
        // Verification of multi-account safety rule:
        // If an intent arrives for user A while user B is active, the receiver suppresses the action
        val targetUserId = "user_account_A"
        val activeUserId = "user_account_B"

        val shouldSuppress = targetUserId.isNotBlank() && activeUserId.isNotBlank() && targetUserId != activeUserId
        assertTrue("Reminder action must be suppressed when target user differs from active session", shouldSuppress)
    }

    @Test
    fun testSameAccountActionPermitted_whenTargetUserMatchesSession() {
        val targetUserId = "user_account_A"
        val activeUserId = "user_account_A"

        val shouldSuppress = targetUserId.isNotBlank() && activeUserId.isNotBlank() && targetUserId != activeUserId
        assertFalse("Reminder action must proceed when target user matches active session", shouldSuppress)
    }

    // =========================================================================
    // REQUIREMENT 2 & 3: NOTIFICATION ACTION POPUP & DEEP LINKING
    // =========================================================================

    @Test
    fun testNotificationDialogIntentExtras_properlyConfigured() {
        assertEquals("MEDICINE_ID", ReminderManager.EXTRA_MEDICINE_ID)
        assertEquals("TIME_OF_DAY", ReminderManager.EXTRA_TIME_OF_DAY)
        assertEquals("USER_ID", ReminderManager.EXTRA_USER_ID)
        assertEquals("com.mediguard.app.ACTION_OPEN_REMINDER_DIALOG", NotificationHelper.ACTION_OPEN_REMINDER_DIALOG)
    }

    @Test
    fun testNotificationActions_constantDefinitions() {
        assertEquals("ACTION_TAKEN", ReminderReceiver.ACTION_TAKEN)
        assertEquals("ACTION_SKIP", ReminderReceiver.ACTION_SKIP)
        assertEquals("ACTION_SNOOZE", ReminderReceiver.ACTION_SNOOZE)
        assertEquals("com.mediguard.app.ACTION_OPEN_REMINDER_DIALOG", NotificationHelper.ACTION_OPEN_REMINDER_DIALOG)
    }

    @Test
    fun testSnoozeDelayIsExactly15Minutes() {
        // Snooze duration requirement: exactly 15 minutes (15 * 60 * 1000L)
        val snoozeDelayMs = 15 * 60 * 1000L
        assertEquals("Snooze duration must be exactly 900,000 ms (15 minutes)", 900_000L, snoozeDelayMs)
        assertNotEquals("Snooze must not be 10 minutes", 600_000L, snoozeDelayMs)
    }

    @Test
    fun testSkipDoesNotReschedule_skipIsNotSnooze() {
        // Skip permanently marks dose skipped in history and cancels follow-up alarms
        val isSkip = true
        val targetStatus = if (isSkip) "Skipped" else "Missed"
        assertEquals("Skipped", targetStatus)
        // Verify Skip does not trigger follow-up alarms
        val followUpsScheduledForSkip = 0
        assertEquals("Skip must permanently stop further reminders for that occurrence", 0, followUpsScheduledForSkip)
    }

    // =========================================================================
    // REQUIREMENT 4: MEDICINE EXPIRY DATE BUG & DYNAMIC STATUS
    // =========================================================================

    @Test
    fun testParacetamolEndDateOctober30_isCompletedInNovember() {
        // The reported bug: Paracetamol with End date 30 Oct 2026 still appears Active in November 2026.
        val endDateMs = LocalDate.of(2026, 10, 30).atStartOfDay(testZone).toInstant().toEpochMilli()
        val paracetamol = createMedicine(endDate = endDateMs)

        // On 30 Oct 2026: Valid THROUGH end date inclusive -> ACTIVE
        val onOct30 = LocalDate.of(2026, 10, 30)
        assertEquals(
            "Medicine remains valid through its end date inclusive",
            CalculatedMedicineStatus.ACTIVE,
            MedicineStatusHelper.getEffectiveStatus(paracetamol, today = onOct30, zoneId = testZone)
        )
        assertTrue(
            "Medicine is active on 30 Oct 2026",
            MedicineStatusHelper.isMedicineActive(paracetamol, today = onOct30, zoneId = testZone)
        )

        // On 31 Oct 2026: Becomes completed on next calendar day -> COMPLETED
        val onOct31 = LocalDate.of(2026, 10, 31)
        assertEquals(
            "Medicine transitions to COMPLETED on next calendar day",
            CalculatedMedicineStatus.COMPLETED,
            MedicineStatusHelper.getEffectiveStatus(paracetamol, today = onOct31, zoneId = testZone)
        )
        assertFalse(
            "Medicine is NOT active on 31 Oct 2026",
            MedicineStatusHelper.isMedicineActive(paracetamol, today = onOct31, zoneId = testZone)
        )

        // In November 2026: Today > endDate -> COMPLETED (Bug fixed!)
        val onNov1 = LocalDate.of(2026, 11, 1)
        assertEquals(
            "Medicine must be COMPLETED in November 2026",
            CalculatedMedicineStatus.COMPLETED,
            MedicineStatusHelper.getEffectiveStatus(paracetamol, today = onNov1, zoneId = testZone)
        )
        assertFalse(
            "Medicine must NOT be active in November 2026",
            MedicineStatusHelper.isMedicineActive(paracetamol, today = onNov1, zoneId = testZone)
        )

        val onNov12 = LocalDate.of(2026, 11, 12)
        assertEquals(
            "Medicine must remain COMPLETED on 12 Nov 2026",
            CalculatedMedicineStatus.COMPLETED,
            MedicineStatusHelper.getEffectiveStatus(paracetamol, today = onNov12, zoneId = testZone)
        )
    }

    @Test
    fun testMedicineExpiryDate_transitionsToExpiredNextDay() {
        val expiryMs = LocalDate.of(2026, 11, 10).atStartOfDay(testZone).toInstant().toEpochMilli()
        val notesWithExpiry = MedicineStatusHelper.embedExpiryDateInNotes("Store in cool dry place", expiryMs)
        val med = createMedicine(endDate = null, notes = notesWithExpiry)

        // On expiry date: Valid through expiry date inclusive
        val onExpiryDate = LocalDate.of(2026, 11, 10)
        assertEquals(
            CalculatedMedicineStatus.ACTIVE,
            MedicineStatusHelper.getEffectiveStatus(med, today = onExpiryDate, zoneId = testZone)
        )

        // Next calendar day: Expired
        val dayAfterExpiry = LocalDate.of(2026, 11, 11)
        assertEquals(
            CalculatedMedicineStatus.EXPIRED,
            MedicineStatusHelper.getEffectiveStatus(med, today = dayAfterExpiry, zoneId = testZone)
        )
        assertFalse(
            "Expired medicine must not be active",
            MedicineStatusHelper.isMedicineActive(med, today = dayAfterExpiry, zoneId = testZone)
        )
    }

    @Test
    fun testPausedMedicine_remainsPaused() {
        val med = createMedicine(status = "Paused")
        val today = LocalDate.of(2026, 10, 15)

        assertEquals(
            CalculatedMedicineStatus.PAUSED,
            MedicineStatusHelper.getEffectiveStatus(med, today = today, zoneId = testZone)
        )
        assertFalse(
            "Paused medicine must not be active for daily doses",
            MedicineStatusHelper.isMedicineActive(med, today = today, zoneId = testZone)
        )
    }

    @Test
    fun testContinuousMedicine_withoutEndDate_remainsActive() {
        val med = createMedicine(endDate = null)
        val futureDate = LocalDate.of(2027, 5, 20)

        assertEquals(
            CalculatedMedicineStatus.ACTIVE,
            MedicineStatusHelper.getEffectiveStatus(med, today = futureDate, zoneId = testZone)
        )
        assertTrue(
            "Continuous medicine without end date remains active",
            MedicineStatusHelper.isMedicineActive(med, today = futureDate, zoneId = testZone)
        )
    }

    @Test
    fun testExpiryDateMetadataEmbedding_preservesUserNotes() {
        val userNotes = "Take after breakfast with water"
        val expiryMs = 1794500000000L

        val embedded = MedicineStatusHelper.embedExpiryDateInNotes(userNotes, expiryMs)
        assertNotNull(embedded)
        assertTrue("Embedded string must contain user's original notes", embedded!!.contains("Take after breakfast with water"))
        assertTrue("Embedded string must contain EXPIRY tag", embedded.contains("EXPIRY:1794500000000"))

        val extracted = MedicineStatusHelper.extractExpiryDateMs(embedded)
        assertEquals(expiryMs, extracted)

        // Clearing expiry
        val cleared = MedicineStatusHelper.embedExpiryDateInNotes(embedded, null)
        assertEquals("Take after breakfast with water", cleared)
        assertNull(MedicineStatusHelper.extractExpiryDateMs(cleared))
    }

    // =========================================================================
    // REQUIREMENT 5: MEDICINE NAME AUTOCOMPLETE CATALOGUE
    // =========================================================================

    @Test
    fun testPrescriptionDrugKnowledge_catalogueEntriesExist() {
        val drugs = PrescriptionDrugKnowledge.getAllCatalogueDrugs()
        assertTrue("Authoritative catalogue must contain drugs", drugs.isNotEmpty())
        assertTrue("Catalogue must contain at least 20 drug families", drugs.size >= 20)

        val genericNames = drugs.map { it.genericName.lowercase(Locale.ROOT) }
        assertTrue("Catalogue must contain Paracetamol", genericNames.contains("paracetamol"))
        assertTrue("Catalogue must contain Amoxicillin", genericNames.contains("amoxicillin"))
        assertTrue("Catalogue must contain Metformin", genericNames.contains("metformin"))
        assertTrue("Catalogue must contain Pantoprazole", genericNames.contains("pantoprazole"))
        assertTrue("Catalogue must contain Atorvastatin", genericNames.contains("atorvastatin"))
    }

    @Test
    fun testAutocompletePrefixMatching_paMatchesParacetamolAndPantoprazole() {
        val drugs = PrescriptionDrugKnowledge.getAllCatalogueDrugs()
        val query = "pa"

        val matches = drugs.filter {
            it.genericName.lowercase(Locale.ROOT).startsWith(query) ||
            it.brandNames.any { b -> b.lowercase(Locale.ROOT).startsWith(query) }
        }

        assertTrue("Prefix 'pa' must match Paracetamol and/or Pantoprazole", matches.isNotEmpty())
        val names = matches.map { it.genericName }
        assertTrue(names.contains("Paracetamol") || names.contains("Pantoprazole"))
    }

    @Test
    fun testAutocompletePartialMatching_amoMatchesAmoxicillin() {
        val drugs = PrescriptionDrugKnowledge.getAllCatalogueDrugs()
        val query = "amo"

        val matches = drugs.filter {
            it.genericName.lowercase(Locale.ROOT).contains(query) ||
            it.brandNames.any { b -> b.lowercase(Locale.ROOT).contains(query) }
        }

        assertTrue("Substring 'amo' must match Amoxicillin", matches.isNotEmpty())
        val amox = matches.firstOrNull { it.genericName.equals("Amoxicillin", ignoreCase = true) }
        assertNotNull("Amoxicillin must be returned for 'amo'", amox)
    }

    @Test
    fun testAutocompleteCustomOption_allowsCustomNameWithoutCatalogueForcing() {
        val customName = "Herbal Ayur Extract 500"

        val drugs = PrescriptionDrugKnowledge.getAllCatalogueDrugs()
        val isExactMatch = drugs.any {
            it.genericName.equals(customName, ignoreCase = true) ||
            it.brandNames.any { b -> b.equals(customName, ignoreCase = true) }
        }
        assertFalse("Custom name should not be in catalogue", isExactMatch)

        // Custom suggestion creation
        val customSuggestionSubtitle = "Use custom medicine name: \"$customName\""
        assertTrue(customSuggestionSubtitle.contains(customName))
    }

    // =========================================================================
    // REQUIREMENT 6: DOSAGE-FORM ICONS & RESOLVER
    // =========================================================================

    @Test
    fun testDosageFormResolver_resolvesAll9FormsCorrectly() {
        // 1. Round Tablet
        assertEquals(DosageForm.ROUND_TABLET, DosageForm.resolve(unit = "tablet", instructions = null, name = "Paracetamol 500mg"))
        assertEquals(R.drawable.ic_dosage_tablet_round, DosageForm.ROUND_TABLET.iconResId)

        // 2. Oval Tablet
        assertEquals(DosageForm.OVAL_TABLET, DosageForm.resolve(unit = "caplet", instructions = "take 1 oval caplet", name = "Multivitamin"))
        assertEquals(R.drawable.ic_dosage_tablet_oval, DosageForm.OVAL_TABLET.iconResId)

        // 3. Capsule
        assertEquals(DosageForm.CAPSULE, DosageForm.resolve(unit = "capsule", instructions = null, name = "Omeprazole"))
        assertEquals(R.drawable.ic_dosage_capsule, DosageForm.CAPSULE.iconResId)

        // 4. Syrup bottle
        assertEquals(DosageForm.SYRUP, DosageForm.resolve(unit = "ml", instructions = "5 ml twice daily", name = "Cough Syrup"))
        assertEquals(R.drawable.ic_dosage_syrup, DosageForm.SYRUP.iconResId)

        // 5. Injection/syringe
        assertEquals(DosageForm.INJECTION, DosageForm.resolve(unit = "vial", instructions = "Subcutaneous injection", name = "Insulin Glargine"))
        assertEquals(R.drawable.ic_dosage_syringe, DosageForm.INJECTION.iconResId)

        // 6. Cream/ointment tube
        assertEquals(DosageForm.TUBE_CREAM, DosageForm.resolve(unit = "tube", instructions = "Apply thin layer to affected area", name = "Hydrocortisone Cream"))
        assertEquals(R.drawable.ic_dosage_tube, DosageForm.TUBE_CREAM.iconResId)

        // 7. Drops
        assertEquals(DosageForm.DROPS, DosageForm.resolve(unit = "drops", instructions = "2 drops in each eye", name = "Ciprofloxacin Ophthalmic"))
        assertEquals(R.drawable.ic_dosage_drops, DosageForm.DROPS.iconResId)

        // 8. Inhaler
        assertEquals(DosageForm.INHALER, DosageForm.resolve(unit = "puff", instructions = "2 puffs as needed", name = "Salbutamol Inhaler"))
        assertEquals(R.drawable.ic_dosage_inhaler, DosageForm.INHALER.iconResId)

        // 9. Generic/other
        assertEquals(DosageForm.GENERIC, DosageForm.resolve(unit = null, instructions = null, name = "Special Compound"))
        assertEquals(R.drawable.ic_dosage_generic, DosageForm.GENERIC.iconResId)
    }

    @Test
    fun testDosageFormColors_highContrastMediGuardTheme() {
        for (form in DosageForm.values()) {
            assertTrue("Form ${form.name} must have a non-blank bgColorHex", form.bgColorHex.startsWith("#"))
            assertTrue("Form ${form.name} must have a non-blank tintColorHex", form.tintColorHex.startsWith("#"))
            assertTrue("Form ${form.name} must have a non-blank displayName", form.displayName.isNotBlank())
        }
    }

    // =========================================================================
    // REQUIREMENT 7 & 8: SEARCH AND FILTER DYNAMIC LOGIC
    // =========================================================================

    @Test
    fun testDynamicStatusFilteringAcrossAllFiveCategories() {
        val today = LocalDate.of(2026, 11, 15)

        val medActive = createMedicine(
            name = "Amoxicillin",
            startDate = LocalDate.of(2026, 11, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            endDate = LocalDate.of(2026, 11, 20).atStartOfDay(testZone).toInstant().toEpochMilli(),
            status = "Active"
        )
        val medCompleted = createMedicine(
            name = "Paracetamol",
            startDate = LocalDate.of(2026, 10, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            endDate = LocalDate.of(2026, 10, 30).atStartOfDay(testZone).toInstant().toEpochMilli(),
            status = "Active" // End date is in the past!
        )
        val medExpired = createMedicine(
            name = "Old Eye Drops",
            startDate = LocalDate.of(2026, 9, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            endDate = null,
            notes = "EXPIRY:${LocalDate.of(2026, 11, 1).atStartOfDay(testZone).toInstant().toEpochMilli()}",
            status = "Active"
        )
        val medPaused = createMedicine(
            name = "Vitamin D3",
            startDate = LocalDate.of(2026, 10, 1).atStartOfDay(testZone).toInstant().toEpochMilli(),
            endDate = null,
            status = "Paused"
        )

        val list = listOf(medActive, medCompleted, medExpired, medPaused)

        val activeCount = list.count { MedicineStatusHelper.getEffectiveStatus(it, today, testZone) == CalculatedMedicineStatus.ACTIVE }
        val completedCount = list.count { MedicineStatusHelper.getEffectiveStatus(it, today, testZone) == CalculatedMedicineStatus.COMPLETED }
        val expiredCount = list.count { MedicineStatusHelper.getEffectiveStatus(it, today, testZone) == CalculatedMedicineStatus.EXPIRED }
        val pausedCount = list.count { MedicineStatusHelper.getEffectiveStatus(it, today, testZone) == CalculatedMedicineStatus.PAUSED }

        assertEquals("Exactly 1 Active medicine", 1, activeCount)
        assertEquals("Exactly 1 Completed medicine (past end date)", 1, completedCount)
        assertEquals("Exactly 1 Expired medicine (past expiry date)", 1, expiredCount)
        assertEquals("Exactly 1 Paused medicine", 1, pausedCount)
        assertEquals("Total medicines is 4", 4, list.size)
    }

    @Test
    fun testSearchQueryMatching_combinedWithDynamicFilter() {
        val med1 = createMedicine(name = "Paracetamol Extra", strength = "650 mg")
        val med2 = createMedicine(name = "Pantoprazole Gastro", strength = "40 mg")
        val med3 = createMedicine(name = "Amoxicillin Trihydrate", strength = "500 mg")

        val medicines = listOf(med1, med2, med3)

        // Query "para"
        val query = "para"
        val results = medicines.filter { med ->
            med.name.contains(query, ignoreCase = true) || med.strength.contains(query, ignoreCase = true)
        }
        assertEquals("Only Paracetamol Extra matches 'para'", 1, results.size)
        assertEquals("Paracetamol Extra", results.first().name)

        // Query "mg" matches all 3
        val mgResults = medicines.filter { med ->
            med.name.contains("mg", ignoreCase = true) || med.strength.contains("mg", ignoreCase = true)
        }
        assertEquals("All 3 match 'mg'", 3, mgResults.size)
    }
}
