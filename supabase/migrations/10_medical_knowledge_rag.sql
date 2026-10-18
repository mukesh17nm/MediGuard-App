-- ==============================================================================
-- MediGuard Migration 10: Medical Knowledge Base & RAG Vector Retrieval
-- ==============================================================================
-- Author: MediGuard Engineering Team
-- Purpose:
--   1. Enable pgvector extension for high-dimensional clinical embeddings.
--   2. Create medical_knowledge_chunks table for authoritative drug reference literature.
--   3. Create HNSW vector index for low-latency cosine similarity search.
--   4. Expose match_medical_knowledge() RPC for secure Edge Function retrieval.
--   5. Establish strict Row Level Security (RLS) policies.
--
-- Supported Embedding Model:
--   - text-embedding-3-small (OpenAI): 1536 dimensions
--   - Dimension size is strictly defined as 1536.
-- ==============================================================================

-- 1. Enable pgvector extension
CREATE EXTENSION IF NOT EXISTS vector;

-- 2. Create medical_knowledge_chunks table
CREATE TABLE IF NOT EXISTS public.medical_knowledge_chunks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    drug_name TEXT NOT NULL,
    brand_names TEXT[] DEFAULT '{}',
    clinical_section TEXT NOT NULL,
    content TEXT NOT NULL,
    source_title TEXT NOT NULL,
    source_url TEXT NOT NULL,
    publication_date TEXT,
    ingested_at TIMESTAMPTZ DEFAULT now(),
    source_identifier TEXT NOT NULL,
    embedding_model TEXT DEFAULT 'text-embedding-3-small',
    metadata JSONB DEFAULT '{}'::jsonb,
    embedding vector(1536) NOT NULL,
    CONSTRAINT uq_medical_chunks_source_id UNIQUE (source_identifier)
);

-- 3. Create indices for metadata and fast clinical filtering
CREATE INDEX IF NOT EXISTS idx_medical_chunks_drug_name 
ON public.medical_knowledge_chunks (lower(drug_name));

CREATE INDEX IF NOT EXISTS idx_medical_chunks_section 
ON public.medical_knowledge_chunks (clinical_section);

-- Ensure UNIQUE constraint exists if table was previously created without it.
-- Scoped strictly to public.medical_knowledge_chunks with duplicate detection (no silent data loss).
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
            RAISE EXCEPTION 'Cannot enforce UNIQUE constraint on public.medical_knowledge_chunks(source_identifier): found % duplicate source_identifier group(s) (e.g. %). Existing records must not be silently deleted. Please reconcile duplicate passages before applying this migration.', v_dup_count, v_sample_dups;
        END IF;

        ALTER TABLE public.medical_knowledge_chunks 
        ADD CONSTRAINT uq_medical_chunks_source_id UNIQUE (source_identifier);
    END IF;
END $$;

-- 4. Create HNSW index for sub-10ms vector cosine similarity retrieval
CREATE INDEX IF NOT EXISTS idx_medical_knowledge_hnsw 
ON public.medical_knowledge_chunks 
USING hnsw (embedding vector_cosine_ops)
WITH (m = 16, ef_construction = 64);

-- 5. Enable Row Level Security (RLS)
ALTER TABLE public.medical_knowledge_chunks ENABLE ROW LEVEL SECURITY;

-- Read policy: Authenticated users can read verified medical knowledge
DROP POLICY IF EXISTS "Allow authenticated users to read medical knowledge" ON public.medical_knowledge_chunks;
CREATE POLICY "Allow authenticated users to read medical knowledge" 
ON public.medical_knowledge_chunks 
FOR SELECT 
TO authenticated 
USING (true);

-- Write policies: Prevent public or client-side modifications.
-- Only service_role (backend ingestion scripts & Edge Functions) can insert/update/delete.
DROP POLICY IF EXISTS "Deny public inserts on medical knowledge" ON public.medical_knowledge_chunks;
CREATE POLICY "Deny public inserts on medical knowledge" 
ON public.medical_knowledge_chunks 
FOR INSERT 
TO public 
WITH CHECK (false);

DROP POLICY IF EXISTS "Deny public updates on medical knowledge" ON public.medical_knowledge_chunks;
CREATE POLICY "Deny public updates on medical knowledge" 
ON public.medical_knowledge_chunks 
FOR UPDATE 
TO public 
USING (false);

DROP POLICY IF EXISTS "Deny public deletes on medical knowledge" ON public.medical_knowledge_chunks;
CREATE POLICY "Deny public deletes on medical knowledge" 
ON public.medical_knowledge_chunks 
FOR DELETE 
TO public 
USING (false);

-- 6. Similarity Search RPC for the Edge Function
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

-- Explicitly revoke default execution privileges from PUBLIC and anon (least-privilege enforcement)
REVOKE EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) FROM anon;

-- Grant execution permission on the search function strictly to authenticated users and service_role
GRANT EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) TO authenticated;
GRANT EXECUTE ON FUNCTION public.match_medical_knowledge(vector(1536), float, int) TO service_role;
