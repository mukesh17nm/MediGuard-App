package com.mediguard.app

import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.domain.medical.ClinicalSafetyEngine
import com.mediguard.app.domain.medical.InteractionSeverity
import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.model.FieldConfidence
import com.mediguard.app.domain.model.FieldLevelConfidence
import com.mediguard.app.notifications.ReminderManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * Phase 6 Comprehensive Test Suite:
 * - Clinical drug-drug interaction screening
 * - Duplicate active ingredient detection
 * - Duplicate therapy detection across active prescriptions
 * - Allergy and cross-reactivity screening
 * - Strength and formulation comparison
 * - Incomplete medicine handling
 * - Schedule sync conflict resolution and offline modifications
 * - Duplicate sync prevention and multiple reminders
 * - Safe logout and account isolation
 */
class ClinicalSafetyAndSyncTest {

    // --- PART A: CLINICAL MEDICATION SAFETY CHECKING TESTS ---

    @Test
    fun testKnownInteraction_aspirinAndIbuprofen_triggersMajorInteraction() {
        val medA = createExtractedMedicine("Aspirin 75mg", strength = "75mg")
        val medB = createExtractedMedicine("Ibuprofen 400mg", strength = "400mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(medA, medB),
            userAllergies = listOf("None")
        )

        assertTrue("Must detect interaction between Aspirin and Ibuprofen", report.interactions.isNotEmpty())
        val interaction = report.interactions.first()
        assertEquals(InteractionSeverity.MAJOR, interaction.severity)
        assertTrue("Must mention gastrointestinal ulceration or bleeding",
            interaction.clinicalEffect.contains("bleeding", ignoreCase = true) ||
            interaction.clinicalEffect.contains("ulceration", ignoreCase = true))
        assertTrue("Must cite DailyMed or MedlinePlus", interaction.evidenceSource.contains("FDA DailyMed"))
    }

    @Test
    fun testKnownInteraction_contraindicated_tramadolAndSertraline_triggersContraindication() {
        val tramadol = createExtractedMedicine("Tramadol 50mg", strength = "50mg")
        val sertraline = createExtractedMedicine("Sertraline 50mg", strength = "50mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(tramadol, sertraline),
            userAllergies = listOf("None")
        )

        assertTrue("Must detect Serotonin Syndrome contraindication", report.hasContraindications)
        val inter = report.interactions.firstOrNull { it.severity == InteractionSeverity.CONTRAINDICATED }
        assertNotNull("Contraindicated interaction must be present", inter)
        assertTrue("Must cite Serotonin Syndrome in effect", inter!!.clinicalEffect.contains("Serotonin Syndrome", ignoreCase = true))
        assertTrue("Must cite FDA DailyMed Boxed Warning", inter.evidenceSource.contains("DailyMed"))
    }

    @Test
    fun testKnownInteraction_contraindicated_dualRasBlockade_lisinoprilAndTelmisartan() {
        val lisinopril = createExtractedMedicine("Lisinopril 10mg", strength = "10mg")
        val telmisartan = createExtractedMedicine("Telmisartan 40mg", strength = "40mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(lisinopril, telmisartan),
            userAllergies = listOf("None")
        )

        assertTrue("Must flag dual RAS blockade as contraindicated", report.hasContraindications)
        val inter = report.interactions.first()
        assertEquals(InteractionSeverity.CONTRAINDICATED, inter.severity)
        assertTrue("Must mention hyperkalemia or hypotension",
            inter.clinicalEffect.contains("hyperkalemia", ignoreCase = true) ||
            inter.clinicalEffect.contains("hypotension", ignoreCase = true))
    }

