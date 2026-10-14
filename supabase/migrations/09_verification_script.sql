-- ==============================================================================
-- Verification Script: 09_verification_script.sql (READ-ONLY)
-- Description: Verifies that migration 09 applied correctly, checking RLS policies,
--              grants, indexes, and storage rules.
-- ==============================================================================

-- 1. Check user_activity_logs table structure
SELECT column_name, data_type, is_nullable, column_default
FROM information_schema.columns
WHERE table_schema = 'public' AND table_name = 'user_activity_logs'
ORDER BY ordinal_position;

-- 2. Check user_activity_logs RLS status
SELECT relname AS table_name, relrowsecurity AS rls_enabled
FROM pg_class
WHERE relname = 'user_activity_logs';

-- 3. Check RLS policies on user_activity_logs
SELECT policyname, permissive, roles, cmd, qual, with_check
FROM pg_policies
WHERE tablename = 'user_activity_logs';

-- 4. Check Storage policy on storage.objects for prescriptions bucket
SELECT policyname, roles, cmd, qual
FROM pg_policies
WHERE tablename = 'objects' AND policyname = 'Users can view their own prescriptions';

-- 5. Check indexes on user_activity_logs
SELECT indexname, indexdef
FROM pg_indexes
WHERE tablename = 'user_activity_logs';
