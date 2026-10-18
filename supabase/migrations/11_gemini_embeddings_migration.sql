-- ==============================================================================
-- MediGuard Migration 11: Migration to Google Gemini Embeddings (1536 Dims)
-- ==============================================================================
-- Author: MediGuard Engineering Team
-- Purpose:
--   1. Transition vector retrieval to Google Gemini gemini-embedding-001 (1536 dimensions).
--   2. Preserve existing table structure, IDs, clinical content, and source metadata.
--   3. Add embedding_model provenance column to distinguish vector spaces.
--   4. Update match_medical_knowledge() RPC to enforce Gemini vector alignment.
--   5. Maintain sub-10ms HNSW vector similarity search and strict RLS policies.
--
-- Supported Embedding Model:
--   - gemini-embedding-001 (Google Gemini API via Matryoshka Representation Learning): 1536 dimensions
--   - taskType: RETRIEVAL_DOCUMENT (for corpus), RETRIEVAL_QUERY (for user queries)
-- ==============================================================================

-- 1. Ensure Migration 10 prerequisite is satisfied (medical_knowledge_chunks must exist)
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 
        FROM information_schema.tables 
        WHERE table_schema = 'public' 
          AND table_name = 'medical_knowledge_chunks'
    ) THEN
        RAISE EXCEPTION 'Prerequisite Migration 10 missing: table public.medical_knowledge_chunks does not exist. Please apply 10_medical_knowledge_rag.sql before applying Migration 11.';
    END IF;
END $$;

-- 2. Ensure pgvector extension is enabled
CREATE EXTENSION IF NOT EXISTS vector;

-- 3. Check for pre-existing duplicate source_identifier rows before enforcing UNIQUE constraint.
--    Scoped strictly to public.medical_knowledge_chunks.
--    NOTE: In accordance with clinical data safety, existing records are NEVER silently deleted.
--    If duplicates are detected from previous unconstrained runs, the migration halts and alerts the operator.
DO $$
DECLARE
    v_dup_count INT;
    v_sample_dups TEXT;
BEGIN
    IF NOT EXISTS (
        SELECT 1 
        FROM information_schema.table_constraints 
        WHERE table_schema = 'public' 
          AND table_name = 'medical_knowledge_chunks' 
          AND constraint_name = 'uq_medical_chunks_source_id'
    ) THEN
        -- Check if duplicates exist before attempting to enforce constraint
        SELECT COUNT(*), string_agg(source_identifier, ', ')
        INTO v_dup_count, v_sample_dups
        FROM (
            SELECT source_identifier
            FROM public.medical_knowledge_chunks
            GROUP BY source_identifier
            HAVING COUNT(*) > 1
            LIMIT 5
        ) dups;

        IF v_dup_count > 0 THEN
            RAISE EXCEPTION 'Cannot enforce UNIQUE constraint on public.medical_knowledge_chunks(source_identifier): found % duplicate source_identifier group(s) in medical_knowledge_chunks (e.g. %). Existing data must not be silently deleted. Please review and reconcile duplicates before proceeding.', v_dup_count, v_sample_dups;
        END IF;

        ALTER TABLE public.medical_knowledge_chunks 
        ADD CONSTRAINT uq_medical_chunks_source_id UNIQUE (source_identifier);
    END IF;
END $$;

-- 4. Add embedding_model provenance column WITHOUT a default value.
--    CRITICAL SAFETY REQUIREMENT:
--    Do NOT set DEFAULT 'gemini-embedding-001', as that would backfill and falsely mislabel
--    pre-existing OpenAI (or unverified) vector rows as Gemini embeddings.
--    Pre-existing rows retain NULL (or text-embedding-3-small) until genuinely regenerated.
ALTER TABLE public.medical_knowledge_chunks 
ADD COLUMN IF NOT EXISTS embedding_model TEXT;

-- 5. Create index on embedding_model for fast provenance filtering
CREATE INDEX IF NOT EXISTS idx_medical_chunks_embedding_model 
ON public.medical_knowledge_chunks (embedding_model);

-- 6. Maintain HNSW cosine similarity index on the 1536-dimensional embedding column
CREATE INDEX IF NOT EXISTS idx_medical_knowledge_hnsw 
ON public.medical_knowledge_chunks 
USING hnsw (embedding vector_cosine_ops)
WITH (m = 16, ef_construction = 64);

-- 7. Update match_medical_knowledge RPC for Gemini 1536-dimensional embeddings
--    CRITICAL SAFETY REQUIREMENT:
--    Strictly filter for c.embedding_model = 'gemini-embedding-001'.
--    NEVER permit NULL or unverified models, preventing incompatible legacy vectors from being returned.
CREATE OR REPLACE FUNCTION public.match_medical_knowledge(
    query_embedding vector(1536),
    match_threshold float DEFAULT 0.50,
    match_count int DEFAULT 4
)
RETURNS TABLE (
    id UUID,
    drug_name TEXT,
    brand_names TEXT[],
    clinical_section TEXT,
    content TEXT,
    source_title TEXT,
    source_url TEXT,
    similarity float
)
LANGUAGE plpgsql STABLE
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
    RETURN QUERY
    SELECT
        c.id,
        c.drug_name,
        c.brand_names,
        c.clinical_section,
        c.content,
        c.source_title,
        c.source_url,
        (1 - (c.embedding <=> query_embedding))::float AS similarity
    FROM public.medical_knowledge_chunks c
    WHERE (1 - (c.embedding <=> query_embedding)) > match_threshold
      AND c.embedding_model = 'gemini-embedding-001'
    ORDER BY similarity DESC
    LIMIT match_count;
END;
$$;

-- 8. Explicitly revoke default execution privileges from PUBLIC and anon (least-privilege enforcement)
REVOKE EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) FROM anon;

-- 9. Grant execution permission on search function strictly to authenticated users and backend service_role
GRANT EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) TO authenticated;
GRANT EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) TO service_role;
