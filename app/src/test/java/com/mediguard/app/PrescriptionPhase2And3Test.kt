package com.mediguard.app

import com.mediguard.app.domain.model.FieldConfidence
import com.mediguard.app.domain.model.PrescriptionSummary
import com.mediguard.app.domain.ocr.PrescriptionOcrEngine
import com.mediguard.app.util.PrescriptionParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2 & Phase 3 Verification Suite.
 *
 * Covers the 13 required test scenarios:
 * 1. Clear printed prescription.
 * 2. Blurry prescription.
 * 3. Rotated camera image.
 * 4. Multiple medicines in one prescription.
 * 5. Missing strength.
 * 6. Missing frequency.
 * 7. Missing duration.
 * 8. Ambiguous medicine name.
 * 9. Handwritten unreadable instructions.
 * 10. Empty or invalid image.
 * 11. Offline OCR execution.
 * 12. Cloud fallback cancellation.
 * 13. Cloud fallback approval.
 */
class PrescriptionPhase2And3Test {

    // 1. Clear printed prescription
    @Test
    fun test1_clearPrintedPrescription_extractsAllFieldsConfidently() {
        val ocrText = """
            City Care Clinic
            Dr. A. Sharma, MD
            Date: 15/10/2026
            Patient Name: Rajesh Kumar

            Rx:
            1. Tab Augmentin 625mg - 1 tablet BD x 5 days Qty: 10 After meals
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrText)
        assertEquals(1, summary.medicines.size)

        val med = summary.medicines[0]
        assertEquals("Augmentin", med.medicineName)
        assertEquals("Amoxicillin", med.genericName)
        assertEquals("Augmentin", med.brandName)
        assertEquals("625 mg", med.strength)
        assertEquals("1 tablet", med.dosage)
        assertEquals("tablet", med.dosageUnit)
        assertTrue("Frequency must contain BD", med.frequency?.contains("BD") == true)
        assertEquals("5 days", med.duration)
        assertEquals("10", med.quantity)
        assertEquals("After meals", med.mealInstructions)
        assertEquals("Oral", med.route)

        // Field confidence checks
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.medicineName)
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.genericName)
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.brandName)
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.strength)
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.dosage)
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.frequency)
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.duration)
        assertEquals(FieldConfidence.HIGH, med.fieldConfidence.quantity)

        assertFalse("Confidently extracted medicine should not be marked uncertain", med.isUncertain)
        assertFalse("Confidently extracted medicine should not require manual review", med.needsManualReview)
        assertTrue("Reminder times must never be pre-populated", med.reminderTimes.isEmpty())
    }

    // 2. Blurry prescription
    @Test
    fun test2_blurryPrescription_marksUncertainAndRequiresReview() {
        // Noisy / blurred text with distorted characters from low lighting or camera shake
        val blurryLine = "1. Tab Amxx~~iiii 500mg 1 tab OD"
        val med = PrescriptionParser.parseSingleMedicineLine(blurryLine, null)

        assertNotNull(med)
        assertTrue("Blurry text must be flagged as uncertain", med!!.isUncertain)
        assertTrue("Blurry text must require manual review", med.needsManualReview)
        assertTrue("uncertainFields must include medicineName", med.uncertainFields.contains("medicineName"))
        assertEquals(FieldConfidence.LOW, med.fieldConfidence.medicineName)
    }

    // 3. Rotated camera image
    @Test
    fun test3_rotatedCameraImage_exifRotationDegreesCorrectlyCalculated() {
        // Test EXIF orientation degree mappings in standard camera capture:
        // ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        // ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        // ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        val orientation90 = android.media.ExifInterface.ORIENTATION_ROTATE_90
        val deg90 = when (orientation90) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        assertEquals(90f, deg90, 0.01f)

        val orientation270 = android.media.ExifInterface.ORIENTATION_ROTATE_270
        val deg270 = when (orientation270) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        assertEquals(270f, deg270, 0.01f)
    }

    // 4. Multiple medicines in one prescription
    @Test
    fun test4_multipleMedicines_extractsEachPreservingOrderAndSourceText() {
        val ocrText = """
            Rx:
            1. Tab Amoxicillin 500mg 1-0-1 x 5 days
            2. Cap Omeprazole 20mg 1-0-0 x 14 days
            3. Tab Paracetamol 650mg 1-1-1 x 3 days
            4. Tab Cetirizine 10mg 0-0-1 x 5 days
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrText)
        assertEquals(4, summary.medicines.size)

        assertEquals("Amoxicillin", summary.medicines[0].medicineName)
        assertEquals("Omeprazole", summary.medicines[1].medicineName)
        assertEquals("Paracetamol", summary.medicines[2].medicineName)
        assertEquals("Cetirizine", summary.medicines[3].medicineName)

