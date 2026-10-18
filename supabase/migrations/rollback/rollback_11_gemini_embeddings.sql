-- ==============================================================================
-- MediGuard Migration 11 ROLLBACK: Revert to Migration 10 Baseline
-- ==============================================================================
-- Author: MediGuard Engineering Team
-- Purpose:
--   1. Revert match_medical_knowledge() RPC to Migration 10 definition.
--   2. Drop idx_medical_chunks_embedding_model index.
--   3. Optionally drop embedding_model column.
--
-- CRITICAL LIMITATIONS & DATA WARNING:
--   1. Schema Only: This rollback script only restores database DDL (RPC signature, index, column).
--      IT DOES NOT AND CANNOT RESTORE PREVIOUS OPENAI EMBEDDING VECTORS.
--   2. Vector Incompatibility: Once public.medical_knowledge_chunks.embedding has been populated or
--      overwritten with Google Gemini vectors (gemini-embedding-001), rolling back the SQL schema leaves
--      the table populated with Gemini vectors. If the Edge Function or backend is reverted to generate
--      OpenAI query embeddings (text-embedding-3-small), cosine similarity comparisons between OpenAI
--      queries and Gemini documents will produce mathematically incompatible similarity scores (< 0.20),
--      causing all legitimate queries to trigger "insufficient evidence" fallback.
--   3. Vector Restoration Procedure: To restore OpenAI embeddings, the operator must re-run the
--      OpenAI ingestion pipeline (python scripts/ingest_medical_knowledge.py with OPENAI_API_KEY)
--      or restore the table from a pre-migration backup snapshot.
--   4. Idempotency Constraint: uq_medical_chunks_source_id is deliberately preserved because unique
--      source identification is equally essential to prevent duplicate rows under Migration 10.
-- ==============================================================================

-- 1. Revert match_medical_knowledge RPC
CREATE OR REPLACE FUNCTION public.match_medical_knowledge(
    query_embedding vector(1536),
    match_threshold float DEFAULT 0.60,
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
    ORDER BY similarity DESC
    LIMIT match_count;
END;
$$;

-- 2. Drop the model provenance index
DROP INDEX IF EXISTS public.idx_medical_chunks_embedding_model;

-- 3. Drop the embedding_model column (optional, non-destructive to embeddings)
ALTER TABLE public.medical_knowledge_chunks 
DROP COLUMN IF EXISTS embedding_model;
