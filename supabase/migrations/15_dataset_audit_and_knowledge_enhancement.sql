-- ==============================================================================
-- MediGuard Migration 15: Dataset Audit, Ingestion Tracking & Storage Security
-- ==============================================================================
-- Author: MediGuard Data & Healthcare Engineering Team
-- Purpose:
--   1. Create dataset_ingestion_jobs to track reproducible ingestion runs.
--   2. Create dataset_audit_records for granular validation and provenance tracking.
--   3. Establish strict Row Level Security (RLS) policies.
--   4. Ensure the private mediaguard-datasets storage bucket is configured.
-- ==============================================================================

-- 1. Create dataset_ingestion_jobs table
CREATE TABLE IF NOT EXISTS public.dataset_ingestion_jobs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    dataset_name TEXT NOT NULL,
    source_checksum TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'FAILED')),
    records_examined INT DEFAULT 0,
    records_accepted INT DEFAULT 0,
    records_skipped INT DEFAULT 0,
    records_rejected INT DEFAULT 0,
    records_imported INT DEFAULT 0,
    error_message TEXT,
    manifest_metadata JSONB DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ DEFAULT now(),
    completed_at TIMESTAMPTZ
);

-- Index for querying ingestion history
CREATE INDEX IF NOT EXISTS idx_dataset_ingestion_jobs_name 
ON public.dataset_ingestion_jobs (dataset_name, status);

CREATE INDEX IF NOT EXISTS idx_dataset_ingestion_jobs_created 
ON public.dataset_ingestion_jobs (created_at DESC);

-- 2. Create dataset_audit_records table
CREATE TABLE IF NOT EXISTS public.dataset_audit_records (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    job_id UUID REFERENCES public.dataset_ingestion_jobs(id) ON DELETE CASCADE,
    dataset_name TEXT NOT NULL,
    record_identifier TEXT NOT NULL,
    validation_status TEXT NOT NULL CHECK (validation_status IN ('VALID', 'MALFORMED', 'DUPLICATE', 'REJECTED_SAFETY', 'SKIPPED_EXISTING')),
    rejection_reason TEXT,
    metadata JSONB DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_dataset_audit_job_id 
ON public.dataset_audit_records (job_id);

CREATE INDEX IF NOT EXISTS idx_dataset_audit_identifier 
ON public.dataset_audit_records (record_identifier);

-- 3. Enable Row Level Security (RLS)
ALTER TABLE public.dataset_ingestion_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.dataset_audit_records ENABLE ROW LEVEL SECURITY;

-- Read policy: Authenticated admins can view ingestion audit logs
DROP POLICY IF EXISTS "Admins can view ingestion jobs" ON public.dataset_ingestion_jobs;
CREATE POLICY "Admins can view ingestion jobs" 
ON public.dataset_ingestion_jobs 
FOR SELECT 
TO authenticated 
USING (
    EXISTS (
        SELECT 1 FROM public.profiles 
        WHERE profiles.id = auth.uid() AND profiles.role = 'ADMIN'
    )
);

DROP POLICY IF EXISTS "Admins can view dataset audit records" ON public.dataset_audit_records;
CREATE POLICY "Admins can view dataset audit records" 
ON public.dataset_audit_records 
FOR SELECT 
TO authenticated 
USING (
    EXISTS (
        SELECT 1 FROM public.profiles 
        WHERE profiles.id = auth.uid() AND profiles.role = 'ADMIN'
    )
);

-- Service role full access for backend pipelines
GRANT ALL ON public.dataset_ingestion_jobs TO service_role;
GRANT ALL ON public.dataset_audit_records TO service_role;

-- 4. Storage Bucket Configuration for mediaguard-datasets
-- Ensure bucket exists in storage.buckets as a PRIVATE bucket (public = false)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'mediaguard-datasets',
    'mediaguard-datasets',
    false,
    524288000, -- 500 MB limit
    ARRAY[
        'application/json',
        'application/zip',
        'application/octet-stream',
        'text/plain',
        'text/csv',
        'text/markdown'
    ]::text[]
)
ON CONFLICT (id) DO UPDATE SET
    public = false,
    file_size_limit = 524288000;

-- Storage RLS: Deny public/anon access, allow authenticated admins to read, service_role full access
DROP POLICY IF EXISTS "Admins can read mediaguard-datasets" ON storage.objects;
CREATE POLICY "Admins can read mediaguard-datasets"
ON storage.objects FOR SELECT
TO authenticated
USING (
    bucket_id = 'mediaguard-datasets' AND
    EXISTS (
        SELECT 1 FROM public.profiles
        WHERE profiles.id = auth.uid() AND profiles.role = 'ADMIN'
    )
);
