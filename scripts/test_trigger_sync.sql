BEGIN;

-- Check trigger exists
DO $$
DECLARE
    v_trg_count INT;
BEGIN
    SELECT count(*) INTO v_trg_count
    FROM pg_trigger
    WHERE tgname = 'trg_sync_patient_medical_memory_summary';

    IF v_trg_count = 0 THEN
        RAISE EXCEPTION 'Trigger trg_sync_patient_medical_memory_summary does not exist!';
    END IF;
    RAISE NOTICE 'Trigger trg_sync_patient_medical_memory_summary is verified present in pg_trigger.';
END;
$$;

-- Verify indexes
DO $$
DECLARE
    v_idx_count INT;
BEGIN
    SELECT count(*) INTO v_idx_count
    FROM pg_indexes
    WHERE indexname IN (
        'idx_patient_memory_user_cat',
        'idx_patient_memory_user_recorded',
        'idx_patient_memory_active_allergies',
        'idx_patient_memory_summary_updated'
    );

    IF v_idx_count < 4 THEN
        RAISE EXCEPTION 'Expected at least 4 performance indexes, found %', v_idx_count;
    END IF;
    RAISE NOTICE 'All 4 specialized performance indexes verified present in pg_indexes.';
END;
$$;

-- Verify RLS is enabled
DO $$
DECLARE
    v_rls_mem BOOLEAN;
    v_rls_sum BOOLEAN;
BEGIN
    SELECT rowsecurity INTO v_rls_mem FROM pg_tables WHERE schemaname = 'public' AND tablename = 'patient_medical_memory';
    SELECT rowsecurity INTO v_rls_sum FROM pg_tables WHERE schemaname = 'public' AND tablename = 'patient_medical_memory_summaries';

    IF NOT v_rls_mem OR NOT v_rls_sum THEN
        RAISE EXCEPTION 'RLS is not enabled on both memory tables!';
    END IF;
    RAISE NOTICE 'RLS rowsecurity verified TRUE on both tables.';
END;
$$;

-- Verify all 8 RLS policies
DO $$
DECLARE
    v_policy_count INT;
BEGIN
    SELECT count(*) INTO v_policy_count
    FROM pg_policies
    WHERE tablename IN ('patient_medical_memory', 'patient_medical_memory_summaries')
      AND (qual LIKE '%auth.uid() = user_id%' OR with_check LIKE '%auth.uid() = user_id%');

    IF v_policy_count < 8 THEN
        RAISE EXCEPTION 'Expected 8 user-isolated RLS policies, found %', v_policy_count;
    END IF;
    RAISE NOTICE 'All 8 user-isolated RLS policies verified active in pg_policies.';
END;
$$;

ROLLBACK;
