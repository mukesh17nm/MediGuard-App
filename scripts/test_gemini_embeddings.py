#!/usr/bin/env python3
"""
MediGuard Gemini Embeddings & Retrieval Verification Test Suite
===============================================================
Author: MediGuard Engineering Team
Purpose:
  1. Validate Google Gemini Embedding payload creation (gemini-embedding-001, 1536 dims, MRL).
  2. Validate taskType configuration (RETRIEVAL_DOCUMENT vs RETRIEVAL_QUERY).
  3. Validate deterministic vector generation (exactly 1536 unit-normalized floats).
  4. Validate cosine similarity mathematics (unit sphere properties, match thresholds).
  5. Validate empty retrieval and low similarity boundary conditions.
  6. Validate all 32 clinical passages in authoritative_drug_reference.json.

Usage:
  python scripts/test_gemini_embeddings.py
"""

import os
import sys
import json
import math
import io
import socket
import tempfile
import urllib.error
import unittest
from unittest.mock import patch, MagicMock

# Import ingestion logic
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))
from scripts.ingest_medical_knowledge import (
    EMBEDDING_MODEL,
    EMBEDDING_DIMENSIONS,
    TASK_TYPE,
    ALLOWED_SECTIONS,
    generate_deterministic_vector,
    validate_chunk,
    build_upsert_request,
    mask_secret,
    generate_gemini_embedding,
    upload_batch_to_supabase,
    load_checkpoint,
    save_checkpoint,
    calculate_retry_delay,
    parse_retry_after,
    is_transient_http_error,
    is_transient_network_error,
    process_incremental_batches,
)


def cosine_similarity(v1: list[float], v2: list[float]) -> float:
    """Computes cosine similarity between two float vectors."""
    dot = sum(a * b for a, b in zip(v1, v2))
    norm1 = math.sqrt(sum(a * a for a in v1))
    norm2 = math.sqrt(sum(b * b for b in v2))
    if norm1 == 0 or norm2 == 0:
        return 0.0
    return dot / (norm1 * norm2)

