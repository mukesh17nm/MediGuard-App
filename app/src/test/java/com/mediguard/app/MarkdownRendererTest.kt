package com.mediguard.app

import com.mediguard.app.util.MarkdownRenderer
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for MarkdownRenderer and the 10 representative conversational scenarios.
 */
class MarkdownRendererTest {

    @Test
    fun test1_SimpleGreeting() {
        val input = "Hello! 👋 I'm your **MediGuard Assistant**. How can I help you today?"
        val output = MarkdownRenderer.render(input)

        assertNotNull(output)
        val text = output.toString()
        assertTrue("Output should contain greeting", text.contains("Hello! 👋 I'm your MediGuard Assistant"))
        assertFalse("Raw markdown asterisks should be stripped from rendered text", text.contains("**"))
    }

    @Test
    fun test2_ShortMedicineInformation() {
        val input = "**Metformin Hydrochloride** is an oral prescription medication used alongside diet and exercise to lower blood sugar in patients with type 2 diabetes."
        val output = MarkdownRenderer.render(input)

        assertNotNull(output)
        val text = output.toString()
        assertTrue("Rendered text contains medicine", text.contains("Metformin Hydrochloride"))
        assertFalse("Markdown asterisks stripped", text.contains("**"))
    }

    @Test
    fun test3_LongMedicineWarningWithBulletsAndBold() {
        val input = """
            ### Warnings & Precautions: Metformin

            ⚠️ **BOXED WARNING — LACTIC ACIDOSIS:**
            • **Rare but fatal** buildup of lactic acid in the bloodstream
            • **Risk factors:** Severe kidney impairment, excessive alcohol intake, congestive heart failure
            • **Symptoms:** Muscle pain, severe malaise, respiratory distress, hypothermia

            Always take with meals to reduce stomach upset.
        """.trimIndent()

        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertFalse("Heading hashes stripped", text.contains("###"))
        assertFalse("Raw asterisks stripped", text.contains("**"))
        assertTrue("Contains bullet points", text.contains("•"))
        assertTrue("Contains warning text", text.contains("BOXED WARNING — LACTIC ACIDOSIS"))
        assertTrue("Contains symptoms", text.contains("Muscle pain"))
    }

    @Test
    fun test4_MultipleFdaDailyMedLinks() {
        val input = """
            **Sources & References:**
            • [FDA DailyMed - Metformin Tablet](https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=a00e57ff)
            • [MedlinePlus - Metformin Guide](https://medlineplus.gov/druginfo/meds/a696005.html)
        """.trimIndent()

        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertTrue("Markdown link title rendered", text.contains("FDA DailyMed - Metformin Tablet"))
        assertTrue("MedlinePlus title rendered", text.contains("MedlinePlus - Metformin Guide"))
        assertFalse("Raw markdown bracket link syntax stripped", text.contains("[FDA DailyMed"))
        assertFalse("Raw parentheses stripped", text.contains("](https://"))
    }

    @Test
    fun test5_NumberedInstructions() {
        val input = """
            ### How to Take Your Dose:
            1. Take **one 500mg tablet** with your evening meal.
            2. Swallow whole with a full glass of water.
            3. Do not crush, chew, or split extended-release tablets.
        """.trimIndent()

        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertTrue(text.contains("1. Take one 500mg tablet"))
        assertTrue(text.contains("2. Swallow whole"))
        assertTrue(text.contains("3. Do not crush"))
        assertFalse(text.contains("###"))
        assertFalse(text.contains("**"))
    }

    @Test
    fun test6_NoSourcesResponse() {
        val input = "You can view your current daily pill schedule anytime on the Home screen."
        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertFalse(text.contains("Sources"))
        assertEquals("You can view your current daily pill schedule anytime on the Home screen.", text)
    }

    @Test
    fun test7_InsufficientEvidenceResponse() {
        val input = "Based on the authoritative medical literature currently available in MediGuard, there is **insufficient evidence** to safely answer your query regarding unverified off-label dosages. Please consult your physician."
        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertTrue(text.contains("insufficient evidence"))
        assertFalse(text.contains("**"))
    }

    @Test
    fun test8_SpecialCharactersAndMalformedMarkdown() {
        val input = "Unbalanced **bold text without closing tag and random <brackets> & symbols ***three stars* and `unclosed code"
        // Must never crash or throw exception
        val output = MarkdownRenderer.render(input)
        assertNotNull(output)
        assertTrue(output.isNotEmpty())
    }

    @Test
    fun test9_FollowUpQuestionResponse() {
        val input = "Yes, you can take **Metformin** with **Amoxicillin** as there are no known major drug interactions reported in FDA literature between these two medications."
        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertTrue(text.contains("Metformin"))
        assertTrue(text.contains("Amoxicillin"))
        assertFalse(text.contains("**"))
    }

    @Test
    fun test10_LongResponseWithTableOnMobileScreen() {
        val input = """
            ### Medication Comparison

            | Feature | Metformin | Amoxicillin |
            | :--- | :--- | :--- |
            | Class | Biguanide Antidiabetic | Penicillin Antibiotic |
            | Food | Take with meals | With or without meals |

            Always check your prescription label for specific instructions.
        """.trimIndent()

        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertTrue(text.contains("Medication Comparison"))
        assertTrue(text.contains("Class"))
        assertTrue(text.contains("Biguanide Antidiabetic"))
        assertTrue(text.contains("Penicillin Antibiotic"))
        assertFalse(text.contains("| :--- |"))
    }

    @Test
    fun test11_HideSourcesParameterStripsSourcesBlockAndUrls() {
        val inputWithSources = """
            **Amoxicillin** is an antibiotic commonly prescribed for ear and throat infections.

            **Sources:**
            • [FDA DailyMed - Amoxicillin Oral Suspension](https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=12345)
            • [MedlinePlus Drug Information](https://medlineplus.gov/druginfo/meds/a682011.html)
        """.trimIndent()

        // When hideSources = true, the sources section is cleanly removed
        val output = MarkdownRenderer.render(inputWithSources, hideSources = true)
        val text = output.toString()

        assertTrue("Contains medicine guidance", text.contains("Amoxicillin is an antibiotic"))
        assertFalse("Sources heading stripped", text.contains("Sources"))
        assertFalse("FDA DailyMed link stripped", text.contains("FDA DailyMed"))
        assertFalse("URLs stripped", text.contains("https://"))
    }

    @Test
    fun test12_HeadingsWithoutSpaceRenderCleanly() {
        val input = """
            ###Important Dosage Guidelines
            Take one tablet every morning.
        """.trimIndent()

        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertFalse("Heading hash stripped", text.contains("###"))
        assertTrue("Heading text preserved", text.contains("Important Dosage Guidelines"))
    }

    @Test
    fun test13_NestedBracketsInLinksParsedCorrectly() {
        val input = "[FDA DailyMed [WARNINGS]](https://dailymed.nlm.nih.gov/warnings)"
        val output = MarkdownRenderer.render(input)
        val text = output.toString()

        assertTrue("Label preserved", text.contains("FDA DailyMed [WARNINGS]"))
        assertFalse("URL markup stripped", text.contains("](https://"))
    }
}