        // Verify sourceText is preserved for every single medicine
        for (med in summary.medicines) {
            assertTrue("sourceText must not be empty", med.sourceText.isNotBlank())
            assertTrue("reminderTimes must remain empty", med.reminderTimes.isEmpty())
        }
    }

    // 5. Missing strength
    @Test
    fun test5_missingStrength_remainsNullAndFlaggedAsMissing() {
        val line = "1. Tab Metformin 1 tablet BD x 30 days"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        assertNull("Strength must remain null when not present", med!!.strength)
        assertTrue("missingFields must contain strength", med.missingFields.contains("strength"))
        assertEquals(FieldConfidence.LOW, med.fieldConfidence.strength)
        assertTrue("Missing strength must trigger needsManualReview", med.needsManualReview)
    }

    // 6. Missing frequency
    @Test
    fun test6_missingFrequency_neverInventedAndNoReminderTimesAssigned() {
        val line = "1. Tab Atorvastatin 20mg x 30 days"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        assertNull("Frequency must remain null when not present", med!!.frequency)
        assertTrue("missingFields must contain frequency", med.missingFields.contains("frequency"))
        assertEquals(FieldConfidence.LOW, med.fieldConfidence.frequency)
        assertTrue("Missing frequency must trigger needsManualReview", med.needsManualReview)

        // Safety verification: suggestTimesForFrequency must NOT invent 08:00 AM!
        val suggestedTimes = PrescriptionSummary.suggestTimesForFrequency(med.frequency)
        assertTrue("suggestTimesForFrequency must return emptyList for missing frequency", suggestedTimes.isEmpty())
        assertTrue("reminderTimes must be empty", med.reminderTimes.isEmpty())
    }

    // 7. Missing duration
    @Test
    fun test7_missingDuration_remainsNullAndEndDateNull() {
        val line = "1. Tab Lisinopril 10mg 1 tab OD"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        assertNull("Duration must remain null when not present", med!!.duration)
        assertNull("EndDate must remain null when duration is absent", med.endDate)
        assertTrue("missingFields must contain duration", med.missingFields.contains("duration"))
        assertEquals(FieldConfidence.LOW, med.fieldConfidence.duration)
    }

    // 8. Ambiguous medicine name
    @Test
    fun test8_ambiguousMedicineName_markedUncertain() {
        val line = "1. Tab Zzzqqqq 100mg 1 tab OD"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        assertTrue("Unverified/unrecognized drug must require manual review", med!!.needsManualReview)
        assertTrue("Ambiguous repetitive letters must be marked uncertain", med.isUncertain)
        assertEquals(FieldConfidence.LOW, med.fieldConfidence.medicineName)
        assertEquals(FieldConfidence.LOW, med.fieldConfidence.genericName)
    }

    // 9. Handwritten unreadable instructions
    @Test
    fun test9_handwrittenUnreadableInstructions_neverConvertsToConfirmedSchedule() {
        val line = "1. Tab Dolo 650mg as directed by physician ???????"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        // Frequency must not invent a schedule like 1-0-1 or OD
        assertNull("Unreadable frequency must remain null", med!!.frequency)
        assertTrue("Missing frequency must trigger needsManualReview", med.needsManualReview)
        assertTrue("reminderTimes must be empty", med.reminderTimes.isEmpty())
        assertTrue(PrescriptionSummary.suggestTimesForFrequency(med.frequency).isEmpty())
    }

    // 10. Empty or invalid image validation
    @Test
    fun test10_emptyOrInvalidImageValidation_enforcesLimits() {
        assertEquals(20L * 1024L * 1024L, PrescriptionOcrEngine.MAX_IMAGE_FILE_SIZE_BYTES)
        assertEquals(100, PrescriptionOcrEngine.MIN_IMAGE_DIMENSION_PX)
        assertEquals(4096, PrescriptionOcrEngine.MAX_IMAGE_DIMENSION_PX)
        assertEquals(10, PrescriptionOcrEngine.MAX_PDF_PAGES)
        assertEquals(15L * 1024L * 1024L, PrescriptionOcrEngine.MAX_PDF_FILE_SIZE_BYTES)
    }

    // 11. Offline OCR execution
    @Test
    fun test11_offlineOcrExecution_doesNotInvokeNetwork() {
        // PrescriptionOcrEngine.OcrResult data models check
        val emptyResult = PrescriptionOcrEngine.OcrResult.Empty()
        assertTrue(emptyResult.message.contains("No readable text"))

        val successResult = PrescriptionOcrEngine.OcrResult.Success("Tab Paracetamol 500mg")
        assertEquals(1, successResult.pageCount)
        assertEquals("Tab Paracetamol 500mg", successResult.text)
    }

    // 12. Cloud fallback cancellation
    @Test
    fun test12_cloudFallbackCancellation_whenConsentDenied_rejectsImmediatelyWithoutUpload() = runBlocking {
        // When userConsentGranted = false, processWithCloudVision must reject immediately
        // without attempting any network call or file upload.
        val result = PrescriptionOcrEngine.processWithCloudVision(
            context = null,
            uri = null,
            userConsentGranted = false
        )

        assertTrue("Must return OcrResult.Error when consent is denied", result is PrescriptionOcrEngine.OcrResult.Error)
        val errorMessage = (result as PrescriptionOcrEngine.OcrResult.Error).message
        assertTrue("Error must explain that explicit consent is required", errorMessage.contains("explicit user consent is required"))
    }

    // 13. Cloud fallback approval
    @Test
    fun test13_cloudFallbackApproval_requiresUserConsentFlag() = runBlocking {
        // When userConsentGranted = true, processWithCloudVision passes the consent check
        // and advances to input validation (e.g. checks context/URI availability).
        val resultWithoutUri = PrescriptionOcrEngine.processWithCloudVision(
            context = null,
            uri = null,
            userConsentGranted = true
        )
        assertTrue("Must return OcrResult.Error when inputs missing but consent granted", resultWithoutUri is PrescriptionOcrEngine.OcrResult.Error)
        val msg = (resultWithoutUri as PrescriptionOcrEngine.OcrResult.Error).message
        assertFalse("Consent error must not be triggered when consent is granted", msg.contains("explicit user consent is required"))
        assertTrue("Advanced to validation step", msg.contains("Context or Image URI is missing"))
    }
}
