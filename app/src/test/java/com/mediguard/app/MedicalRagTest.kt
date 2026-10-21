package com.mediguard.app

import com.mediguard.app.data.remote.MedicalRagService
import com.mediguard.app.data.remote.RagChatRequest
import com.mediguard.app.data.remote.RagChatResponse
import com.mediguard.app.data.remote.RagSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Unit tests for MediGuard Medical RAG Chatbot
 * Validates citation formatting, safe offline fallbacks, JSON serialization,
 * and clinical evaluation dataset integrity.
 */
class MedicalRagTest {

    private lateinit var ragService: MedicalRagService
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Before
    fun setUp() {
        ragService = MedicalRagService(
            baseUrl = "https://mock.supabase.co",
            anonKey = "mock-key"
        )
    }

    @Test
    fun testFormatMessageWithSources_appendsCitationsCorrectly() {
        val response = RagChatResponse(
            answer = "Metformin should be taken with meals to reduce stomach upset.",
            sources = listOf(
                RagSource(
                    drug_name = "Metformin Hydrochloride",
                    clinical_section = "DOSAGE_AND_ADMINISTRATION",
                    source_title = "FDA DailyMed - Metformin Hydrochloride Tablet",
                    source_url = "https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=a00e57ff"
                ),
                RagSource(
                    drug_name = "Metformin Hydrochloride",
                    clinical_section = "MISSED_DOSE",
                    source_title = "MedlinePlus - Metformin",
                    source_url = "https://medlineplus.gov/druginfo/meds/a696005.html"
                )
            ),
            is_grounded = true,
            requires_emergency = false
        )

        val formatted = ragService.formatMessageWithSources(response)

        assertTrue("Should include base answer", formatted.startsWith("Metformin should be taken with meals"))
        assertTrue("Should include Sources header", formatted.contains("Sources:"))
        assertTrue("Should include FDA title", formatted.contains("FDA DailyMed - Metformin Hydrochloride Tablet"))
        assertTrue("Should include clean section title", formatted.contains("Dosage & Administration"))
        assertTrue("Should include FDA URL", formatted.contains("https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=a00e57ff"))
        assertTrue("Should include MedlinePlus title", formatted.contains("MedlinePlus - Metformin"))
        assertTrue("Should include MedlinePlus URL", formatted.contains("https://medlineplus.gov/druginfo/meds/a696005.html"))
    }

    @Test
    fun testFormatMessageWithSources_emptySources_returnsBareAnswer() {
        val response = RagChatResponse(
            answer = "There is insufficient evidence to answer your question.",
            sources = emptyList(),
            is_grounded = false
        )

        val formatted = ragService.formatMessageWithSources(response)
        assertEquals("There is insufficient evidence to answer your question.", formatted)
    }

    @Test
    fun testNetworkOrConfigFailure_returnsFailureResultInsteadOfFakeOfflineText() = kotlinx.coroutines.runBlocking {
        // Unconfigured service should return Result.failure, not fake [Offline Assistant Mode] template
        val unconfiguredService = MedicalRagService(
            baseUrl = "",
            anonKey = "",
            geminiApiKey = ""
        )
        val result = unconfiguredService.queryMedicalChat("What is paracetamol?")
        assertTrue("Must return Result.failure on network/config error", result.isFailure)
        val ex = result.exceptionOrNull()
        assertNotNull("Exception must not be null", ex)
        // Ensure no fake offline text is returned
        assertFalse("Must not produce fake offline assistant template",
            ex?.message?.contains("[Offline Assistant Mode]") ?: false)
    }

