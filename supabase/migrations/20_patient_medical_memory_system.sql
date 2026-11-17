-- 20_patient_medical_memory_system.sql
-- Description: Phase 8 Personalized Medical Memory & AI Patient Intelligence System
-- Tables: patient_medical_memory, patient_medical_memory_summaries
-- Hardened with Row-Level Security (RLS) strictly scoped to auth.uid()

-- 1. Add memory preference and additional biometric fields to profiles if missing
ALTER TABLE profiles ADD COLUMN IF NOT EXISTS height_cm NUMERIC;
ALTER TABLE profiles ADD COLUMN IF NOT EXISTS weight_kg NUMERIC;
ALTER TABLE profiles ADD COLUMN IF NOT EXISTS emergency_contact TEXT;
ALTER TABLE profiles ADD COLUMN IF NOT EXISTS is_memory_enabled BOOLEAN DEFAULT TRUE;

-- 2. Create patient_medical_memory Table
CREATE TABLE IF NOT EXISTS patient_medical_memory (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    category TEXT NOT NULL,
    title TEXT NOT NULL,
    memory_content JSONB NOT NULL DEFAULT '{}'::jsonb,
    source_type TEXT NOT NULL,
    source_id TEXT,
    confidence NUMERIC DEFAULT 1.0,
    verification_status TEXT NOT NULL DEFAULT 'USER_REPORTED',
    recorded_at TIMESTAMPTZ DEFAULT NOW(),
    effective_date DATE DEFAULT CURRENT_DATE,
    updated_at TIMESTAMPTZ DEFAULT NOW(),
    is_active BOOLEAN DEFAULT TRUE,
    deleted_at TIMESTAMPTZ
);

-- Indexes for efficient retrieval by user and category
CREATE INDEX IF NOT EXISTS idx_patient_memory_user_cat
    ON patient_medical_memory(user_id, category)
    WHERE deleted_at IS NULL AND is_active = TRUE;

CREATE INDEX IF NOT EXISTS idx_patient_memory_user_recorded
    ON patient_medical_memory(user_id, recorded_at DESC);

-- Enable RLS
ALTER TABLE patient_medical_memory ENABLE ROW LEVEL SECURITY;

-- Strict user-scoped RLS policies
DROP POLICY IF EXISTS "Users can view own medical memory" ON patient_medical_memory;
CREATE POLICY "Users can view own medical memory" ON patient_medical_memory
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can insert own medical memory" ON patient_medical_memory;
CREATE POLICY "Users can insert own medical memory" ON patient_medical_memory
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update own medical memory" ON patient_medical_memory;
CREATE POLICY "Users can update own medical memory" ON patient_medical_memory
    FOR UPDATE TO authenticated
    USING (auth.uid() = user_id)
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete own medical memory" ON patient_medical_memory;
CREATE POLICY "Users can delete own medical memory" ON patient_medical_memory
    FOR DELETE TO authenticated
    USING (auth.uid() = user_id);

-- 3. Create patient_medical_memory_summaries Table
CREATE TABLE IF NOT EXISTS patient_medical_memory_summaries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE UNIQUE,
    summary_content JSONB NOT NULL DEFAULT '{}'::jsonb,
    summary_markdown TEXT NOT NULL DEFAULT '',
    summary_version INTEGER DEFAULT 1,
    generated_at TIMESTAMPTZ DEFAULT NOW(),
    updated_at TIMESTAMPTZ DEFAULT NOW()
);

-- Enable RLS
ALTER TABLE patient_medical_memory_summaries ENABLE ROW LEVEL SECURITY;

-- Strict user-scoped RLS policies
DROP POLICY IF EXISTS "Users can view own memory summary" ON patient_medical_memory_summaries;
CREATE POLICY "Users can view own memory summary" ON patient_medical_memory_summaries
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can insert own memory summary" ON patient_medical_memory_summaries;
CREATE POLICY "Users can insert own memory summary" ON patient_medical_memory_summaries
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update own memory summary" ON patient_medical_memory_summaries;
CREATE POLICY "Users can update own memory summary" ON patient_medical_memory_summaries
    FOR UPDATE TO authenticated
    USING (auth.uid() = user_id)
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete own memory summary" ON patient_medical_memory_summaries;
CREATE POLICY "Users can delete own memory summary" ON patient_medical_memory_summaries
    FOR DELETE TO authenticated
    USING (auth.uid() = user_id);
