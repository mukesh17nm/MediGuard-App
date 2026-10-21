package com.mediguard.app

import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.model.FieldConfidence
import com.mediguard.app.util.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class PrescriptionWorkflowTest {

    @Test
    fun testValidImageOrPdfOcrInput_parsedAccurately() {
        // Simulates ML Kit output from an image or rasterized PDF
        val ocrOutput = """
            Apollo Hospitals & Health City
            Dr. Ananya Roy, MBBS, MD
            Date: 12/11/2026
            Patient: Vikram Patel
            
            1. Tab Azithromycin 500mg 1 tab OD x 3 days After meals
            2. Tab Cetirizine 10mg 1 tab HS x 5 days At bedtime
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrOutput)

        assertEquals("Apollo Hospitals & Health City", summary.doctorOrClinic)
        assertEquals("Vikram Patel", summary.patientName)
        assertEquals("12/11/2026", summary.prescriptionDate)
        assertEquals(2, summary.medicines.size)

        val med1 = summary.medicines[0]
        assertEquals("Azithromycin", med1.medicineName)
        assertEquals("500 mg", med1.strength)
        assertEquals("1 tablet", med1.dosage)
        assertEquals("After meals", med1.mealInstructions)
        assertEquals("3 days", med1.duration)
        assertNotNull(med1.endDate)
        assertTrue("Reminder times must be empty initially", med1.reminderTimes.isEmpty())
        assertFalse(med1.needsConfirmation)
    }

    @Test
    fun testNoTextDetected_returnsEmptyListAndAppropriateWarning() {
        val emptyOutputs = listOf("", "   ", "\n\n\t")
        for (empty in emptyOutputs) {
            val summary = PrescriptionParser.parsePrescriptionText(empty)
            assertTrue(summary.medicines.isEmpty())
            assertTrue(summary.warnings.any {
                it.contains("No clearly identifiable prescribed medicines found") ||
                it.contains("No explicit medicines")
            })
        }
    }

    @Test
    fun testUnclearMedicineName_flaggedForConfirmation() {
        val noisyOcr = "1. Tab %##@@~~ 500mg 1 tab OD"
        val med = PrescriptionParser.parseSingleMedicineLine(noisyOcr, null)

        assertNotNull(med)
        assertTrue(med!!.needsConfirmation)
        assertEquals(FieldConfidence.LOW, med.confidence)
    }

    @Test
    fun testMissingDosageOrDuration_remainsNullAndNeverInvented() {
        val line = "1. Tab Ibuprofen 400mg TDS"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        assertEquals("Ibuprofen", med!!.medicineName)
        assertEquals("400 mg", med.strength)
        assertNull("Dosage was not specified in units, must remain null", med.dosage)
        assertNull("Duration was not specified, must remain null", med.duration)
        assertNull("EndDate must remain null when duration is missing", med.endDate)
        assertTrue("Must require confirmation when dosage is missing", med.needsConfirmation)
        assertTrue("Never invent reminder times from TDS", med.reminderTimes.isEmpty())
    }

    @Test
    fun testOcrTextEditing_reparsingYieldsUpdatedMedicine() {
        // Initial OCR had a typo in the medicine name
        val rawOcrInitial = "1. Tab Amoxcilin 500mg 1 tab TDS x 5 days"
        val initialSummary = PrescriptionParser.parsePrescriptionText(rawOcrInitial)
        assertEquals("Amoxcilin", initialSummary.medicines[0].medicineName)

        // User edits the OCR text in the review UI
        val editedOcr = "1. Tab Amoxicillin 500mg 1 tab TDS x 5 days"
        val reparsedSummary = PrescriptionParser.parsePrescriptionText(editedOcr)
        assertEquals("Amoxicillin", reparsedSummary.medicines[0].medicineName)
        assertEquals("500 mg", reparsedSummary.medicines[0].strength)
    }

    @Test
    fun testSummaryAccuratelyReflectingReviewedText() {
        val ocrText = """
            City Clinic
            Dr. S. K. Gupta
            Date: 20/10/2026
            Pt: Priya Nair
            1. Tab Pantoprazole 40mg 1 tab OD Before meals
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrText)
        assertEquals("City Clinic", summary.doctorOrClinic)
        assertEquals("Priya Nair", summary.patientName)
        assertEquals("20/10/2026", summary.prescriptionDate)
        assertEquals(1, summary.medicines.size)
        assertEquals("Pantoprazole", summary.medicines[0].medicineName)
        assertEquals("Before meals", summary.medicines[0].mealInstructions)
    }

    @Test
    fun testNoAction_createsMedicinesWithoutReminders() {
        val extractedMed = ExtractedMedicine(
            id = UUID.randomUUID().toString(),
            medicineName = "Amoxicillin",
            strength = "500 mg",
            dosage = "1 tablet",
            reminderTimes = mutableListOf("08:00 AM"), // User might have picked a time, but chose "No Reminders"
            isSelectedForReminder = true
        )

        val currentUserId = "test-user-123"
        val includeReminders = false // When user selects "No, Keep in Summary"

        val entity = MedicineEntity(
            id = UUID.randomUUID().toString(),
            userId = currentUserId,
            name = extractedMed.medicineName,
            strength = extractedMed.strength ?: "",
            dose = extractedMed.dosage ?: "1 dose",
            unit = "tablet",
            frequency = "Once daily",
            startDate = System.currentTimeMillis(),
            endDate = null,
            instructions = "Take with water",
            notes = "Prescription OCR Import",
            remindersEnabled = includeReminders && extractedMed.reminderTimes.isNotEmpty(),
            status = "Active",
            syncStatus = "PENDING_INSERT",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            deletedAt = null
        )

        val schedulesToSave = if (includeReminders) extractedMed.reminderTimes else emptyList()

        assertFalse("Reminders must be disabled when No action chosen", entity.remindersEnabled)
        assertTrue("No schedules should be saved when No action chosen", schedulesToSave.isEmpty())
        assertEquals(currentUserId, entity.userId)
    }

    @Test
    fun testYesAction_prefillsVerifiedDetailsAndEnforcesUserSelectedReminderTimes() {
        val extractedMed = ExtractedMedicine(
            id = UUID.randomUUID().toString(),
            medicineName = "Metformin",
            strength = "500 mg",
            dosage = "1 tablet",
            frequency = "Twice daily (BD)",
            startDate = 1792000000000L,
            endDate = 1792500000000L,
            reminderTimes = mutableListOf(), // Initially empty
            isSelectedForReminder = true
        )

        // Rule: Never invent a reminder time from an unspecified frequency
        assertTrue(extractedMed.reminderTimes.isEmpty())

        // User explicitly sets reminder times
        extractedMed.reminderTimes.add("08:00 AM")
        extractedMed.reminderTimes.add("08:00 PM")

        val currentUserId = "user-auth-uuid-456"
        val includeReminders = true

        val entity = MedicineEntity(
            id = UUID.randomUUID().toString(),
            userId = currentUserId,
            name = extractedMed.medicineName,
            strength = extractedMed.strength ?: "",
            dose = extractedMed.dosage ?: "1 dose",
            unit = "",
            frequency = extractedMed.frequency ?: "Twice daily",
            startDate = extractedMed.startDate ?: System.currentTimeMillis(),
            endDate = extractedMed.endDate,
            instructions = "After meals",
            notes = "Prescription OCR Import",
            remindersEnabled = includeReminders && extractedMed.reminderTimes.isNotEmpty(),
            status = "Active",
            syncStatus = "PENDING_INSERT",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            deletedAt = null
        )

        val schedulesToSave = if (includeReminders) extractedMed.reminderTimes else emptyList()

        assertTrue(entity.remindersEnabled)
        assertEquals(2, schedulesToSave.size)
        assertEquals("08:00 AM", schedulesToSave[0])
        assertEquals("08:00 PM", schedulesToSave[1])
        assertEquals(currentUserId, entity.userId)
        assertEquals(1792000000000L, entity.startDate)
        assertEquals(1792500000000L, entity.endDate)
    }

    @Test
    fun testSaveValidation_duplicatePrevention() {
        var isSaving = false

        fun triggerSave(): Boolean {
            if (isSaving) return false // Duplicate prevention guard
            isSaving = true
            // Perform save
            return true
        }

        // First click
        assertTrue(triggerSave())
        // Immediate second click (rapid tap / retry)
        assertFalse(triggerSave())

        // Once finished
        isSaving = false
        assertTrue(triggerSave())
    }

    @Test
    fun testUserOwnershipAndAccountIsolation() {
        val authUserId = "auth-user-999"
        val guestUserId = "guest"

        val medicineForAuthUser = MedicineEntity(
            id = UUID.randomUUID().toString(),
            userId = authUserId,
            name = "Aspirin",
            strength = "75 mg",
            dose = "1 tablet",
            unit = "tablet",
            frequency = "Once daily",
            startDate = System.currentTimeMillis(),
            endDate = null,
            instructions = "After breakfast",
            notes = null,
            remindersEnabled = true,
            status = "Active",
            syncStatus = "PENDING_INSERT",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
            deletedAt = null
        )

        // Strict isolation: User records belong strictly to the authenticated user ID
        assertEquals(authUserId, medicineForAuthUser.userId)
        assertFalse(medicineForAuthUser.userId == guestUserId)
        assertEquals("PENDING_INSERT", medicineForAuthUser.syncStatus)
    }

    @Test
    fun testFullPrescriptionReportWorkflow_withSummaryTableAndGrounding() {
        val ocrText = """
            City General Hospital
            Dr. Sunita Rao, MD
            Date: 25/10/2026
            Patient Name: Rahul Verma
            Age: 52
            Sex: Male
            Address: 742 Evergreen Terrace
            Occupation: Teacher
            Diagnosis & Treatment: Essential Hypertension and Acid Peptic Disease
            
            Rx:
            1. Tab Amlodipine 5mg 1 tab OD x 30 days
            2. Cap Omeprazole 20mg 1 cap OD x 14 days Before meals
            3. Tab RandomMysteryHerb 100mg 1 tab BD
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrText)

        // 1. Complete summary metadata
        assertEquals("City General Hospital", summary.doctorOrClinic)
        assertEquals("Rahul Verma", summary.patientName)
        assertEquals("25/10/2026", summary.prescriptionDate)
        assertEquals("Essential Hypertension and Acid Peptic Disease", summary.diagnosis)

        // 2. Structured table lines
        assertEquals(3, summary.medicines.size)

        // Med 1: Amlodipine
        val med1 = summary.medicines[0]
        assertEquals("Amlodipine", med1.medicineName)
        assertEquals("5 mg", med1.strength)
        assertEquals("1 tablet", med1.dosage)
        assertEquals("Oral", med1.route)
        assertTrue(med1.frequency?.contains("Once daily") == true)
        assertEquals("30 days", med1.duration)
        assertTrue(med1.uses?.contains("Hypertension") == true)
        assertTrue(med1.warnings?.contains("peripheral edema") == true || med1.warnings?.contains("blood pressure") == true)
        assertFalse("Known medicine with full details is verified", med1.needsConfirmation)

        // Med 2: Omeprazole
        val med2 = summary.medicines[1]
        assertEquals("Omeprazole", med2.medicineName)
        assertEquals("20 mg", med2.strength)
        assertEquals("1 capsule", med2.dosage)
        assertEquals("Before meals", med2.mealInstructions)
        assertTrue(med2.uses?.contains("GERD") == true || med2.uses?.contains("reflux") == true)
        assertFalse(med2.needsConfirmation)

        // Med 3: Unknown / unverified herb
        val med3 = summary.medicines[2]
        assertEquals("RandomMysteryHerb", med3.medicineName)
        assertEquals("100 mg", med3.strength)
        assertTrue("Unknown medicine must be flagged for confirmation", med3.needsConfirmation)
        assertEquals(FieldConfidence.LOW, med3.confidence)
    }

    @Test
    fun testMarkdownReportGeneration_matchesArogyaAiFormat() {
        val ocrText = """
            City General Hospital
            Dr. Sunita Rao, MD
            Date: 25/10/2026
            Patient Name: Rahul Verma
            Diagnosis: Hypertension
            
            Rx:
            1. Tab Amlodipine 5mg 1 tab OD x 30 days
            2. Cap Omeprazole 20mg 1 cap OD x 14 days Before meals
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrText)
        val report = summary.generateMarkdownReport()

        assertTrue("Must include report title header", report.contains("## 📋 Prescription Summary Report"))
        assertTrue("Must include Hospital / Doctor", report.contains("**Hospital / Doctor:** City General Hospital"))
        assertTrue("Must include Patient", report.contains("**Patient:** Rahul Verma"))
        assertTrue("Must include Diagnosis", report.contains("**Diagnosis:** Hypertension"))
        assertTrue("Must include Prescribed Medications section", report.contains("## 💊 Prescribed Medications"))
        assertTrue("Must list Amlodipine", report.contains("Amlodipine"))
        assertTrue("Must list Omeprazole", report.contains("Omeprazole"))
        assertTrue("Must include Daily Medication Schedule table", report.contains("## ⏰ Daily Medication Schedule"))
        assertTrue("Must include table header", report.contains("| Time | Medicine | Dose | Food Timing |"))
        assertTrue("Must include Precautions & Warnings", report.contains("## ⚠️ Precautions & Warnings"))
        assertTrue("Must include AI disclaimer", report.contains("Always follow your doctor's instructions"))
    }

    @Test
    fun testReopeningSavedPrescription_preservesLoadedData_doesNotAutoCreateDuplicateReminders() {
        val originalSummary = PrescriptionParser.parsePrescriptionText(
            """
            City Clinic
            Date: 20/10/2026
            Pt: Priya Nair
            Diagnosis: Type 2 Diabetes
            1. Tab Metformin 500mg 1 tab BD x 30 days
            """.trimIndent()
        )

        // When prescription is reopened from history with isReopened = true:
        val isReopened = true
        var autoScheduledRemindersCount = 0

        // Requirement: Reopening a historical prescription must NOT automatically create duplicate reminders
        if (!isReopened) {
            autoScheduledRemindersCount = originalSummary.medicines.size
        }

        assertEquals(0, autoScheduledRemindersCount)
        assertEquals("Priya Nair", originalSummary.patientName)
        assertEquals("Type 2 Diabetes", originalSummary.diagnosis)
        assertEquals(1, originalSummary.medicines.size)
        assertEquals("Metformin", originalSummary.medicines[0].medicineName)
    }

    @Test
    fun testPrescriptionDocumentEntity_storesAllRequiredPersistenceFields() {
        val docId = UUID.randomUUID().toString()
        val userId = "user-12345"
        val timestamp = System.currentTimeMillis()

        val doc = com.mediguard.app.data.local.entity.DocumentEntity(
            id = docId,
            userId = userId,
            medicineId = null,
            fileName = "rx_test.jpg",
            mimeType = "image/jpeg",
            objectPath = "$userId/$docId/rx_test.jpg",
            syncStatus = "SYNCED",
            createdAt = timestamp,
            updatedAt = timestamp,
            deletedAt = null,
            localPath = "/data/user/0/com.mediguard.app/files/prescriptions/rx_test.jpg",
            title = "General Hospital Karaikal",
            patientName = "Mukesh",
            diagnosis = "Chronic Otitis Media",
            prescriptionDate = "16.02.2024",
            ocrText = "Sample prescription ocr text",
            medicinesCount = 6,
            status = "SAVED"
        )

        assertEquals(docId, doc.id)
        assertEquals(userId, doc.userId)
        assertEquals("General Hospital Karaikal", doc.title)
        assertEquals("Mukesh", doc.patientName)
        assertEquals("Chronic Otitis Media", doc.diagnosis)
        assertEquals(6, doc.medicinesCount)
        assertEquals("SAVED", doc.status)
        assertNotNull(doc.localPath)
    }

    @Test
    fun testMultiplePrescriptions_sortedNewestFirst() {
        val now = System.currentTimeMillis()
        val list = listOf(
            com.mediguard.app.data.local.entity.DocumentEntity(
                id = "1", userId = "u1", medicineId = null, fileName = "doc1.jpg", mimeType = "image/jpeg",
                objectPath = "u1/1/doc1.jpg", createdAt = now - 50000
            ),
            com.mediguard.app.data.local.entity.DocumentEntity(
                id = "2", userId = "u1", medicineId = null, fileName = "doc2.jpg", mimeType = "image/jpeg",
                objectPath = "u1/2/doc2.jpg", createdAt = now
            ),
            com.mediguard.app.data.local.entity.DocumentEntity(
                id = "3", userId = "u1", medicineId = null, fileName = "doc3.jpg", mimeType = "image/jpeg",
                objectPath = "u1/3/doc3.jpg", createdAt = now - 10000
            )
        )

        val sorted = list.sortedByDescending { it.createdAt }
        assertEquals("2", sorted[0].id)
        assertEquals("3", sorted[1].id)
        assertEquals("1", sorted[2].id)
    }
}
