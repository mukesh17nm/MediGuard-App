-- 21_patient_medical_memory_audit_and_sync.sql
-- Description: Non-destructive Phase 8 Supabase Database Audit, Index Optimization & Summary Synchronization
-- Safety: Preserves existing tables, data, and constraints. Zero DROP TABLE, zero DROP COLUMN.

-- 1. Explicitly Ensure Table Grants for Authenticated and Service Role
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.patient_medical_memory TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.patient_medical_memory_summaries TO authenticated;
GRANT ALL ON TABLE public.patient_medical_memory TO service_role;
GRANT ALL ON TABLE public.patient_medical_memory_summaries TO service_role;

-- 2. Non-Destructive Index Optimizations (IF NOT EXISTS)
-- High-priority partial index for clinical allergy screening (Allergies & Adverse Reactions)
CREATE INDEX IF NOT EXISTS idx_patient_memory_active_allergies
    ON public.patient_medical_memory(user_id, category)
    WHERE is_active = TRUE AND deleted_at IS NULL AND category IN ('ALLERGY', 'ADVERSE_REACTION');

-- Composite index for summary timestamp ordering and fast retrieval
CREATE INDEX IF NOT EXISTS idx_patient_memory_summary_updated
    ON public.patient_medical_memory_summaries(user_id, updated_at DESC);

-- 3. Automatic Summary Synchronization Function & Trigger
-- Ensures patient_medical_memory_summaries is updated whenever memories are created, corrected or deleted
CREATE OR REPLACE FUNCTION public.fn_sync_patient_medical_memory_summary()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
    v_user_id UUID;
BEGIN
    -- Resolve target user_id across INSERT, UPDATE, DELETE
    v_user_id := COALESCE(NEW.user_id, OLD.user_id);

    IF v_user_id IS NOT NULL THEN
        -- Touch updated_at and increment summary_version on the user's summary record
        UPDATE public.patient_medical_memory_summaries
        SET
            updated_at = NOW(),
            summary_version = COALESCE(summary_version, 1) + 1
        WHERE user_id = v_user_id;

        -- If no summary record exists yet for this user, insert a placeholder record
        IF NOT FOUND THEN
            INSERT INTO public.patient_medical_memory_summaries (
                user_id,
                summary_content,
                summary_markdown,
                summary_version,
                generated_at,
                updated_at
            ) VALUES (
                v_user_id,
                '{}'::jsonb,
                '',
                1,
                NOW(),
                NOW()
            )
            ON CONFLICT (user_id) DO UPDATE
            SET
                updated_at = NOW(),
                summary_version = public.patient_medical_memory_summaries.summary_version + 1;
        END IF;
    END IF;

    RETURN COALESCE(NEW, OLD);
END;
$$;

-- Trigger on patient_medical_memory
DROP TRIGGER IF EXISTS trg_sync_patient_medical_memory_summary ON public.patient_medical_memory;
CREATE TRIGGER trg_sync_patient_medical_memory_summary
    AFTER INSERT OR UPDATE OR DELETE ON public.patient_medical_memory
    FOR EACH ROW
    EXECUTE FUNCTION public.fn_sync_patient_medical_memory_summary();

-- 4. Secure Function Execution Permissions
REVOKE EXECUTE ON FUNCTION public.fn_sync_patient_medical_memory_summary() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.fn_sync_patient_medical_memory_summary() TO authenticated, service_role;

-- 5. Force PostgREST to reload its schema cache
NOTIFY pgrst, 'reload schema';