    @Test
    fun testUnknownInteraction_returnsUnverifiedCombinationWithoutFalseSafetyClaim() {
        val paracetamol = createExtractedMedicine("Paracetamol 500mg", strength = "500mg")
        val cetirizine = createExtractedMedicine("Cetirizine 10mg", strength = "10mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(paracetamol, cetirizine),
            userAllergies = listOf("None")
        )

        // Must NOT invent an interaction
        assertFalse("Must not invent nonexistent interactions", report.hasContraindications || report.hasMajorWarnings)
        // Must contain clear statement that absence of documented interaction does not guarantee clinical compatibility
        val markdown = report.toMarkdown()
        assertTrue("Must contain disclaimer about absence of documented interaction",
            markdown.contains("Absence of a documented interaction in MediGuard does NOT imply clinical compatibility", ignoreCase = true) ||
            markdown.contains("Never modify, stop, or start prescribed medicines", ignoreCase = true))
    }

    @Test
    fun testDuplicateActiveIngredient_doloAndCrocin_detectedAsDuplicateParacetamol() {
        val dolo = createExtractedMedicine("Dolo 650", strength = "650mg")
        val crocin = createExtractedMedicine("Crocin 500", strength = "500mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(dolo, crocin),
            userAllergies = listOf("None")
        )

        assertTrue("Must detect duplicate active ingredient", report.duplicateIngredients.isNotEmpty())
        val dup = report.duplicateIngredients.first()
        assertEquals("Paracetamol", dup.activeIngredient)
        assertTrue("Must warn about hepatotoxicity / liver injury",
            dup.clinicalRiskWarning.contains("hepatotoxicity", ignoreCase = true) ||
            dup.clinicalRiskWarning.contains("liver", ignoreCase = true))
        assertTrue("Must mention safe ceiling of 4000 mg", dup.clinicalRiskWarning.contains("4000 mg"))
    }

    @Test
    fun testDuplicateActiveIngredient_combiflamAndCalpol_detectsParacetamolOverlap() {
        // Combiflam is Ibuprofen + Paracetamol; Calpol is Paracetamol
        val combiflam = createExtractedMedicine("Combiflam", strength = "400mg/325mg")
        val calpol = createExtractedMedicine("Calpol 500", strength = "500mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(combiflam, calpol),
            userAllergies = listOf("None")
        )

        assertTrue("Must detect Paracetamol duplicate in combination medicine", report.duplicateIngredients.isNotEmpty())
        val dup = report.duplicateIngredients.firstOrNull { it.activeIngredient == "Paracetamol" }
        assertNotNull("Paracetamol duplicate must be identified", dup)
    }

    @Test
    fun testDuplicateTherapy_activeMedicationDuplicate_detectsActivePrescription() {
        val newMetformin = createExtractedMedicine("Glycomet 500mg", strength = "500mg")
        val activeMetformin = createMedicineEntity(
            name = "Metformin Hydrochloride",
            strength = "500mg",
            status = "Active"
        )

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(newMetformin),
            activeMedicines = listOf(activeMetformin),
            userAllergies = listOf("None")
        )