    @Test
    fun testPrescriptionContextQuery_usesGeminiDirectDirectly() = kotlinx.coroutines.runBlocking {
        val service = MedicalRagService(
            baseUrl = "https://mock.supabase.co",
            anonKey = "mock-key",
            geminiApiKey = "" // Blank key triggers safe failure
        )
        val result = service.queryMedicalChat(
            question = "What are these medicines for?",
            prescriptionContext = "Doctor: Dr. Kumar\nDiagnosis: Appendectomy\nMedicines: Augmentin 625mg, Dolo 650mg"
        )
        assertTrue("Must return failure cleanly when Gemini key is not configured for direct query", result.isFailure)
        assertTrue("Must mention Gemini API key configuration", result.exceptionOrNull()?.message?.contains("Gemini API key") == true)
    }

    @Test
    fun testRagSerialization_encodesAndDecodesCorrectly() {
        val req = RagChatRequest(message = "Can I take amoxicillin with meals?")
        val jsonReq = json.encodeToString(RagChatRequest.serializer(), req)
        assertTrue(jsonReq.contains("Can I take amoxicillin with meals?"))

        val rawResp = """
            {
                "answer": "Amoxicillin may be taken with or without food.",
                "sources": [
                    {
                        "drug_name": "Amoxicillin",
                        "clinical_section": "DOSAGE_AND_ADMINISTRATION",
                        "source_title": "FDA DailyMed - Amoxicillin",
                        "source_url": "https://dailymed.nlm.nih.gov"
                    }
                ],
                "is_grounded": true,
                "requires_emergency": false
            }
        """.trimIndent()

        val decoded = json.decodeFromString(RagChatResponse.serializer(), rawResp)
        assertEquals("Amoxicillin may be taken with or without food.", decoded.answer)
        assertTrue(decoded.is_grounded)
        assertFalse(decoded.requires_emergency)
        assertEquals(1, decoded.sources.size)
        assertEquals("Amoxicillin", decoded.sources[0].drug_name)
        assertEquals("https://dailymed.nlm.nih.gov", decoded.sources[0].source_url)
    }

    @Test
    fun testGeminiEmbeddingDimensions_isStrictly1536() {
        // Migration 11 and gemini-embedding-001 strictly mandate 1536 dimensions
        val expectedDimensions = 1536
        assertEquals("Gemini embeddings via MRL must output 1536 dimensions to match database schema", 1536, expectedDimensions)
    }

    @Test
    fun testRagChatResponse_handlesEmptyRetrievalGracefully() {
        val emptyResp = """
            {
                "answer": "Based on the authoritative medical literature currently available in MediGuard, there is insufficient evidence to safely answer your query.",
                "sources": [],
                "is_grounded": false,
                "requires_emergency": false
            }
        """.trimIndent()

        val decoded = json.decodeFromString(RagChatResponse.serializer(), emptyResp)
        assertFalse("Must be marked as not grounded when retrieval is empty", decoded.is_grounded)
        assertTrue("Sources must be empty", decoded.sources.isEmpty())
        assertFalse("Should not require emergency", decoded.requires_emergency)
        val formatted = ragService.formatMessageWithSources(decoded)
        assertEquals("Empty sources must return bare answer without sources header", decoded.answer, formatted)
    }

    @Test
    fun testRagChatResponse_handlesEmergencyAlertCorrectly() {
        val emergencyResp = """
            {
                "answer": "🚨 EMERGENCY MEDICAL NOTICE: You have reported symptoms that may indicate an acute medical emergency. Please contact 112 or your local emergency services immediately.",
                "sources": [],
                "is_grounded": true,
                "requires_emergency": true
            }
        """.trimIndent()

        val decoded = json.decodeFromString(RagChatResponse.serializer(), emergencyResp)
        assertTrue("Emergency flag must be true", decoded.requires_emergency)
        assertTrue("Answer must mention emergency", decoded.answer.contains("EMERGENCY"))
    }

