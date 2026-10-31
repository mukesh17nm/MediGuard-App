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

    @Test
    fun parsePrescription_multiLineLabels_extractsPatientDiagnosisAndProcedure() {
        val multiLineOcr = """
            GOVERNMENT GENERAL HOSPITAL
            PATIENT NAME:
            Mukesh
            AGE:
            21
            SEX:
            M
            DATE OF ADMISSION:
            12.02.2024
            DATE OF DISCHARGE:
            16.02.2024
            DIAGNOSIS:
            (R) Chronic Otitis Media
            TREATMENT GIVEN:
            Cortical Mastoidectomy + Tympanoplasty
            ADVICE:
            1. Tab Amoxicillin 500mg 1 tablet TDS x 5 days
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(multiLineOcr)

        assertEquals("Mukesh", summary.patientName)
        assertEquals("21", summary.age)
        assertEquals("Male", summary.sex)
        assertEquals("12.02.2024", summary.admissionDate)
        assertEquals("16.02.2024", summary.dischargeDate)
        assertEquals("(R) Chronic Otitis Media", summary.diagnosis)
        assertEquals("Cortical Mastoidectomy + Tympanoplasty", summary.surgeryOrProcedure)
        assertEquals(1, summary.medicines.size)
        assertEquals("Amoxicillin", summary.medicines[0].medicineName)
    }

    @Test
    fun parsePrescription_indianPrescriptionImplicitStrengths_extractedCorrectly() {
        val indianRx = """
            LifeCare Polyclinic
            Date: 18/10/2026
            Pt Name: Ramesh
            1. Tab Augmentin 625 1-0-1 for 5 days
            2. Tab Pantel 40 1-0-0 Before meals
            3. Tab Para 500 TDS x 3 days
            4. Tab Zifi 200 BD x 5 days
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(indianRx)

        assertEquals(4, summary.medicines.size)
        assertEquals("Augmentin", summary.medicines[0].medicineName)
        assertEquals("625 mg", summary.medicines[0].strength)

        assertEquals("Pantel", summary.medicines[1].medicineName)
        assertEquals("40 mg", summary.medicines[1].strength)
        assertEquals("Before meals", summary.medicines[1].mealInstructions)

        assertEquals("Para", summary.medicines[2].medicineName)
        assertEquals("500 mg", summary.medicines[2].strength)

        assertEquals("Zifi", summary.medicines[3].medicineName)
        assertEquals("200 mg", summary.medicines[3].strength)
    }

    @Test
    fun parsePrescription_unlistedMedicine_neverReportsZeroMedicinesAndFlagsConfirmation() {
        val novelRx = """
            Apollo Clinic
            Date: 19/10/2026
            1. UnlistedNovelCompound 100mg 1 tab OD x 7 days
            2. SpecialCompoundX 1 tablet twice daily for 5 days
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(novelRx)

        // Valid medicines must NEVER result in 0 medicines
        assertEquals(2, summary.medicines.size)

        val med1 = summary.medicines[0]
        assertEquals("UnlistedNovelCompound", med1.medicineName)
        assertEquals("100 mg", med1.strength)
        assertTrue("Unlisted medicine must be flagged for manual confirmation", med1.needsConfirmation)
        assertEquals(FieldConfidence.LOW, med1.confidence)

        val med2 = summary.medicines[1]
        assertEquals("SpecialCompoundX", med2.medicineName)
        assertEquals("1 tablet", med2.dosage)
        assertTrue("Unlisted medicine must be flagged for manual confirmation", med2.needsConfirmation)
        assertEquals(FieldConfidence.LOW, med2.confidence)
    }

    @Test
    fun parsePrescription_formLabelsWithStrayNumbers_strictlyExcludedFromMedicines() {
        val trickyFormOcr = """
            General Hospital
            Address: 12 G Street, Block 4C
            Sex: Female
            Age: 45 yrs
            Ward and Unit: Ward 5
            I.P. No: 9942
            Date of Admission: 10/10/2026
            Date of Discharge: 15/10/2026
            Suture removal on Friday
            
            Rx:
            1. Tab Metformin 500mg 1 tab BD x 30 days
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(trickyFormOcr)

        assertEquals(1, summary.medicines.size)
        assertEquals("Metformin", summary.medicines[0].medicineName)

        val allNames = summary.medicines.map { it.medicineName.lowercase() }
        assertFalse(allNames.any { it.contains("address") })
        assertFalse(allNames.any { it.contains("ward") })
        assertFalse(allNames.any { it.contains("suture") })
        assertFalse(allNames.any { it.contains("discharge") })
        assertFalse(allNames.any { it.contains("admission") })
    }

    @Test
    fun parsePrescription_eyeExaminationReport_excludesHappinessAndVisionMeasurements() {
        val eyeExamReport = """
            Meenakshi Eye Care Hospital
            Comprehensive Eye Examination Report
            Patient Name: Rajesh Kumar
            Age: 32 yrs  Sex: Male
            Date: 12/10/2026
            
            Visual Acuity:
            RE: 6/6  LE: 6/9
            Refraction:
            SPH: -0.50  CYL: -0.25  AXIS: 90
            Tonometry / IOP: 14 mmHg
            Slit Lamp Examination: Normal anterior segment
            Fundus: Normal optic disc and macula
            
            With Happiness
            Wishing you a speedy recovery
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(eyeExamReport)

        // Must be identified as MEDICAL_EXAMINATION
        assertEquals(com.mediguard.app.domain.model.MedicalDocumentType.MEDICAL_EXAMINATION, summary.documentType)

        // Must NOT identify "With Happiness" or vision numbers as medicines
        assertEquals(0, summary.medicines.size)

        // Must display the standard prompt warning
        assertTrue(summary.warnings.any { it.contains("No clearly identifiable prescribed medicines found") })

        val reportMd = summary.generateMarkdownReport()
        assertTrue(reportMd.contains("Medical Examination Report"))
        assertTrue(reportMd.contains("No clearly identifiable prescribed medicines found"))
        assertFalse(reportMd.contains("With Happiness"))
    }

    @Test
    fun medicalRagService_formatMessageWithSources_cleansCitationsAndLimitsToTwo() {
        val ragService = com.mediguard.app.data.remote.MedicalRagService()
        val response = com.mediguard.app.data.remote.RagChatResponse(
            answer = "Paracetamol is commonly used to treat mild to moderate pain and fever.",
            sources = listOf(
                com.mediguard.app.data.remote.RagSource(
                    drug_name = "Paracetamol",
                    clinical_section = "[INDICATIONSANDUSAGE]",
                    source_title = "FDA DailyMed Paracetamol",
                    source_url = "https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=paracetamol-1"
                ),
                com.mediguard.app.data.remote.RagSource(
                    drug_name = "Paracetamol",
                    clinical_section = "[DOSAGEANDADMINISTRATION]",
                    source_title = "DailyMed Dosage Guidelines",
                    source_url = "https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=paracetamol-2"
                ),
                com.mediguard.app.data.remote.RagSource(
                    drug_name = "Paracetamol",
                    clinical_section = "[WARNINGSANDPRECAUTIONS]",
                    source_title = "DailyMed Warnings",
                    source_url = "https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=paracetamol-3"
                )
            ),
            is_grounded = true
        )

        val formatted = ragService.formatMessageWithSources(response)

        // Must not contain raw database tags
        assertFalse("Raw database tags must be stripped", formatted.contains("[INDICATIONSANDUSAGE]"))
        assertTrue("Formatted title must be used", formatted.contains("Indications & Usage"))

        // Must be limited to max 2 sources
        val bulletCount = formatted.split("\n• ").size - 1
        assertEquals("Should be capped at 2 citations", 2, bulletCount)
    }

    @Test
    fun medicalRagService_formatMessageWithSources_omitsSourcesForGreetings() {
        val ragService = com.mediguard.app.data.remote.MedicalRagService()
        val response = com.mediguard.app.data.remote.RagChatResponse(
            answer = "Hello! How can I assist you with your health today?",
            sources = listOf(
                com.mediguard.app.data.remote.RagSource(
                    drug_name = "General Reference",
                    source_title = "Medical Guide"
                )
            ),
            is_grounded = false
        )

        val formatted = ragService.formatMessageWithSources(response)
        assertFalse("Casual greetings must not append sources", formatted.contains("**Sources:**"))
    }

    @Test
    fun parsePrescription_multiMedicinePrescription_extractsAllFourIndependently() {
        val complexRx = """
            City Multidisciplinary Clinic
            Dr. S. K. Gupta, MBBS, MS
            Date: 20/10/2026
            Patient: Aarav Sharma (Male • 35 yrs)
            Diagnosis: Acute Rhinosinusitis with Conjunctivitis
            
            Rx:
            1. Tab Augmentin 625mg 1 tablet BD x 5 days After meals
            2. Syr Paracetamol 120mg/5ml 5 ml TDS x 3 days
            3. Moxifloxacin Eye Drops 0.5% 1 drop TID x 7 days
            4. Cap Pantoprazole 40mg 1 capsule OD x 10 days Before meals
            
            Advice: Drink plenty of warm fluids. Avoid cold water.
            Review on 26/10/2026
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(complexRx)

        // Verify metadata separation
        assertTrue(summary.doctorOrClinic?.contains("Clinic") == true || summary.doctorOrClinic?.contains("Gupta") == true)
        assertEquals("Aarav Sharma", summary.patientName)
        assertEquals("Male", summary.sex)
        assertEquals("35 yrs", summary.age)
        assertEquals("Acute Rhinosinusitis with Conjunctivitis", summary.diagnosis)
        assertTrue(summary.followUp?.contains("26/10/2026") == true)

        // All 4 medicines must be extracted, not just the first one
        assertEquals("Must extract all 4 prescribed medications", 4, summary.medicines.size)

        // Med 1: Augmentin tablet
        val med1 = summary.medicines[0]
        assertEquals("Augmentin", med1.medicineName)
        assertEquals("625 mg", med1.strength)
        assertEquals("1 tablet", med1.dosage)
        assertEquals("Oral", med1.route)
        assertTrue(med1.frequency?.contains("BD") == true)
        assertEquals("5 days", med1.duration)
        assertEquals("After meals", med1.mealInstructions)

        // Med 2: Paracetamol syrup
        val med2 = summary.medicines[1]
        assertEquals("Paracetamol", med2.medicineName)
        assertEquals("120 mg/5ml", med2.strength)
        assertEquals("5 ml", med2.dosage)
        assertEquals("Oral", med2.route)
        assertTrue(med2.frequency?.contains("TDS") == true)
        assertEquals("3 days", med2.duration)

        // Med 3: Moxifloxacin eye drops
        val med3 = summary.medicines[2]
        assertTrue(med3.medicineName.contains("Moxifloxacin"))
        assertTrue(med3.strength?.contains("0.5") == true)
        assertEquals("1 drop", med3.dosage)
        assertEquals("Ophthalmic/Otic Drops", med3.route)
        assertTrue(med3.frequency?.contains("TID") == true)
        assertEquals("7 days", med3.duration)

        // Med 4: Pantoprazole capsule
        val med4 = summary.medicines[3]
        assertEquals("Pantoprazole", med4.medicineName)
        assertEquals("40 mg", med4.strength)
        assertEquals("1 capsule", med4.dosage)
        assertEquals("Oral", med4.route)
        assertTrue(med4.frequency?.contains("OD") == true)
        assertEquals("10 days", med4.duration)
        assertEquals("Before meals", med4.mealInstructions)

        // Verify original OCR text is preserved
        assertTrue(summary.rawOcrText.contains("Acute Rhinosinusitis"))
        assertTrue(med1.sourceText.contains("Augmentin 625mg"))
    }

    @Test
    fun parsePrescription_rxHandBdHandwrittenMedicines_recognizedAndGrounded() {
        // Prescriptions with brand names present in the RxHandBD dataset
        val rxHandPrescription = """
            Green Life Hospital
            Date: 20/10/2026
            Patient: Ananya Roy
            
            Rx:
            1. Tab Napa 500mg 1 tab TDS
            2. Tab Rivotril 0.5mg 1 tab HS
            3. Tab Indever 40mg 1 tab BD
            4. Tab Nexcital 10mg 1 tab OD
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(rxHandPrescription)
        assertEquals(4, summary.medicines.size)

        val names = summary.medicines.map { it.medicineName }
        assertTrue(names.contains("Napa"))
        assertTrue(names.contains("Rivotril"))
        assertTrue(names.contains("Indever"))
        assertTrue(names.contains("Nexcital"))

        // Napa grounds to Paracetamol
        val napaInfo = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.findDrugInfo("Napa")
        assertNotNull(napaInfo)
        assertEquals("Paracetamol", napaInfo?.genericName)

        // Rivotril grounds to Clonazepam
        val rivoInfo = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.findDrugInfo("Rivotril")
        assertNotNull(rivoInfo)
        assertEquals("Clonazepam", rivoInfo?.genericName)

        // Indever grounds to Propranolol
        val indeverInfo = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.findDrugInfo("Indever")
        assertNotNull(indeverInfo)
        assertEquals("Propranolol", indeverInfo?.genericName)

        // Nexcital grounds to Escitalopram
        val nexcitalInfo = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.findDrugInfo("Nexcital")
        assertNotNull(nexcitalInfo)
        assertEquals("Escitalopram", nexcitalInfo?.genericName)
    }

    @Test
    fun parseEyeReport_comprehensiveOphthalmology_generatesAccurateSummaryWithoutHallucination() {
        val ocrEyeDoc = """
            Sankara Nethralaya Eye Care
            Ophthalmology Clinical Examination
            Patient: Vikram Seth
            Date: 18/10/2026
            
            Visual Acuity:
            RE: 6/6 N6
            LE: 6/9 N8
            
            Refraction:
            RE SPH: -0.50 CYL: -0.25 AXIS: 90
            LE SPH: -0.75 CYL: -0.50 AXIS: 180
            
            Tonometry:
            IOP: RE 14 mmHg, LE 15 mmHg (NCT)
            
            Slit Lamp Examination: Normal anterior segment, cornea clear, crystalline lens clear
            Fundus: Normal optic disc and macula, retina flat WNL
            
            Advice: Spectacles prescribed for computer use. Review after 1 year.
        """.trimIndent()

        val eyeReport = com.mediguard.app.util.EyeReportParser.parseEyeReport(ocrEyeDoc)
        assertTrue("Eye report must detect findings", eyeReport.hasFindings())

        // Visual Acuity
        assertEquals(2, eyeReport.visualAcuity.size)
        assertEquals("Right Eye (OD)", eyeReport.visualAcuity[0].eye)
        assertEquals("6/6", eyeReport.visualAcuity[0].distanceVision)
        assertEquals("N6", eyeReport.visualAcuity[0].nearVision)
        assertEquals("Left Eye (OS)", eyeReport.visualAcuity[1].eye)
        assertEquals("6/9", eyeReport.visualAcuity[1].distanceVision)
        assertEquals("N8", eyeReport.visualAcuity[1].nearVision)

        // Refraction
        assertEquals(2, eyeReport.refraction.size)
        assertEquals("-0.50", eyeReport.refraction[0].sphere)
        assertEquals("-0.25", eyeReport.refraction[0].cylinder)
        assertEquals("90°", eyeReport.refraction[0].axis)

        // Tonometry
        assertNotNull(eyeReport.intraocularPressure)
        assertEquals("14 mmHg", eyeReport.intraocularPressure?.rightEyeIop)
        assertEquals("15 mmHg", eyeReport.intraocularPressure?.leftEyeIop)

        // Slit lamp & Fundus
        assertTrue(eyeReport.anteriorSegmentFindings?.contains("cornea clear") == true)
        assertTrue(eyeReport.posteriorSegmentFindings?.contains("optic disc") == true)

        // Recommendations
        assertTrue(eyeReport.recommendations.any { it.contains("Spectacles prescribed") })

        // Markdown report generation
        val md = eyeReport.generateMarkdownReport()
        assertTrue(md.contains("Visual Acuity (VA)"))
        assertTrue(md.contains("Refraction / Spectacle Prescription"))
        assertTrue(md.contains("Intraocular Pressure (IOP / Tonometry)"))
        assertTrue(md.contains("14 mmHg"))

        // Must NOT hallucinate glaucoma or cataract when exam is normal
        assertFalse("Must not invent disease when exam is normal", md.contains("Glaucoma"))
        assertFalse("Must not invent cataract when lens is clear", md.contains("Cataract surgery required"))
    }

    @Test
    fun testMedicineNormalization_ocrSpellingVariations() {
        val norm1 = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.normalizeMedicineName("paracetam0l")
        assertEquals("Paracetamol", norm1)

        val norm2 = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.normalizeMedicineName("augmentin 625")
        assertEquals("Amoxicillin and Clavulanate", norm2)

        val norm3 = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.normalizeMedicineName("moxicip eye drops")
        assertEquals("Moxifloxacin", norm3)

        val norm4 = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.normalizeMedicineName("pan 40")
        assertEquals("Pantoprazole", norm4)

        // Unrecognized token preserves capitalized raw name safely
        val unknown = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.normalizeMedicineName("UnrecognizedCompoundX")
        assertEquals("UnrecognizedCompoundX", unknown)
    }

    @Test
    fun testDatasetManifest_andKnowledgeJson_existAndValid() {
        val manifestFile = listOf(
            java.io.File("datasets/dataset_manifest.json"),
            java.io.File("../datasets/dataset_manifest.json"),
            java.io.File("D:/PROGRAM/PROJECT/Mad_project/MediGuard_MAD/datasets/dataset_manifest.json")
        ).firstOrNull { it.exists() }
        assertNotNull("datasets/dataset_manifest.json must exist", manifestFile)
        val manifestText = manifestFile!!.readText()
        assertTrue(manifestText.contains("rxhandbd_handwriting_ocr"))
        assertTrue(manifestText.contains("openfda_drug_label_partitions"))
        assertTrue(manifestText.contains("rxnorm_api_service"))
        assertTrue(manifestText.contains("dailymed_spl_resources"))

        val manifestMd = listOf(
            java.io.File("datasets/DATASET_MANIFEST.md"),
            java.io.File("../datasets/DATASET_MANIFEST.md"),
            java.io.File("D:/PROGRAM/PROJECT/Mad_project/MediGuard_MAD/datasets/DATASET_MANIFEST.md")
        ).firstOrNull { it.exists() }
        assertNotNull("datasets/DATASET_MANIFEST.md must exist", manifestMd)

        val kbFile = listOf(
            java.io.File("data/medical_knowledge/structured_medicine_knowledge.json"),
            java.io.File("../data/medical_knowledge/structured_medicine_knowledge.json"),
            java.io.File("D:/PROGRAM/PROJECT/Mad_project/MediGuard_MAD/data/medical_knowledge/structured_medicine_knowledge.json")
        ).firstOrNull { it.exists() }
        assertNotNull("data/medical_knowledge/structured_medicine_knowledge.json must exist", kbFile)
        val kbText = kbFile!!.readText()
        assertTrue(kbText.contains("Paracetamol"))
        assertTrue(kbText.contains("Moxifloxacin"))
        assertTrue(kbText.contains("Carboxymethylcellulose"))
        assertTrue(kbText.contains("VERIFIED_FDA_DAILYMED_RXNORM"))
    }

    @Test
    fun testParsePrescription_multiLineMedicines_extractsAllMedicinesWithInstructions() {
        val ocrText = """
            Dr. Mehta Multispeciality Clinic
            Date: 20/10/2026
            Patient Name: Rajesh Kumar
            Diagnosis: Acute Bronchitis and Acid Peptic Disorder

            Rx:
            1. Tab Augmentin 625mg
            1 tab TDS for 5 days
            After meals

            2. Tab Pantop 40mg
            1 tab OD for 10 days
            Before breakfast

            3. Tab Dolo 650
            1-0-1 for 3 days
            SOS for fever

            4. Cap Omeprazole 20mg
            1 cap OD x 14 days
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(ocrText)

        assertEquals("Rajesh Kumar", summary.patientName)
        assertEquals(4, summary.medicines.size)

        // Med 1: Augmentin
        val med1 = summary.medicines[0]
        assertEquals("Augmentin", med1.medicineName)
        assertEquals("625 mg", med1.strength)
        assertEquals("1 tablet", med1.dosage)
        assertTrue(med1.frequency?.contains("TDS") == true)
        assertEquals("5 days", med1.duration)
        assertEquals("After meals", med1.mealInstructions)

        // Med 2: Pantop
        val med2 = summary.medicines[1]
        assertEquals("Pantop", med2.medicineName)
        assertEquals("40 mg", med2.strength)
        assertEquals("1 tablet", med2.dosage)
        assertTrue(med2.frequency?.contains("OD") == true)
        assertEquals("10 days", med2.duration)
        assertEquals("Before meals", med2.mealInstructions)

        // Med 3: Dolo
        val med3 = summary.medicines[2]
        assertEquals("Dolo", med3.medicineName)
        assertEquals("650 mg", med3.strength)
        assertTrue(med3.frequency?.contains("1-0-1") == true)
        assertEquals("3 days", med3.duration)

        // Med 4: Omeprazole
        val med4 = summary.medicines[3]
        assertEquals("Omeprazole", med4.medicineName)
        assertEquals("20 mg", med4.strength)
        assertEquals("1 capsule", med4.dosage)
        assertTrue(med4.frequency?.contains("OD") == true)
        assertEquals("14 days", med4.duration)
    }

    @Test
    fun testParsePrescription_compoundConcentrationVsPrescribedVolume() {
        val line = "Syp Paracetamol 120mg/5ml 5ml TDS x 3 days"
        val med = PrescriptionParser.parseSingleMedicineLine(line, System.currentTimeMillis())

        assertNotNull(med)
        assertEquals("Paracetamol", med!!.medicineName)
        assertEquals("120 mg/5ml", med.strength)
        assertEquals("5 ml", med.dosage)
        assertEquals("ml", med.dosageUnit)
        assertTrue(med.frequency?.contains("TDS") == true)
        assertEquals("3 days", med.duration)
    }

    @Test
    fun testParseMedicalReport_bloodTest_identifiesCBCAndFlagsAbnormalities() {
        val bloodReportText = """
            METROPOLIS CLINICAL PATHOLOGY LABORATORY
            Patient: Anita Verma (Female, 45 yrs)
            Date: 18/10/2026
            Investigation: Complete Blood Count & Biochemistry Report

            TEST PARAMETERS:
            Hemoglobin: 9.2 g/dL
            Total Leucocyte Count (TLC): 14500 /cu.mm
            Platelet Count: 280000 /cu.mm
            Fasting Blood Sugar: 142 mg/dL
            HbA1c: 7.2 %
            Serum Creatinine: 1.8 mg/dL
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(bloodReportText)

        assertEquals(com.mediguard.app.domain.model.MedicalDocumentType.BLOOD_TEST, summary.documentType)
        assertNotNull(summary.medicalReport)

        val report = summary.medicalReport!!
        val findings = report.labFindings
        assertTrue(findings.isNotEmpty())

        // Hemoglobin: 9.2 is LOW
        val hb = findings.firstOrNull { it.testName.contains("Hemoglobin") }
        assertNotNull(hb)
        assertEquals(com.mediguard.app.domain.model.LabFlag.LOW, hb?.flag)

        // TLC: 14500 is HIGH
        val tlc = findings.firstOrNull { it.testName.contains("TLC") || it.testName.contains("WBC") }
        assertNotNull(tlc)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, tlc?.flag)

        // Fasting Blood Sugar: 142 is HIGH
        val fbs = findings.firstOrNull { it.testName.contains("Fasting") }
        assertNotNull(fbs)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, fbs?.flag)

        // Serum Creatinine: 1.8 is HIGH
        val creat = findings.firstOrNull { it.testName.contains("Creatinine") }
        assertNotNull(creat)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, creat?.flag)

        // Markdown report verification contains Section A to E
        val md = summary.generateMarkdownReport()
        assertTrue(md.contains("Section A: Overview & Simple-Language Summary"))
        assertTrue(md.contains("Section B: Key Laboratory & Diagnostic Findings"))
        assertTrue(md.contains("Section D: What You Should Understand & Ask Your Doctor"))
        assertTrue(md.contains("Section E: Important Limitations & Uncertainties"))
    }

    @Test
    fun testParseMedicalReport_urineTest_detectsPyuriaAndProteinuria() {
        val urineReportText = """
            CITY DIAGNOSTIC CENTRE
            Patient: Sunita Patel
            Date: 19/10/2026
            Investigation: Urine Routine & Microscopy Examination Report

            Physical Examination:
            Color: Pale Yellow
            Appearance: Slightly turbid

            Chemical Examination:
            Urine Protein: 2+ Positive
            Urine Glucose: Nil

            Microscopic Examination:
            Pus cells: 15-20 /HPF
            Epithelial cells: 4-6 /HPF
            RBCs: Nil
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(urineReportText)

        assertEquals(com.mediguard.app.domain.model.MedicalDocumentType.URINE_TEST, summary.documentType)
        assertNotNull(summary.medicalReport)

        val report = summary.medicalReport!!
        val pus = report.labFindings.firstOrNull { it.testName.contains("Pus") }
        assertNotNull(pus)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, pus?.flag)

        val protein = report.labFindings.firstOrNull { it.testName.contains("Protein") }
        assertNotNull(protein)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, protein?.flag)
    }

    @Test
    fun testParseMedicalReport_imagingReport_extractsModalityAndImpression() {
        val xRayText = """
            APOLLO RADIOLOGY AND IMAGING SERVICES
            Patient Name: Vikram Singh
            Date: 15/10/2026
            Examination: X-Ray Chest PA View

            Clinical History: Productive cough and fever for 4 days.

            Findings:
            There is patchy airspace consolidation noted in the right lower zone.
            Costophrenic angles are clear.
            Cardiac silhouette is within normal limits.

            Impression:
            Right lower lobe consolidation consistent with acute bacterial pneumonia.
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(xRayText)

        assertEquals(com.mediguard.app.domain.model.MedicalDocumentType.IMAGING_REPORT, summary.documentType)
        assertNotNull(summary.medicalReport)

        val report = summary.medicalReport!!
        assertEquals("X-ray Chest (PA View)", report.modality)
        assertTrue(report.impression?.contains("pneumonia") == true)
        assertTrue(report.keyObservations.any { it.contains("consolidation") })

        val md = summary.generateMarkdownReport()
        assertTrue(md.contains("Diagnostic Imaging & Radiology Report"))
        assertTrue(md.contains("pneumonia"))
    }

    @Test
    fun testParsePrescription_dentalPrescriptionAllFourMedicinesExtracted() {
        val dentalPrescription = """
            The White Tusk Dental Clinic
            Dr. M. K. Sharma, BDS, MDS
            Patient: Sachin
            Date: 20/10/2026
            
            Rx:
            1. Tab. Augmentin 625mg  1-0-1 x 5days  (after meals)
            2. Tab. Enzoflam  1-0-1 x 5days  (after meals)
            3. Tab. Pan-D 40mg  1-0-0 x 5days  (before meals)
            4. Adv: Hexigel gum paint massage  1-0-1 x 1week
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(dentalPrescription)

        assertEquals("The White Tusk Dental Clinic", summary.doctorOrClinic)
        assertEquals("Sachin", summary.patientName)
        assertEquals(4, summary.medicines.size)

        // Med 1: Augmentin 625
        val med1 = summary.medicines[0]
        assertTrue("Name should match Augmentin", med1.medicineName.contains("Augmentin", ignoreCase = true) || med1.medicineName.contains("Amoxicillin", ignoreCase = true))
        assertEquals("625 mg", med1.strength)
        assertTrue(med1.frequency?.contains("1-0-1") == true)
        assertEquals("5 days", med1.duration)
        assertEquals("After meals", med1.mealInstructions)
        assertNotNull("Uses must be grounded", med1.uses)
        assertNotNull("Warnings must be grounded", med1.warnings)

        // Med 2: Enzoflam
        val med2 = summary.medicines[1]
        assertTrue("Name should match Enzoflam", med2.medicineName.contains("Enzoflam", ignoreCase = true))
        assertTrue(med2.frequency?.contains("1-0-1") == true)
        assertEquals("5 days", med2.duration)
        assertEquals("After meals", med2.mealInstructions)
        assertTrue("Uses must describe pain/inflammation", med2.uses?.contains("pain", ignoreCase = true) == true)

        // Med 3: Pan-D
        val med3 = summary.medicines[2]
        assertTrue("Name should match Pan-D", med3.medicineName.contains("Pan-D", ignoreCase = true) || med3.medicineName.contains("Pantoprazole", ignoreCase = true))
        assertEquals("40 mg", med3.strength)
        assertTrue(med3.frequency?.contains("1-0-0") == true)
        assertEquals("5 days", med3.duration)
        assertEquals("Before meals", med3.mealInstructions)
        assertTrue("Uses must mention GERD/acidity", med3.uses?.contains("GERD", ignoreCase = true) == true || med3.uses?.contains("acid", ignoreCase = true) == true)

        // Med 4: Hexigel
        val med4 = summary.medicines[3]
        assertTrue("Name should match Hexigel", med4.medicineName.contains("Hexigel", ignoreCase = true))
        assertTrue(med4.frequency?.contains("1-0-1") == true)
        assertEquals("1 week", med4.duration)
        assertTrue("Route should be topical", med4.route?.contains("Topical", ignoreCase = true) == true)
        assertTrue("Uses must mention gingivitis/antiseptic", med4.uses?.contains("antiseptic", ignoreCase = true) == true || med4.uses?.contains("gum", ignoreCase = true) == true)

        // Verify Markdown Report includes Things to Avoid and Natural Remedies
        val md = summary.generateMarkdownReport()
        assertTrue("Report must include Prescribed Medications header", md.contains("Prescribed Medications"))
        assertTrue("Report must include Things to Avoid section", md.contains("Things to Avoid"))
        assertTrue("Report must include Natural Remedies section", md.contains("Natural Remedies"))
    }

    @Test
    fun testParseMedicalReport_bloodPressureAndSugarGeneratesRemediesAndAvoid() {
        val labReportText = """
            METROPOLIS HEALTHCARE LAB REPORT
            Patient Name: Rakesh Patel
            Date: 18/10/2026
            
            Blood Pressure: 145/95 mmHg
            Fasting Blood Sugar: 168 mg/dL
            HbA1c: 7.8 %
            Total Cholesterol: 240 mg/dL
        """.trimIndent()

        val summary = PrescriptionParser.parsePrescriptionText(labReportText)
        assertNotNull(summary.medicalReport)

        val report = summary.medicalReport!!
        val bp = report.labFindings.firstOrNull { it.testName.contains("Blood Pressure") }
        assertNotNull("Blood pressure must be parsed", bp)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, bp?.flag)

        val sugar = report.labFindings.firstOrNull { it.testName.contains("Fasting Blood Sugar") }
        assertNotNull("Fasting blood sugar must be parsed", sugar)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, sugar?.flag)

        val hba1c = report.labFindings.firstOrNull { it.testName.contains("HbA1c") }
        assertNotNull("HbA1c must be parsed", hba1c)
        assertEquals(com.mediguard.app.domain.model.LabFlag.HIGH, hba1c?.flag)

        assertTrue("Things to avoid must contain sodium or sweets advice",
            report.thingsToAvoid.any { it.contains("Sugar") || it.contains("Sodium") })
        assertTrue("Natural remedies must contain lifestyle or diet advice",
            report.naturalRemedies.any { it.contains("Fenugreek") || it.contains("Potassium") })

        val md = report.generateMarkdownReport()
        assertTrue(md.contains("Things to Avoid"))
        assertTrue(md.contains("Natural Remedies"))
    }

    @Test
    fun testPrescriptionDrugKnowledge_asprinMatchesAspirin() {
        val drugInfo = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.findDrugInfo("asprin tablet")
        assertNotNull("Asprin spelling variation should match Aspirin", drugInfo)
        assertEquals("Aspirin", drugInfo?.genericName)
        assertTrue(drugInfo?.uses?.contains("prevention", ignoreCase = true) == true || drugInfo?.uses?.contains("pain", ignoreCase = true) == true)
        assertTrue(drugInfo?.sideEffects?.contains("bleeding", ignoreCase = true) == true || drugInfo?.sideEffects?.contains("Heartburn", ignoreCase = true) == true)
    }

    @Test
    fun testPrescriptionDrugKnowledge_rxhandbdEnhancedBrands() {
        val testPairs = listOf(
            "Rivotril 0.5mg" to "Clonazepam",
            "Nexcital 10" to "Escitalopram",
            "Indever 40" to "Propranolol",
            "Rolac 10" to "Ketorolac",
            "Emistat 4" to "Ondansetron",
            "Nexum 40" to "Esomeprazole",
            "Ceftriaxone" to "Ceftriaxone"
        )
        for ((input, expectedGeneric) in testPairs) {
            val info = com.mediguard.app.domain.medical.PrescriptionDrugKnowledge.findDrugInfo(input)
            assertNotNull("Input '$input' must match known clinical drug", info)
            assertEquals("Expected generic name for '$input'", expectedGeneric, info?.genericName)
            assertTrue("Clinical warnings must not be empty for '$input'", info?.warnings?.isNotBlank() == true)
        }
    }
}
