
-- ==============================================================================
-- 22_persistent_account_medical_memory_and_erasure.sql
-- MediGuard Phase 9
-- Persistent Account-Based Medical Memory and Complete Erasure
-- ==============================================================================

BEGIN;

-- 1. Add erasure tombstone column
ALTER TABLE public.profiles
ADD COLUMN IF NOT EXISTS memory_erased_at TIMESTAMPTZ DEFAULT NULL;

-- 2. Create index
CREATE INDEX IF NOT EXISTS idx_profiles_memory_erased_at
ON public.profiles(id, memory_erased_at);

-- 3. Create secure account-specific erasure function
CREATE OR REPLACE FUNCTION public.fn_erase_all_patient_medical_memory(
    target_user_id UUID
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_catalog
AS $$
DECLARE
    v_calling_user_id UUID;
    v_memories_deleted INTEGER := 0;
    v_summaries_deleted INTEGER := 0;
    v_erased_at TIMESTAMPTZ;
BEGIN

    -- Verify authenticated account ownership
    v_calling_user_id := auth.uid();

    IF v_calling_user_id IS NULL
       OR v_calling_user_id != target_user_id THEN

        RAISE EXCEPTION
        'Unauthorized: Medical memory erasure requires authenticated account ownership.';
    END IF;

    -- Verify that the user's profile exists
    PERFORM 1
    FROM public.profiles
    WHERE id = target_user_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION
        'Profile not found for authenticated user.';
    END IF;

    -- Delete derived medical memory records
    WITH deleted_memories AS (
        DELETE FROM public.patient_medical_memory
        WHERE user_id = target_user_id
        RETURNING id
    )
    SELECT COUNT(*) INTO v_memories_deleted
    FROM deleted_memories;

    -- Delete derived medical memory summary
    WITH deleted_summaries AS (
        DELETE FROM public.patient_medical_memory_summaries
        WHERE user_id = target_user_id
        RETURNING id
    )
    SELECT COUNT(*) INTO v_summaries_deleted
    FROM deleted_summaries;

    -- Update erasure tombstone
    v_erased_at := NOW();

    UPDATE public.profiles
    SET memory_erased_at = v_erased_at,
        updated_at = v_erased_at
    WHERE id = target_user_id;

    RETURN jsonb_build_object(
        'success', TRUE,
        'user_id', target_user_id,
        'memories_deleted', v_memories_deleted,
        'summaries_deleted', v_summaries_deleted,
        'erased_at', v_erased_at
    );

END;
$$;

-- 4. Restrict function execution permissions
REVOKE EXECUTE
ON FUNCTION public.fn_erase_all_patient_medical_memory(UUID)
FROM PUBLIC, anon;

GRANT EXECUTE
ON FUNCTION public.fn_erase_all_patient_medical_memory(UUID)
TO authenticated, service_role;

-- 5. Reload PostgREST schema cache
NOTIFY pgrst, 'reload schema';

COMMIT;

-- ==============================================================================
-- END OF MIGRATION 22
-- ==============================================================================