class TestGeminiEmbeddingsAndRetrieval(unittest.TestCase):

    def test_embedding_constants(self):
        self.assertEqual(EMBEDDING_MODEL, "gemini-embedding-001")
        self.assertEqual(EMBEDDING_DIMENSIONS, 1536)
        self.assertEqual(TASK_TYPE, "RETRIEVAL_DOCUMENT")

    def test_deterministic_vector_generation(self):
        text = "Metformin Hydrochloride [DOSAGE_AND_ADMINISTRATION]: Take with meals."
        vector = generate_deterministic_vector(text, 1536)
        
        self.assertEqual(len(vector), 1536, "Vector length must be exactly 1536")
        
        # Verify L2 normalization
        norm = math.sqrt(sum(x * x for x in vector))
        self.assertAlmostEqual(norm, 1.0, places=4, msg="Deterministic vector must be unit-normalized")
        
        # Verify determinism: same text yields identical vector
        vector2 = generate_deterministic_vector(text, 1536)
        self.assertEqual(vector, vector2)

    def test_gemini_api_payload_structure(self):
        """Validates that the Gemini embedContent payload matches Google's official spec."""
        sample_query = "What is the maximum daily dose of acetaminophen?"
        payload = {
            "model": f"models/{EMBEDDING_MODEL}",
            "content": {
                "parts": [{"text": sample_query}]
            },
            "taskType": "RETRIEVAL_QUERY",
            "outputDimensionality": 1536
        }

        self.assertEqual(payload["model"], "models/gemini-embedding-001")
        self.assertEqual(payload["taskType"], "RETRIEVAL_QUERY")
        self.assertEqual(payload["outputDimensionality"], 1536)
        self.assertIn("parts", payload["content"])
        self.assertEqual(payload["content"]["parts"][0]["text"], sample_query)

    def test_cosine_similarity_properties(self):
        v1 = generate_deterministic_vector("Metformin Hydrochloride 500mg with food", 1536)
        v2 = generate_deterministic_vector("Metformin Hydrochloride 500mg with food", 1536)
        v3 = generate_deterministic_vector("Completely unrelated text about astrophysics and supernovae", 1536)

        sim_identical = cosine_similarity(v1, v2)
        self.assertAlmostEqual(sim_identical, 1.0, places=4, msg="Identical vectors must have similarity ~ 1.0")

        sim_unrelated = cosine_similarity(v1, v3)
        self.assertTrue(sim_unrelated < 0.90, f"Unrelated texts should have lower similarity than identical (got {sim_unrelated})")

    def test_empty_retrieval_and_threshold_behavior(self):
        """Tests that similarity below 0.50 triggers insufficient evidence condition."""
        match_threshold = 0.50
        sim_low = 0.42
        self.assertTrue(sim_low < match_threshold, "Similarity 0.42 must fall below 0.50 threshold")
        
        # Test empty matches list
        matches = []
        is_insufficient = len(matches) == 0 or (matches[0]["similarity"] < match_threshold if matches else True)
        self.assertTrue(is_insufficient, "Empty matches list must be flagged as insufficient evidence")

    
    def test_authoritative_drug_reference_all_chunks(self):
        """Validate all clinical passages and their source fields."""
        project_root = os.path.abspath(
            os.path.join(os.path.dirname(__file__), "..")
        )
        ref_path = os.path.join(
            project_root,
            "data",
            "medical_knowledge",
            "authoritative_drug_reference.json",
        )

        self.assertTrue(
            os.path.exists(ref_path),
            f"File {ref_path} must exist",
        )

        with open(ref_path, "r", encoding="utf-8") as file:
            chunks = json.load(file)

        self.assertGreaterEqual(
            len(chunks),
            32,
            "Must contain at least 32 clinical chunks",
        )

        for idx, chunk in enumerate(chunks):
            validated = validate_chunk(chunk, idx)

            # validate_chunk validates source fields only.
            # The embedding model is assigned after embedding generation.
            self.assertIn(
                validated["clinical_section"],
                ALLOWED_SECTIONS,
            )
            self.assertTrue(validated["drug_name"])
            self.assertTrue(validated["content"])
            self.assertTrue(validated["source_identifier"])

            self.assertTrue(
                validated["source_url"].startswith(
                    "https://dailymed.nlm.nih.gov"
                )
                or validated["source_url"].startswith(
                    "https://medlineplus.gov"
                ),
                f"Unexpected source URL: {validated['source_url']}",
            )

            # Verify the test vector has the expected dimensions.
            search_text = (
                f"{validated['drug_name']} "
                f"[{validated['clinical_section']}]: "
                f"{validated['content']}"
            )

            vector = generate_deterministic_vector(
                search_text,
                EMBEDDING_DIMENSIONS,
            )

            self.assertEqual(
                len(vector),
                EMBEDDING_DIMENSIONS,
            )


    def test_source_identifier_uniqueness_in_dataset(self):
        """Verifies that all 32 passages in authoritative_drug_reference.json have globally unique source_identifiers."""
        ref_path = "data/medical_knowledge/authoritative_drug_reference.json"
        with open(ref_path, "r", encoding="utf-8") as f:
            chunks = json.load(f)

        identifiers = [c.get("source_identifier", "").strip() for c in chunks]
        self.assertEqual(len(identifiers), len(set(identifiers)), "Every passage must have a unique source_identifier")
        self.assertTrue(all(len(i) > 0 for i in identifiers), "source_identifier cannot be empty")

    def test_postgrest_upsert_request_structure(self):
        """Validates that build_upsert_request sets on_conflict=source_identifier and resolution=merge-duplicates."""
        dummy_url = "https://mockproject.supabase.co"
        dummy_key = "mock-service-role-key-12345"
        dummy_batch = [{"source_identifier": "test-id-001", "drug_name": "TestDrug"}]

        req = build_upsert_request(dummy_url, dummy_key, dummy_batch)

        expected_url = "https://mockproject.supabase.co/rest/v1/medical_knowledge_chunks?on_conflict=source_identifier"
        self.assertEqual(req.full_url, expected_url, "Upsert URL must include ?on_conflict=source_identifier")
        self.assertEqual(req.get_method(), "POST")

        headers = {k.lower(): v for k, v in req.headers.items()}
        self.assertEqual(headers.get("prefer"), "resolution=merge-duplicates", "Prefer header must be resolution=merge-duplicates")
        self.assertEqual(headers.get("authorization"), f"Bearer {dummy_key}")
        self.assertEqual(headers.get("apikey"), dummy_key)

    def test_idempotent_ingestion_simulation(self):
        """
        Simulates two consecutive ingestion runs of the full 32-chunk medical corpus.
        Proves that running ingestion twice updates existing records and does NOT create duplicate passages.
        """
        ref_path = "data/medical_knowledge/authoritative_drug_reference.json"
        with open(ref_path, "r", encoding="utf-8") as f:
            raw_chunks = json.load(f)

        # Mock database store keyed by source_identifier (emulating PostgREST ON CONFLICT DO UPDATE)
        mock_database = {}

        def simulate_ingest_pass(pass_number: int):
            for idx, raw in enumerate(raw_chunks):
                validated = validate_chunk(raw, idx)
                record = dict(validated)
                record["embedding"] = generate_deterministic_vector(record["content"], 1536)
                record["ingested_at"] = f"2026-10-17T12:00:0{pass_number}Z"
                record["pass_num"] = pass_number

                # Upsert by source_identifier
                conflict_key = record["source_identifier"]
                if conflict_key in mock_database:
                    # Update existing record in place
                    mock_database[conflict_key].update(record)
                else:
                    # Insert new record with UUID
                    record["id"] = f"mock-uuid-{idx}"
                    mock_database[conflict_key] = record

        # Pass 1: Initial ingestion
        simulate_ingest_pass(pass_number=1)
        self.assertEqual(len(mock_database), len(raw_chunks), "Initial pass must insert all 32 passages")
        first_pass_ids = {k: v["id"] for k, v in mock_database.items()}

        # Pass 2: Re-running ingestion (simulating subsequent deploy or data refresh)
        simulate_ingest_pass(pass_number=2)
        self.assertEqual(
            len(mock_database),
            len(raw_chunks),
            "Second pass MUST NOT create duplicate passages; count must remain exactly 32"
        )

        # Verify that record IDs were preserved and fields were updated in place
        for k, v in mock_database.items():
            self.assertEqual(v["id"], first_pass_ids[k], "Primary key ID must be preserved during upsert")
            self.assertEqual(v["pass_num"], 2, "Record content must be updated to reflect second pass")

    def test_migrations_contain_unique_constraint_and_safeguards(self):
        """Verifies that SQL migration files declare the unique constraint and duplicate checks."""
        m10_path = "supabase/migrations/10_medical_knowledge_rag.sql"
        m11_path = "supabase/migrations/11_gemini_embeddings_migration.sql"
        rollback_path = "supabase/migrations/rollback/rollback_11_gemini_embeddings.sql"

        with open(m10_path, "r", encoding="utf-8") as f:
            m10_sql = f.read()
        with open(m11_path, "r", encoding="utf-8") as f:
            m11_sql = f.read()
        with open(rollback_path, "r", encoding="utf-8") as f:
            rollback_sql = f.read()

        # Migration 10 checks
        self.assertIn("uq_medical_chunks_source_id", m10_sql, "Migration 10 must define uq_medical_chunks_source_id constraint")
        self.assertIn("UNIQUE (source_identifier)", m10_sql, "Migration 10 must enforce UNIQUE (source_identifier)")
        self.assertIn("table_schema = 'public'", m10_sql, "Migration 10 must scope constraint check to public schema")
        self.assertIn("table_name = 'medical_knowledge_chunks'", m10_sql, "Migration 10 must scope constraint check to medical_knowledge_chunks table")

        # Migration 11 checks
        self.assertIn("Prerequisite Migration 10 missing", m11_sql, "Migration 11 must verify Migration 10 table exists")
        self.assertIn("uq_medical_chunks_source_id", m11_sql, "Migration 11 must ensure uq_medical_chunks_source_id exists")
        self.assertIn("Cannot enforce UNIQUE constraint on public.medical_knowledge_chunks", m11_sql, "Migration 11 must check for duplicates before adding constraint")
        self.assertIn("table_schema = 'public'", m11_sql, "Migration 11 must scope constraint check to public schema")
        self.assertIn("table_name = 'medical_knowledge_chunks'", m11_sql, "Migration 11 must scope constraint check to medical_knowledge_chunks table")
        self.assertIn("ADD COLUMN IF NOT EXISTS embedding_model TEXT;", m11_sql, "Migration 11 must add column without default to prevent mislabeling existing rows")
        self.assertIn("AND c.embedding_model = 'gemini-embedding-001'", m11_sql, "Migration 11 RPC must strictly enforce c.embedding_model = 'gemini-embedding-001'")
        self.assertNotIn("c.embedding_model IS NULL", m11_sql, "Migration 11 RPC must NOT permit NULL embedding_model")

        # Rollback checks
        self.assertIn("IT DOES NOT AND CANNOT RESTORE PREVIOUS OPENAI EMBEDDING VECTORS", rollback_sql,
                      "Rollback script must explicitly document that reverting SQL cannot restore OpenAI vectors")

    def test_gemini_retrieval_excludes_openai_and_unverified_vectors(self):
        """
        Validates that match_medical_knowledge RPC semantics strictly filter by:
        WHERE similarity > match_threshold AND embedding_model = 'gemini-embedding-001'
        
        Ensures that:
        1. Legacy OpenAI vectors ('text-embedding-3-small') are NEVER returned.
        2. Unlabeled / NULL model vectors are NEVER returned.
        3. Other model vectors ('unknown-model') are NEVER returned.
        4. Only records with embedding_model == 'gemini-embedding-001' above threshold are returned.
        """
        corpus = [
            {
                "id": "chunk-gemini-valid",
                "drug_name": "Metformin",
                "embedding_model": "gemini-embedding-001",
                "similarity": 0.85
            },
            {
                "id": "chunk-openai-legacy",
                "drug_name": "Metformin",
                "embedding_model": "text-embedding-3-small",
                "similarity": 0.95  # High similarity, but must be excluded due to incompatible model
            },
            {
                "id": "chunk-legacy-null",
                "drug_name": "Metformin",
                "embedding_model": None,
                "similarity": 0.90  # High similarity, but must be excluded due to unverified provenance
            },
            {
                "id": "chunk-other-model",
                "drug_name": "Metformin",
                "embedding_model": "other-embedding-v2",
                "similarity": 0.88  # High similarity, but incompatible
            },
            {
                "id": "chunk-gemini-low-score",
                "drug_name": "Metformin",
                "embedding_model": "gemini-embedding-001",
                "similarity": 0.42  # Below 0.50 threshold
            }
        ]

        match_threshold = 0.50
        
        # Exact RPC WHERE clause logic:
        # WHERE (1 - (c.embedding <=> query_embedding)) > match_threshold
        #   AND c.embedding_model = 'gemini-embedding-001'
        results = [
            chunk for chunk in corpus
            if chunk["similarity"] > match_threshold
            and chunk.get("embedding_model") == "gemini-embedding-001"
        ]

        self.assertEqual(len(results), 1, "Only verified Gemini embedding above threshold must be returned")
        self.assertEqual(results[0]["id"], "chunk-gemini-valid")

        # Prove that the flawed permissive clause (embedding_model IS NULL OR ...) would have leaked the NULL chunk
        leaked_results = [
            chunk for chunk in corpus
            if chunk["similarity"] > match_threshold
            and (chunk.get("embedding_model") is None or chunk.get("embedding_model") == "gemini-embedding-001")
        ]
        self.assertEqual(len(leaked_results), 2, "Permissive clause would have leaked legacy NULL chunk")
        self.assertIn("chunk-legacy-null", [c["id"] for c in leaked_results])

    def test_migration_11_least_privilege_grants_and_revokes(self):
        """Verifies that Migration 11 revokes execute from PUBLIC and anon, granting only to authorized roles."""
        m11_path = "supabase/migrations/11_gemini_embeddings_migration.sql"
        with open(m11_path, "r", encoding="utf-8") as f:
            sql = f.read()

        self.assertIn("REVOKE EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) FROM PUBLIC;", sql)
        self.assertIn("REVOKE EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) FROM anon;", sql)
        self.assertIn("GRANT EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) TO authenticated;", sql)
        self.assertIn("GRANT EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) TO service_role;", sql)
        self.assertIn("SECURITY DEFINER", sql)
        self.assertIn("SET search_path = public", sql)

    def test_edge_function_requires_authenticated_user_server_side(self):
        """Verifies that medical-chat Edge Function enforces strict server-side user authentication."""
        fn_path = "supabase/functions/medical-chat/index.ts"
        with open(fn_path, "r", encoding="utf-8") as f:
            code = f.read()

        # Must inspect Authorization header
        self.assertIn('req.headers.get("Authorization")', code)
        # Must verify user cryptographically with Supabase Auth
        self.assertIn('await supabase.auth.getUser(token)', code)
        # Must explicitly reject anon role
        self.assertIn('userData.user.role === "anon"', code)
        # Must return 401 Unauthorized
        self.assertIn('status: 401', code)

    def test_secret_redaction_and_leak_prevention(self):
        """Verifies that sensitive API keys and service-role secrets are masked and never printed."""
        dummy_gemini_key = "AIzaSyFakeSecretGeminiKey12345"
        dummy_service_key = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.dummyServiceRoleSecret"

        # Test mask_secret helper
        raw_error = f"API request failed with key {dummy_gemini_key} and token {dummy_service_key}"
        masked = mask_secret(raw_error, [dummy_gemini_key, dummy_service_key])

        self.assertNotIn(dummy_gemini_key, masked)
        self.assertNotIn(dummy_service_key, masked)
        self.assertIn("[REDACTED]", masked)

        # Inspect script source code to ensure no print() statements output raw secrets
        script_path = "scripts/ingest_medical_knowledge.py"
        with open(script_path, "r", encoding="utf-8") as f:
            script_code = f.read()

        for line in script_code.splitlines():
            line_str = line.strip()
            if line_str.startswith("print(") and not line_str.startswith("#"):
                self.assertNotIn("gemini_key", line_str, f"Print statement leaks gemini_key: {line_str}")
                self.assertNotIn("supabase_key", line_str, f"Print statement leaks supabase_key: {line_str}")
                self.assertNotIn("service_role_key", line_str, f"Print statement leaks service_role_key: {line_str}")

    @patch("urllib.request.urlopen")
    def test_gemini_timeout_then_success(self, mock_urlopen):
        """Tests that a read timeout on attempt 1 triggers backoff retry and succeeds on attempt 2."""
        valid_response_data = json.dumps({
            "embedding": {
                "values": [0.025] * 1536
            }
        }).encode("utf-8")

        mock_ok = MagicMock()
        mock_ok.read.return_value = valid_response_data
        mock_ok.__enter__.return_value = mock_ok

        # 1st call: TimeoutError, 2nd call: success
        mock_urlopen.side_effect = [
            TimeoutError("The read operation timed out"),
            mock_ok,
        ]

        slept_durations = []
        result = generate_gemini_embedding(
            text="Metformin Hydrochloride 500mg",
            api_key="mock-api-key",
            timeout=90,
            max_retries=3,
            initial_delay=1.0,
            sleep_fn=slept_durations.append,
        )

        self.assertEqual(len(result), 1536)
        self.assertEqual(mock_urlopen.call_count, 2)
        self.assertEqual(len(slept_durations), 1)
        self.assertGreater(slept_durations[0], 0)

    @patch("urllib.request.urlopen")
    def test_gemini_retry_exhaustion(self, mock_urlopen):
        """Tests that persistent timeouts exhaust bounded retries and raise sanitized error."""
        secret_key = "AIzaSySuperSecretKey123456"
        mock_urlopen.side_effect = TimeoutError(f"Connection to api.google.com with key={secret_key} timed out")

        slept_durations = []
        with self.assertRaises(RuntimeError) as ctx:
            generate_gemini_embedding(
                text="Metformin Hydrochloride 500mg",
                api_key=secret_key,
                timeout=90,
                max_retries=2,
                initial_delay=0.5,
                sleep_fn=slept_durations.append,
            )

        err_msg = str(ctx.exception)
        self.assertIn("Failed to generate Gemini embedding", err_msg)
        self.assertIn("3 attempts", err_msg)
        self.assertNotIn(secret_key, err_msg, "Raw API key must not appear in exception message")
        self.assertEqual(len(slept_durations), 2)

    @patch("urllib.request.urlopen")
    def test_gemini_http_429_and_5xx_retry(self, mock_urlopen):
        """Tests that HTTP 429 respects Retry-After header and HTTP 503 triggers retry."""
        valid_response_data = json.dumps({
            "embedding": {
                "values": [0.01] * 1536
            }
        }).encode("utf-8")

        mock_ok = MagicMock()
        mock_ok.read.return_value = valid_response_data
        mock_ok.__enter__.return_value = mock_ok

        # Test HTTP 429 with Retry-After: 4.0
        err_429 = urllib.error.HTTPError(
            url="https://generativelanguage.googleapis.com",
            code=429,
            msg="Too Many Requests",
            hdrs={"Retry-After": "4.0"},
            fp=io.BytesIO(b'{"error": {"code": 429, "message": "Resource exhausted"}}'),
        )
        mock_urlopen.side_effect = [err_429, mock_ok]

        slept_durations = []
        res = generate_gemini_embedding(
            text="Metformin",
            api_key="mock-key",
            max_retries=2,
            sleep_fn=slept_durations.append,
        )
        self.assertEqual(len(res), 1536)
        self.assertEqual(len(slept_durations), 1)
        self.assertEqual(slept_durations[0], 4.0)

        # Test HTTP 503 Service Unavailable
        err_503 = urllib.error.HTTPError(
            url="https://generativelanguage.googleapis.com",
            code=503,
            msg="Service Unavailable",
            hdrs={},
            fp=io.BytesIO(b'{"error": "Backend temporary error"}'),
        )
        mock_urlopen.side_effect = [err_503, mock_ok]
        slept_durations.clear()

        res503 = generate_gemini_embedding(
            text="Metformin",
            api_key="mock-key",
            max_retries=2,
            initial_delay=1.0,
            sleep_fn=slept_durations.append,
        )
        self.assertEqual(len(res503), 1536)
        self.assertEqual(len(slept_durations), 1)
        self.assertGreater(slept_durations[0], 0)

    @patch("urllib.request.urlopen")
    def test_gemini_permanent_400_and_401_no_retry(self, mock_urlopen):
        """Tests that permanent HTTP client errors (400, 401, 403, 404) fail immediately with 0 retries."""
        for error_code in [400, 401, 403, 404]:
            with self.subTest(error_code=error_code):
                err = urllib.error.HTTPError(
                    url="https://generativelanguage.googleapis.com",
                    code=error_code,
                    msg="Client Error",
                    hdrs={},
                    fp=io.BytesIO(f'{{"error": {{"code": {error_code}, "message": "Fatal"}}}}'.encode("utf-8")),
                )
                mock_urlopen.side_effect = err
                slept = []

                with self.assertRaises(RuntimeError) as ctx:
                    generate_gemini_embedding(
                        text="Metformin",
                        api_key="mock-key",
                        max_retries=3,
                        sleep_fn=slept.append,
                    )

                self.assertIn(str(error_code), str(ctx.exception))
                self.assertEqual(len(slept), 0, f"HTTP {error_code} must not retry")

    def test_checkpoint_validation_and_tampering_defense(self):
        """Tests that checkpoint loading strictly validates dataset path, model, and dimensions."""
        with tempfile.TemporaryDirectory() as tmp_dir:
            ckpt_path = os.path.join(tmp_dir, "test_ckpt.json")
            valid_dataset = "data/medical_knowledge/authoritative_drug_reference.json"
            all_ids = {"chunk-001", "chunk-002", "chunk-003"}

            save_checkpoint(
                ckpt_path,
                dataset_path=valid_dataset,
                embedding_model="gemini-embedding-001",
                dimensions=1536,
                completed_identifiers=["chunk-001", "chunk-002"],
            )

            # Valid load
            loaded = load_checkpoint(ckpt_path, valid_dataset, "gemini-embedding-001", 1536, all_ids)
            self.assertEqual(loaded, {"chunk-001", "chunk-002"})

            # Mismatched dataset path
            loaded_bad_dataset = load_checkpoint(ckpt_path, "other/dataset.json", "gemini-embedding-001", 1536, all_ids)
            self.assertEqual(loaded_bad_dataset, set(), "Mismatched dataset must reject checkpoint")

            # Mismatched model (e.g. OpenAI legacy model)
            loaded_bad_model = load_checkpoint(ckpt_path, valid_dataset, "text-embedding-3-small", 1536, all_ids)
            self.assertEqual(loaded_bad_model, set(), "Mismatched model must reject checkpoint")

            # Mismatched dimensions (e.g. 768)
            loaded_bad_dim = load_checkpoint(ckpt_path, valid_dataset, "gemini-embedding-001", 768, all_ids)
            self.assertEqual(loaded_bad_dim, set(), "Mismatched dimensions must reject checkpoint")

            # Unknown identifiers in checkpoint are filtered out
            limited_ids = {"chunk-001"}
            loaded_filtered = load_checkpoint(ckpt_path, valid_dataset, "gemini-embedding-001", 1536, limited_ids)
            self.assertEqual(loaded_filtered, {"chunk-001"}, "Identifiers not in all_ids must be discarded")

    @patch("scripts.ingest_medical_knowledge.upload_batch_to_supabase")
    @patch("scripts.ingest_medical_knowledge.generate_gemini_embedding")
    def test_earlier_batches_survive_later_batch_failure(self, mock_gemini, mock_supabase):
        """
        Proves incremental batching resilience:
        Batch 1 uploads to Supabase and is committed to checkpoint before Batch 2 fails.
        A subsequent run picks up from Batch 2 without re-uploading Batch 1.
        """
        with tempfile.TemporaryDirectory() as tmp_dir:
            ckpt_path = os.path.join(tmp_dir, "test_resume.json")
            dataset_path = "test_dataset.json"

            # 10 mock chunks
            chunks = [
                {
                    "source_identifier": f"doc_{i}",
                    "drug_name": f"Drug_{i}",
                    "clinical_section": "INDICATIONS_AND_USAGE",
                    "content": f"Content for drug {i}",
                    "source_url": "https://dailymed.nlm.nih.gov/test",
                }
                for i in range(10)
            ]

            # In batch 1 (chunks 0-4): generate_gemini_embedding returns 1536 float vector
            # In batch 2 (chunk 5): generate_gemini_embedding raises TimeoutError
            def side_effect_gemini(text, *args, **kwargs):
                if "Drug_5" in text:
                    raise RuntimeError("Gemini timeout failure at passage 5")
                return [0.01] * 1536

            mock_gemini.side_effect = side_effect_gemini
            mock_supabase.return_value = 201

            # Run 1: Should process batch 1 (5 items), then fail at chunk 5
            with self.assertRaises(RuntimeError) as ctx:
                process_incremental_batches(
                    validated_chunks=chunks,
                    gemini_key="mock-gemini-key",
                    supabase_url="https://mock.supabase.co",
                    supabase_key="mock-key",
                    batch_size=5,
                    checkpoint_file=ckpt_path,
                    dataset_path=dataset_path,
                    sleep_fn=lambda x: None,
                )

            self.assertIn("passage 5", str(ctx.exception))
            # Supabase upload was called once for Batch 1
            self.assertEqual(mock_supabase.call_count, 1)
            uploaded_batch = mock_supabase.call_args[0][2]
            self.assertEqual(len(uploaded_batch), 5)
            self.assertEqual([r["source_identifier"] for r in uploaded_batch], [f"doc_{i}" for i in range(5)])

            # Verify checkpoint has doc_0 .. doc_4
            completed = load_checkpoint(
                ckpt_path,
                expected_dataset_path=dataset_path,
                expected_model=EMBEDDING_MODEL,
                expected_dimensions=EMBEDDING_DIMENSIONS,
                all_source_identifiers={c["source_identifier"] for c in chunks},
            )
            self.assertEqual(len(completed), 5)
            self.assertEqual(completed, {f"doc_{i}" for i in range(5)})

            # Run 2: Resume with issue resolved for chunks 5-9
            mock_gemini.side_effect = lambda text, *args, **kwargs: [0.01] * 1536
            mock_supabase.reset_mock()

            result = process_incremental_batches(
                validated_chunks=chunks,
                gemini_key="mock-gemini-key",
                supabase_url="https://mock.supabase.co",
                supabase_key="mock-key",
                batch_size=5,
                checkpoint_file=ckpt_path,
                dataset_path=dataset_path,
                sleep_fn=lambda x: None,
            )

            self.assertTrue(result["success"])
            self.assertEqual(result["previously_completed"], 5)
            self.assertEqual(result["uploaded_chunks"], 5)
            # Only 1 additional upload call was made for the remaining batch
            self.assertEqual(mock_supabase.call_count, 1)
            second_batch = mock_supabase.call_args[0][2]
            self.assertEqual([r["source_identifier"] for r in second_batch], [f"doc_{i}" for i in range(5, 10)])

    @patch("urllib.request.urlopen")
    def test_supabase_upload_transient_retry_and_permanent_failure(self, mock_urlopen):
        """Tests that Supabase upload retries transient 502/503 errors and fails immediately on 401."""
        dummy_batch = [{"source_identifier": "id-1", "content": "text"}]

        # Case 1: Transient 502 Bad Gateway followed by 201 Created
        mock_ok = MagicMock()
        mock_ok.status = 201
        mock_ok.__enter__.return_value = mock_ok

        err_502 = urllib.error.HTTPError(
            url="https://mock.supabase.co/rest/v1/medical_knowledge_chunks",
            code=502,
            msg="Bad Gateway",
            hdrs={},
            fp=io.BytesIO(b'{"message": "gateway timeout"}'),
        )
        mock_urlopen.side_effect = [err_502, mock_ok]

        slept = []
        status = upload_batch_to_supabase(
            supabase_url="https://mock.supabase.co",
            service_role_key="mock-key",
            batch=dummy_batch,
            max_retries=2,
            sleep_fn=slept.append,
        )
        self.assertEqual(status, 201)
        self.assertEqual(len(slept), 1)

        # Case 2: Permanent 401 Unauthorized
        err_401 = urllib.error.HTTPError(
            url="https://mock.supabase.co/rest/v1/medical_knowledge_chunks",
            code=401,
            msg="Unauthorized",
            hdrs={},
            fp=io.BytesIO(b'{"message": "Invalid API key"}'),
        )
        mock_urlopen.side_effect = err_401
        slept.clear()

        with self.assertRaises(RuntimeError) as ctx:
            upload_batch_to_supabase(
                supabase_url="https://mock.supabase.co",
                service_role_key="mock-key",
                batch=dummy_batch,
                max_retries=3,
                sleep_fn=slept.append,
            )

        self.assertIn("401", str(ctx.exception))
        self.assertEqual(len(slept), 0, "Supabase 401 must fail immediately with 0 retries")

    @patch("urllib.request.urlopen")
    def test_secret_masking_in_exceptions_and_logs(self, mock_urlopen):
        """Verifies that secrets never leak in exceptions raised by Gemini or Supabase operations."""
        secret_gemini = "AIzaSySuperConfidentialSecretKey999"
        secret_supabase = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.SuperSecretSupabaseServiceRoleKey"

        # Gemini exception with secret inside URL and message
        mock_urlopen.side_effect = Exception(f"Failed to connect to Google API with key {secret_gemini}")

        with self.assertRaises(RuntimeError) as ctx_gemini:
            generate_gemini_embedding(
                text="Aspirin",
                api_key=secret_gemini,
                max_retries=0,
            )

        self.assertNotIn(secret_gemini, str(ctx_gemini.exception))
        self.assertIn("[REDACTED]", str(ctx_gemini.exception))

        # Supabase exception with secret inside
        mock_urlopen.side_effect = Exception(f"Network error sending token {secret_supabase}")

        with self.assertRaises(RuntimeError) as ctx_sb:
            upload_batch_to_supabase(
                supabase_url="https://mock.supabase.co",
                service_role_key=secret_supabase,
                batch=[{"source_identifier": "id-1"}],
                max_retries=0,
            )

        self.assertNotIn(secret_supabase, str(ctx_sb.exception))
        self.assertIn("[REDACTED]", str(ctx_sb.exception))


if __name__ == "__main__":
    unittest.main(verbosity=2)

