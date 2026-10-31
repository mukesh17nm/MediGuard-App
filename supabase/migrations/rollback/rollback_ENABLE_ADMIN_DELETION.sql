-- ==============================================================================
-- Rollback Migration for ENABLE_ADMIN_DELETION.sql
-- File: supabase/migrations/rollback/rollback_ENABLE_ADMIN_DELETION.sql
-- ==============================================================================
-- Safely removes the two RPC deletion functions without altering existing tables,
-- RLS policies, or requiring the restoration of production records.
-- ==============================================================================

DROP FUNCTION IF EXISTS public.delete_broadcast_notification(UUID);
DROP FUNCTION IF EXISTS public.admin_delete_user_account(UUID, TEXT);
