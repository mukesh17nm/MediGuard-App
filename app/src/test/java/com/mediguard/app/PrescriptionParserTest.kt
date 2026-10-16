package com.mediguard.app

import com.mediguard.app.domain.model.FieldConfidence
import com.mediguard.app.util.PrescriptionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrescriptionParserTest {

    @Test
    fun parsePrescription_standardPrescription_extractsMedicinesAccurately() {
        val samplePrescription = """
            Dr. Ramesh Sharma, MD
            City Care Clinic
            Date: 15/10/2026
            Patient Name: John Doe
            
            Rx:
            1. Tab Amoxicillin 500mg - 1 tablet TDS x 5 days After meals
            2. Cap Omeprazole 20mg - 1 capsule OD x 14 days Before meals
            3. Tab Paracetamol 650mg 1-0-1 for 3 days SOS
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(samplePrescription)

        assertEquals("Dr. Ramesh Sharma, MD", summary.doctorOrClinic)
        assertEquals("John Doe", summary.patientName)
        assertEquals("15/10/2026", summary.prescriptionDate)
        assertNotNull(summary.prescriptionDateMs)
        assertEquals(3, summary.medicines.size)

        // Med 1: Amoxicillin
        val med1 = summary.medicines[0]
        assertEquals("Amoxicillin", med1.medicineName)
        assertEquals("500 mg", med1.strength)
        assertEquals("1 tablet", med1.dosage)
        assertEquals("tablet", med1.dosageUnit)
        assertTrue(med1.frequency?.contains("TDS") == true)
        assertEquals("5 days", med1.duration)
        assertEquals("After meals", med1.mealInstructions)
        assertNotNull(med1.endDate)
        // Ensure reminder times are NEVER invented
        assertTrue(med1.reminderTimes.isEmpty())

        // Med 2: Omeprazole
        val med2 = summary.medicines[1]
        assertEquals("Omeprazole", med2.medicineName)
        assertEquals("20 mg", med2.strength)
        assertEquals("1 capsule", med2.dosage)
        assertTrue(med2.frequency?.contains("OD") == true)
        assertEquals("14 days", med2.duration)
        assertEquals("Before meals", med2.mealInstructions)
        assertTrue(med2.reminderTimes.isEmpty())

        // Med 3: Paracetamol
        val med3 = summary.medicines[2]
        assertEquals("Paracetamol", med3.medicineName)
        assertEquals("650 mg", med3.strength)
        assertNull("Dosage was not specified as tablet count, should remain null", med3.dosage)
        assertTrue(med3.frequency?.contains("1-0-1") == true)
        assertEquals("3 days", med3.duration)
        assertTrue(med3.reminderTimes.isEmpty())
    }

    @Test
    fun parsePrescription_distinguishesStrengthFromDosage() {
        val line = "1. Tab Metformin 850mg 1 tablet BD"
        val med = PrescriptionParser.parseSingleMedicineLine(line, System.currentTimeMillis())

        assertNotNull(med)
        assertEquals("Metformin", med!!.medicineName)
        assertEquals("850 mg", med.strength)
        assertEquals("1 tablet", med.dosage)
        assertEquals("tablet", med.dosageUnit)
    }

    @Test
    fun parsePrescription_missingFieldsRemainNull_neverInvented() {
        val line = "Atorvastatin"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        assertEquals("Atorvastatin", med!!.medicineName)
        assertNull("Strength should be null if not present", med.strength)
        assertNull("Dosage should be null if not present", med.dosage)
        assertNull("Frequency should be null if not present", med.frequency)
        assertNull("Duration should be null if not present", med.duration)
        assertNull("EndDate should be null if duration not present", med.endDate)
        // Needs confirmation because crucial fields are missing
        assertTrue(med.needsConfirmation)
        assertTrue(med.reminderTimes.isEmpty())
    }

    @Test
    fun parsePrescription_handwritingOrAmbiguousName_flaggedForConfirmation() {
        // Noisy / scribble OCR text with suspicious characters
        val line = "1. Tab Xx~~llll 500mg 1 tab OD"
        val med = PrescriptionParser.parseSingleMedicineLine(line, null)

        assertNotNull(med)
        assertTrue(med!!.needsConfirmation)
        assertEquals(FieldConfidence.LOW, med.confidence)
    }

    @Test
    fun parsePrescription_frequencyPatterns_parsedCorrectly() {
        val testCases = mapOf(
            "1. Tab DrugA 10mg 1-0-1" to "1-0-1",
            "2. Tab DrugB 20mg BD" to "Twice daily (BD)",
            "3. Tab DrugC 30mg TDS" to "Three times daily (TDS)",
            "4. Tab DrugD 40mg twice daily" to "Twice daily",
            "5. Tab DrugE 50mg SOS" to "As needed (SOS)"
        )

        for ((input, expectedFreqPart) in testCases) {
            val med = PrescriptionParser.parseSingleMedicineLine(input, null)
            assertNotNull("Failed to parse for $input", med)
            assertTrue("Expected freq part '$expectedFreqPart' in '${med!!.frequency}'",
                med.frequency?.contains(expectedFreqPart, ignoreCase = true) == true)
        }
    }

    @Test
    fun parsePrescription_untrustedInput_doesNotThrowExceptions() {
        val noisyInputs = listOf(
            "",
            "   \n\n\t   ",
            "--- Page 1 ---\n1234567890\n!@#\$%^&*()",
            "Hospital Report: Normal ECG, BP 120/80, Pulse 72",
            "Signature ____________________"
        )

        for (noise in noisyInputs) {
            val summary = PrescriptionParser.parsePrescriptionText(noise)
            assertNotNull(summary)
            // Should not crash and should gracefully return empty medicines
            assertTrue(summary.medicines.isEmpty())
        }
    }
}