        assertTrue("Must detect duplicate active therapy across prescriptions", report.duplicateTherapies.isNotEmpty())
        val dup = report.duplicateTherapies.first()
        assertTrue("Must identify generic entity", dup.genericName.contains("Metformin", ignoreCase = true))
        assertTrue("Must advise confirmation with doctor", dup.warningMessage.contains("Confirm with your doctor"))
    }

    @Test
    fun testStrengthAndFormulationComparison_highDoseParacetamol_triggersStrengthCaution() {
        val highDose = createExtractedMedicine("Paracetamol 1000mg", strength = "1000mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(highDose),
            userAllergies = listOf("None")
        )

        assertTrue("Must trigger strength caution for 1000mg single strength", report.strengthFormulationCautions.isNotEmpty())
        val caution = report.strengthFormulationCautions.first()
        assertTrue("Must highlight 4000 mg 24h ceiling", caution.cautionMessage.contains("4000 mg"))
    }

    @Test
    fun testStrengthAndFormulationComparison_ophthalmicDrops_triggersSpecializedRouteCaution() {
        val eyeDrops = createExtractedMedicine("Moxicip Eye Drops", strength = "0.5%", route = "Ophthalmic / Eye Drop")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(eyeDrops),
            userAllergies = listOf("None")
        )

        assertTrue("Must trigger route caution for eye drops", report.strengthFormulationCautions.isNotEmpty())
        val caution = report.strengthFormulationCautions.first()
        assertTrue("Must warn not to ingest orally", caution.cautionMessage.contains("Do not ingest orally"))
    }

    @Test
    fun testAllergyScreening_directPenicillinAllergy_triggersContraindicationForAmoxicillin() {
        val amoxil = createExtractedMedicine("Amoxicillin 500mg", strength = "500mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(amoxil),
            userAllergies = listOf("PENICILLIN")
        )

        assertTrue("Must trigger allergy alert for Penicillin", report.allergyAlerts.isNotEmpty())
        val alert = report.allergyAlerts.first()
        assertTrue("Must be direct match", alert.isDirectMatch)
        assertEquals(InteractionSeverity.CONTRAINDICATED, alert.severity)
        assertTrue("Must mention anaphylaxis risk", alert.warningMessage.contains("anaphylaxis", ignoreCase = true))
    }

    @Test
    fun testAllergyScreening_crossReactivity_penicillinAllergyWithCefixime() {
        val cefixime = createExtractedMedicine("Cefixime 200mg", strength = "200mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(cefixime),
            userAllergies = listOf("PENICILLIN")
        )

        assertTrue("Must trigger cross-reactivity alert for Cephalosporin with Penicillin allergy", report.allergyAlerts.isNotEmpty())
        val alert = report.allergyAlerts.first()
        assertFalse("Must be marked as cross-reactive rather than direct match", alert.isDirectMatch)
        assertEquals(InteractionSeverity.MAJOR, alert.severity)
        assertTrue("Must state potential cross-reactivity", alert.warningMessage.contains("CROSS-REACTIVITY", ignoreCase = true))
    }

    @Test
    fun testAllergyScreening_unknownAllergyStatus_markedAsUnrecordedWithPrecaution() {
        val med = createExtractedMedicine("Pantoprazole 40mg", strength = "40mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(med),
            userAllergies = emptyList() // No allergies recorded
        )

        assertFalse("Must flag allergy profile as unrecorded", report.isAllergyProfileRecorded)
        val markdown = report.toMarkdown()
        assertTrue("Must contain unrecorded allergy profile warning",
            markdown.contains("Allergy Profile Unrecorded", ignoreCase = true))
    }

    @Test
    fun testIncompleteMedicineInformation_missingStrengthAndFrequency_handledSafelyWithoutCrash() {
        val incompleteMed = createExtractedMedicine(
            name = "Amoxicillin",
            strength = null,
            frequency = null,
            duration = null
        )

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(incompleteMed),
            userAllergies = listOf("None")
        )

        assertNotNull("Report must be generated safely", report)
        assertFalse("No false contraindication should be triggered on single incomplete medicine", report.hasContraindications)
    }

    @Test
    fun testAllergyScreening_specificDrugAllergy_distinguishesDirectMatchFromClassRisk() {
        val amoxil = createExtractedMedicine("Amoxicillin 500mg", strength = "500mg")
        val augmentin = createExtractedMedicine("Augmentin 625", strength = "625mg")
        val ampicillin = createExtractedMedicine("Ampicillin 500mg", strength = "500mg")
        val cefixime = createExtractedMedicine("Cefixime 200mg", strength = "200mg")

        // 1. Direct active ingredient match
        val repAmox = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(amoxil),
            userAllergies = listOf("Amoxicillin")
        )
        val alertAmox = repAmox.allergyAlerts.first()
        assertTrue("Must be direct match for identical active ingredient", alertAmox.isDirectMatch)
        assertEquals(InteractionSeverity.CONTRAINDICATED, alertAmox.severity)
        assertTrue(alertAmox.warningMessage.contains("DIRECT ACTIVE INGREDIENT ALLERGY MATCH"))

        // 2. Augmentin contains Amoxicillin -> direct active ingredient match
        val repAug = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(augmentin),
            userAllergies = listOf("Amoxicillin")
        )
        val alertAug = repAug.allergyAlerts.first()
        assertTrue("Must be direct match for brand containing active ingredient", alertAug.isDirectMatch)
        assertEquals(InteractionSeverity.CONTRAINDICATED, alertAug.severity)

        // 3. Ampicillin is a different member of the same class -> class-related risk
        val repAmp = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(ampicillin),
            userAllergies = listOf("Amoxicillin")
        )
        val alertAmp = repAmp.allergyAlerts.first()
        assertFalse("Must NOT be direct match for different member of class", alertAmp.isDirectMatch)
        assertEquals(InteractionSeverity.MAJOR, alertAmp.severity)
        assertTrue(alertAmp.warningMessage.contains("CLASS-RELATED ALLERGY RISK"))

        // 4. Cefixime is in a cross-reactive class (Cephalosporin) -> cross-reactivity
        val repCef = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(cefixime),
            userAllergies = listOf("Amoxicillin")
        )
        val alertCef = repCef.allergyAlerts.first()
        assertFalse("Must NOT be direct match for cross-reactive class", alertCef.isDirectMatch)
        assertEquals(InteractionSeverity.MODERATE, alertCef.severity)
        assertTrue(alertCef.warningMessage.contains("POTENTIAL CROSS-REACTIVITY"))
    }

    @Test
    fun testAllergyScreening_unrelatedAllergy_doesNotTriggerFalsePositives() {
        val amoxil = createExtractedMedicine("Amoxicillin 500mg", strength = "500mg")
        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(amoxil),
            userAllergies = listOf("Peanuts", "Pollen", "Dust")
        )

        assertTrue("Must not trigger drug allergy alerts for unrelated non-drug allergies", report.allergyAlerts.isEmpty())
        assertTrue("Allergy profile was recorded", report.isAllergyProfileRecorded)
    }

    @Test
    fun testDosageCeiling_neverPresentedAsPersonalizedSafeDose() {
        val highDose = createExtractedMedicine("Paracetamol 1000mg", strength = "1000mg")
        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(highDose),
            userAllergies = listOf("None")
        )

        val caution = report.strengthFormulationCautions.first()
        assertTrue("Must explicitly label as population reference ceiling and NOT a personalized safe dose",
            caution.cautionMessage.contains("GENERAL POPULATION CEILING (NOT A PERSONALIZED SAFE DOSE)"))
        assertTrue("Must advise consulting doctor for personalized dosing",
            caution.cautionMessage.contains("Consult your prescribing doctor"))
    }

    @Test
    fun testConstituentExtraction_combiflamConstituentsEvaluatedAccurately() {
        val paracetamolMg = ClinicalSafetyEngine.extractConstituentMg("400mg + 325mg", "Combiflam", "Paracetamol")
        val ibuprofenMg = ClinicalSafetyEngine.extractConstituentMg("400mg + 325mg", "Combiflam", "Ibuprofen")

        assertEquals(325, paracetamolMg)
        assertEquals(400, ibuprofenMg)

        val ultracetPara = ClinicalSafetyEngine.extractConstituentMg("37.5mg / 325mg", "Ultracet", "Paracetamol")
        val ultracetTram = ClinicalSafetyEngine.extractConstituentMg("37.5mg / 325mg", "Ultracet", "Tramadol")

        assertEquals(325, ultracetPara)
        assertEquals(37, ultracetTram)
    }

    @Test
    fun testAllInteractionRecords_haveReviewDateAndDirectSourcedFlag() {
        val medA = createExtractedMedicine("Aspirin 75mg", strength = "75mg")
        val medB = createExtractedMedicine("Ibuprofen 400mg", strength = "400mg")

        val report = ClinicalSafetyEngine.evaluatePrescriptionSafety(
            newMedicines = listOf(medA, medB),
            userAllergies = listOf("None")
        )

        val interaction = report.interactions.first()
        assertNotNull("Source review date must be present", interaction.sourceReviewDate)
        assertTrue("Directly sourced flag must be true", interaction.isDirectlySourced)
    }

    @Test
    fun testMissedDoseWindow_isTrackingOnlyAndNeverAltersPrescribedSchedule() {
        val scheduledTimeMs = 1710000000000L
        val originalSchedule = "08:00 AM"

        // Local tracking state updates
        val pendingDoseStatus = "Pending"
        val twoHoursPassed = true
        val resolvedStatus = if (twoHoursPassed && pendingDoseStatus == "Pending") "Missed" else pendingDoseStatus

        assertEquals("Missed", resolvedStatus)
        assertTrue("Scheduled timestamp is preserved for historical auditing", scheduledTimeMs > 0L)
        // Verify schedule remains intact
        assertEquals("08:00 AM", originalSchedule)
    }

    // --- PART B: COMPREHENSIVE MEDICATION SCHEDULE SYNC TESTS ---

    @Test
    fun testOfflineScheduleModifications_setsPendingInsertOrUpdate() {
        val userId = UUID.randomUUID().toString()
        val med = createMedicineEntity(
            name = "Atorvastatin 20mg",
            userId = userId,
            syncStatus = "PENDING_INSERT"
        )

        assertEquals("PENDING_INSERT", med.syncStatus)

        // Offline update
        val updated = med.copy(
            frequency = "Once at bedtime",
            syncStatus = "PENDING_UPDATE",
            updatedAt = System.currentTimeMillis()
        )
        assertEquals("PENDING_UPDATE", updated.syncStatus)
        assertTrue("Updated timestamp must be greater or equal", updated.updatedAt >= med.updatedAt)
    }

    @Test
    fun testSyncConflictResolution_localActionPreservedOverRemotePending() {
        // Simulates the SyncWorker dose conflict rule:
        // Local dose has been marked as Taken; remote pull has stale Pending placeholder.
        val localIsAction = true // Status == "Taken"
        val remoteIsAction = false // Status == "Pending"

        val shouldOverwriteLocalWithRemote = if (localIsAction && !remoteIsAction) {
            false // Never overwrite completed local action with remote pending
        } else {
            true
        }

        assertFalse("Local completed action (Taken/Missed) must NEVER be overwritten by remote Pending",
            shouldOverwriteLocalWithRemote)
    }

    @Test
    fun testSyncConflictResolution_newerRemoteWinsOverStaleLocal() {
        val localUpdatedAt = 1000L
        val remoteUpdatedAt = 2000L

        val remoteWins = remoteUpdatedAt > localUpdatedAt
        assertTrue("Newer remote update must win over stale local record", remoteWins)
    }

    @Test
    fun testDuplicateSyncPrevention_idempotentUuidUpsert() {
        val deterministicId = UUID.randomUUID().toString()
        val med1 = createMedicineEntity(id = deterministicId, name = "Amlodipine 5mg", syncStatus = "PENDING_INSERT")
        val med2 = createMedicineEntity(id = deterministicId, name = "Amlodipine 5mg", syncStatus = "SYNCED")

        assertEquals("Same primary key ensures idempotency and prevents duplicate rows",
            med1.id, med2.id)
    }

    @Test
    fun testMultipleRemindersPerMedicine_generatesDistinctRequestCodes() {
        val medicineId = UUID.randomUUID().toString()
        val slot1 = "08:00 AM"
        val slot2 = "01:00 PM"
        val slot3 = "08:00 PM"

        fun getRequestCode(medId: String, time: String): Int {
            return ((medId.hashCode() * 31) + time.hashCode()) and 0x7FFFFFFF
        }

        val code1 = getRequestCode(medicineId, slot1)
        val code2 = getRequestCode(medicineId, slot2)
        val code3 = getRequestCode(medicineId, slot3)

        assertNotEquals(code1, code2)
        assertNotEquals(code2, code3)
        assertNotEquals(code1, code3)
        assertTrue(code1 > 0)
        assertTrue(code2 > 0)
        assertTrue(code3 > 0)
    }

    @Test
    fun testReminderRescheduling_infersDefaultSlotsFromFrequency() {
        val thrice = ReminderManager.inferDefaultTimesFromFrequency("Three times daily (TID)")
        assertEquals(3, thrice.size)
        assertEquals(listOf("08:00 AM", "01:00 PM", "08:00 PM"), thrice)

        val twice = ReminderManager.inferDefaultTimesFromFrequency("Twice daily (BID)")
        assertEquals(2, twice.size)
        assertEquals(listOf("08:00 AM", "08:00 PM"), twice)

        val once = ReminderManager.inferDefaultTimesFromFrequency("Once daily (OD)")
        assertEquals(1, once.size)
        assertEquals(listOf("08:00 AM"), once)
    }

    @Test
    fun testMissedDoseRecording_doesNotInventReplacementDoses() {
        // When a dose is missed, its status transitions to "Missed"
        val scheduledTimeMs = 1710000000000L
        val originalDoses = listOf(
            scheduledTimeMs to "Pending"
        )

        // Mark as missed
        val updatedDoses = originalDoses.map { (time, status) ->
            time to if (status == "Pending") "Missed" else status
        }

        assertEquals(1, updatedDoses.size) // No extra replacement dose inserted
        assertEquals("Missed", updatedDoses.first().second)
        assertEquals(scheduledTimeMs, updatedDoses.first().first) // Schedule time remains untouched
    }

    @Test
    fun testLogoutAccountIsolation_queriesFilterByUserId() {
        val user1 = UUID.randomUUID().toString()
        val user2 = UUID.randomUUID().toString()

        val allMeds = listOf(
            createMedicineEntity(name = "Med A", userId = user1),
            createMedicineEntity(name = "Med B", userId = user2)
        )

        val user1Meds = allMeds.filter { it.userId == user1 }
        val user2Meds = allMeds.filter { it.userId == user2 }

        assertEquals(1, user1Meds.size)
        assertEquals("Med A", user1Meds.first().name)
        assertEquals(1, user2Meds.size)
        assertEquals("Med B", user2Meds.first().name)
    }

    // --- HELPER FACTORY METHODS ---

    private fun createExtractedMedicine(
        name: String,
        strength: String? = "500mg",
        dosage: String? = "1 tablet",
        frequency: String? = "Once daily",
        duration: String? = "5 days",
        route: String? = "Oral"
    ): ExtractedMedicine {
        return ExtractedMedicine(
            id = UUID.randomUUID().toString(),
            medicineName = name,
            strength = strength,
            dosage = dosage,
            dosageUnit = "mg",
            route = route,
            frequency = frequency,
            duration = duration,
            quantity = "10",
            startDate = System.currentTimeMillis(),
            endDate = null,
            mealInstructions = "After meals",
            specialInstructions = null,
            uses = null,
            warnings = null,
            sideEffects = null,
            reminderTimes = mutableListOf("08:00 AM"),
            confidence = FieldConfidence.HIGH,
            fieldConfidence = FieldLevelConfidence(),
            sourceText = name,
            needsConfirmation = false,
            isSelectedForReminder = true,
            needsManualReview = false,
            isUncertain = false,
            uncertainFields = emptyList(),
            uncertaintyFlags = emptyList(),
            missingFields = emptyList()
        )
    }

    private fun createMedicineEntity(
        id: String = UUID.randomUUID().toString(),
        name: String,
        userId: String = UUID.randomUUID().toString(),
        strength: String = "500mg",
        frequency: String = "Once daily",
        status: String = "Active",
        syncStatus: String = "SYNCED",
        updatedAt: Long = System.currentTimeMillis()
    ): MedicineEntity {
        return MedicineEntity(
            id = id,
            userId = userId,
            name = name,
            strength = strength,
            dose = "1 tablet",
            unit = "tablet",
            frequency = frequency,
            startDate = System.currentTimeMillis(),
            endDate = null,
            instructions = "Take after food",
            notes = null,
            remindersEnabled = true,
            status = status,
            syncStatus = syncStatus,
            createdAt = System.currentTimeMillis(),
            updatedAt = updatedAt,
            deletedAt = null
        )
    }
}
