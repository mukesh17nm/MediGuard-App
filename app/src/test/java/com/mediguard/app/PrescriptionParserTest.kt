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

    @Test
    fun parsePrescription_doesNotClassifyFormLabelsAsMedicines() {
        val ocrWithFormLabels = """
            City Care Hospital
            Dr. Ananya Roy, MBBS, MD
            Date: 12/11/2026
            Patient Name: Vikram Patel
            Age: 45 Yrs
            Sex: Male
            Address: 124 Park Lane, Healthcare City
            Occupation: Software Engineer
            Diagnosis & Treatment: Type 2 Diabetes Mellitus
            
            Rx:
            1. Tab Metformin 500mg 1 tablet BD x 30 days After meals
            2. Tab Atorvastatin 20mg 1 tablet HS x 30 days At bedtime
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrWithFormLabels)

        assertEquals("City Care Hospital", summary.doctorOrClinic)
        assertEquals("Vikram Patel", summary.patientName)
        assertEquals("12/11/2026", summary.prescriptionDate)
        assertEquals("Type 2 Diabetes Mellitus", summary.diagnosis)
        assertEquals(2, summary.medicines.size)

        val medNames = summary.medicines.map { it.medicineName.lowercase() }
        assertFalse("Should not classify ADDRESS as medicine", medNames.any { it.contains("address") })
        assertFalse("Should not classify SEX as medicine", medNames.any { it.contains("sex") })
        assertFalse("Should not classify CLINIC as medicine", medNames.any { it.contains("clinic") })
        assertFalse("Should not classify DATE as medicine", medNames.any { it.contains("date") })
        assertFalse("Should not classify AGE as medicine", medNames.any { it.contains("age") })
        assertFalse("Should not classify OCCUPATION as medicine", medNames.any { it.contains("occupation") })
        assertFalse("Should not classify DIAGNOSIS as medicine", medNames.any { it.contains("diagnosis") })
        assertFalse("Should not classify TREATMENT as medicine", medNames.any { it.contains("treatment") })

        assertEquals("Metformin", summary.medicines[0].medicineName)
        assertEquals("500 mg", summary.medicines[0].strength)
        assertEquals("1 tablet", summary.medicines[0].dosage)
        assertNotNull("Uses must be grounded from knowledge base", summary.medicines[0].uses)
        assertNotNull("Warnings must be grounded from knowledge base", summary.medicines[0].warnings)

        assertEquals("Atorvastatin", summary.medicines[1].medicineName)
        assertEquals("20 mg", summary.medicines[1].strength)
        assertEquals("1 tablet", summary.medicines[1].dosage)
        assertNotNull(summary.medicines[1].uses)
        assertNotNull(summary.medicines[1].warnings)
    }

    @Test
    fun parsePrescription_numberedFormHeaders_strictlyRejectedFromMedicines() {
        val numberedFormLines = """
            1. Address: Flat 402, Green Heights
            2. Sex: Female
            3. Age: 32
            4. Clinic: MedStar Outpatient Department
            5. Diagnosis & Treatment: Acute Bronchitis
            6. Tab Azithromycin 500mg 1 tab OD x 3 days
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(numberedFormLines)
        assertEquals(1, summary.medicines.size)
        assertEquals("Azithromycin", summary.medicines[0].medicineName)
        assertEquals("500 mg", summary.medicines[0].strength)
        assertEquals("1 tablet", summary.medicines[0].dosage)
        assertEquals("Acute Bronchitis", summary.diagnosis)
    }

    @Test
    fun parsePrescription_hospitalDischargeSlip_extractsAllStructuredFieldsAndMedicines() {
        val dischargeSlipOcr = """
            GOVERNMENT OF PUDUCHERRY
            GENERAL HOSPITAL, KARAIKAL
            DEPARTMENT OF OTO-RHINO-LARYNGOLOGY (ENT)
            DISCHARGE SLIP
            I.P. NO. 7799
            WARD AND UNIT: ENT
            NAME: Mukesh
            AGE: 21
            SEX: M
            DATE OF ADMISSION: 12.02.2024
            DATE OF DISCHARGE: 16.02.2024
            DIAGNOSIS: (R) Chronic Otitis Media
            TREATMENT GIVEN: Cortical Mastoidectomy + Tympanoplasty
            ADVICE:
            1. Inj. Cefoperazone + Sulbactam 1.5g BD x 3 days
            2. Inj. Amikacin 500mg OD x 3 days
            3. T. Para 500 TDS x 5 days
            4. T. Pantel 40 OD (before food) x 5 days
            5. T. Chymoral Forte TDS x 5 days
            6. T. Montair LC OD (night) x 5 days
            7. Suture removal on Friday
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(dischargeSlipOcr)

        // Metadata verification
        assertNotNull(summary.doctorOrClinic)
        assertTrue(summary.doctorOrClinic!!.contains("GENERAL HOSPITAL, KARAIKAL") || summary.doctorOrClinic!!.contains("GOVERNMENT OF PUDUCHERRY"))
        assertNotNull(summary.department)
        assertTrue(summary.department!!.contains("OTO-RHINO-LARYNGOLOGY") || summary.department!!.contains("ENT"))
        assertEquals("Mukesh", summary.patientName)
        assertEquals("7799", summary.ipNo)
        assertEquals("21", summary.age)
        assertEquals("Male", summary.sex)
        assertEquals("12.02.2024", summary.admissionDate)
        assertEquals("16.02.2024", summary.dischargeDate)
        assertEquals("(R) Chronic Otitis Media", summary.diagnosis)
        assertNotNull(summary.surgeryOrProcedure)
        assertTrue(summary.surgeryOrProcedure!!.contains("Cortical Mastoidectomy"))
        assertNotNull(summary.followUp)
        assertTrue(summary.followUp!!.contains("Suture removal"))
        assertNotNull(summary.diagnosisMeaning)
        assertTrue(summary.diagnosisMeaning!!.contains("Chronic Otitis Media"))
        assertTrue(summary.diagnosisMeaning!!.contains("Mastoidectomy"))

        // Medicine list verification
        assertEquals(6, summary.medicines.size)

        // Suture removal MUST NOT be in medicines
        val medNames = summary.medicines.map { it.medicineName.lowercase() }
        assertFalse("Suture removal must not be a medicine", medNames.any { it.contains("suture") })
        assertFalse("Treatment given must not be a medicine", medNames.any { it.contains("treatment") })
        assertFalse("Advice must not be a medicine", medNames.any { it.contains("advice") })

        // Med 1: Inj. Cefoperazone + Sulbactam 1.5g
        val med1 = summary.medicines[0]
        assertTrue(med1.medicineName.contains("Cefoperazone", ignoreCase = true))
        assertEquals("1.5 g", med1.strength)
        assertEquals("Injectable (IV/IM)", med1.route)
        assertTrue(med1.frequency?.contains("BD") == true)
        assertEquals("3 days", med1.duration)
        assertNotNull(med1.uses)
        assertTrue(med1.uses!!.contains("antibiotic", ignoreCase = true))

        // Med 2: Inj. Amikacin 500mg
        val med2 = summary.medicines[1]
        assertTrue(med2.medicineName.contains("Amikacin", ignoreCase = true))
        assertEquals("500 mg", med2.strength)
        assertEquals("Injectable (IV/IM)", med2.route)
        assertTrue(med2.frequency?.contains("OD") == true)
        assertEquals("3 days", med2.duration)
        assertNotNull(med2.warnings)

        // Med 3: T. Para 500
        val med3 = summary.medicines[2]
        assertTrue(med3.medicineName.contains("Para", ignoreCase = true))
        assertEquals("500 mg", med3.strength)
        assertEquals("Oral", med3.route)
        assertTrue(med3.frequency?.contains("TDS") == true)
        assertEquals("5 days", med3.duration)
        assertNotNull(med3.uses)
        assertTrue(med3.uses!!.contains("pain", ignoreCase = true) || med3.uses!!.contains("fever", ignoreCase = true))

        // Med 4: T. Pantel 40
        val med4 = summary.medicines[3]
        assertTrue(med4.medicineName.contains("Pantel", ignoreCase = true))
        assertEquals("40 mg", med4.strength)
        assertEquals("Before meals", med4.mealInstructions)
        assertTrue(med4.frequency?.contains("OD") == true)
        assertEquals("5 days", med4.duration)

        // Med 5: T. Chymoral Forte
        val med5 = summary.medicines[4]
        assertTrue(med5.medicineName.contains("Chymoral", ignoreCase = true))
        assertTrue(med5.frequency?.contains("TDS") == true)
        assertEquals("5 days", med5.duration)
        assertNotNull(med5.uses)
        assertTrue(med5.uses!!.contains("inflammation", ignoreCase = true) || med5.uses!!.contains("swelling", ignoreCase = true))

        // Med 6: T. Montair LC
        val med6 = summary.medicines[5]
        assertTrue(med6.medicineName.contains("Montair", ignoreCase = true))
        assertTrue(med6.frequency?.contains("OD") == true)
        assertEquals("5 days", med6.duration)
        assertNotNull(med6.uses)
    }
}