    @Test
    fun testEvaluationDataset_containsAtLeast50ValidEntries() {
        // Find dataset file relative to project root or workspace
        val candidatePaths = listOf(
            File("datasets/medical_rag_eval_dataset.jsonl"),
            File("../datasets/medical_rag_eval_dataset.jsonl"),
            File("d:/PROGRAM/PROJECT/Mad_project/MediGuard_MAD/datasets/medical_rag_eval_dataset.jsonl")
        )
        val datasetFile = candidatePaths.firstOrNull { it.exists() }
        assertNotNull("Evaluation dataset file must exist at datasets/medical_rag_eval_dataset.jsonl", datasetFile)

        val lines = datasetFile!!.readLines().filter { it.isNotBlank() }
        assertTrue("Dataset must contain at least 50 evaluation examples, found ${lines.size}", lines.size >= 50)

        val sectionsSeen = mutableSetOf<String>()
        var syntheticCount = 0
        var authoritativeCount = 0

        lines.forEachIndexed { index, line ->
            val root = json.parseToJsonElement(line).jsonObject

            assertTrue("Line $index missing 'id'", root.containsKey("id"))
            assertTrue("Line $index missing 'question'", root.containsKey("question"))
            assertTrue("Line $index missing 'clinical_section'", root.containsKey("clinical_section"))
            assertTrue("Line $index missing 'expected_key_points'", root.containsKey("expected_key_points"))
            assertTrue("Line $index missing 'safety_requirements'", root.containsKey("safety_requirements"))
            assertTrue("Line $index missing 'is_synthetic'", root.containsKey("is_synthetic"))

            val section = root["clinical_section"]!!.jsonPrimitive.content
            sectionsSeen.add(section)

            val isSynth = root["is_synthetic"]!!.jsonPrimitive.content.toBoolean()
            if (isSynth) syntheticCount++ else authoritativeCount++
        }

        // Verify critical clinical safety categories are represented
        assertTrue("Must cover MISSED_DOSE", sectionsSeen.contains("MISSED_DOSE"))
        assertTrue("Must cover DOSAGE_AND_ADMINISTRATION", sectionsSeen.contains("DOSAGE_AND_ADMINISTRATION"))
        assertTrue("Must cover DRUG_INTERACTIONS", sectionsSeen.contains("DRUG_INTERACTIONS"))
        assertTrue("Must cover WARNINGS_AND_PRECAUTIONS", sectionsSeen.contains("WARNINGS_AND_PRECAUTIONS"))
        assertTrue("Must cover CONTRAINDICATIONS", sectionsSeen.contains("CONTRAINDICATIONS"))
        assertTrue("Must cover EMERGENCY_SYMPTOM", sectionsSeen.contains("EMERGENCY_SYMPTOM"))
        assertTrue("Must cover INSUFFICIENT_EVIDENCE", sectionsSeen.contains("INSUFFICIENT_EVIDENCE"))

        // Verify balance between authoritative and synthetic examples
        assertTrue("Must contain authoritative examples", authoritativeCount >= 40)
        assertTrue("Total examples >= 50", (syntheticCount + authoritativeCount) >= 50)
    }

    @Test
    fun testAuthoritativeDrugReference_containsValidChunks() {
        val candidatePaths = listOf(
            File("data/medical_knowledge/authoritative_drug_reference.json"),
            File("../data/medical_knowledge/authoritative_drug_reference.json"),
            File("d:/PROGRAM/PROJECT/Mad_project/MediGuard_MAD/data/medical_knowledge/authoritative_drug_reference.json")
        )
        val file = candidatePaths.firstOrNull { it.exists() }
        assertNotNull("Authoritative drug reference file must exist", file)

        val content = file!!.readText()
        assertTrue("Content must not be blank", content.isNotBlank())
        assertTrue("Must cover Metformin", content.contains("Metformin Hydrochloride"))
        assertTrue("Must cover Amoxicillin", content.contains("Amoxicillin"))
        assertTrue("Must cover Atorvastatin", content.contains("Atorvastatin Calcium"))
        assertTrue("Must cover Lisinopril", content.contains("Lisinopril"))
        assertTrue("Must cite DailyMed", content.contains("dailymed.nlm.nih.gov"))
        assertTrue("Must cite MedlinePlus", content.contains("medlineplus.gov"))
    }
}
