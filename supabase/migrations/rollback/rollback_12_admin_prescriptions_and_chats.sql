-- ==============================================================================
-- Rollback Migration: rollback_12_admin_prescriptions_and_chats.sql
-- Description:
--   Reverts documents and messages RLS policies to patient-only baseline (Migration 03 & 04)
--   Drops public.log_admin_content_access and public.get_admin_chat_users functions.
-- Safety: Non-destructive to existing documents, messages, and audit trail.
-- ==============================================================================

-- 1. REVERT DOCUMENTS RLS POLICY
DROP POLICY IF EXISTS "Users can read own documents or admin reads all" ON public.documents;
DROP POLICY IF EXISTS "Users can read own documents" ON public.documents;

CREATE POLICY "Users can read own documents" ON public.documents
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

-- 2. REVERT MESSAGES RLS POLICY
DROP POLICY IF EXISTS "Users can read own messages or admin reads all" ON public.messages;
DROP POLICY IF EXISTS "Users can read own messages" ON public.messages;

CREATE POLICY "Users can read own messages" ON public.messages
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

-- 3. DROP NEW RPC FUNCTIONS
DROP FUNCTION IF EXISTS public.log_admin_content_access(UUID, TEXT, TEXT, TEXT, TEXT);
DROP FUNCTION IF EXISTS public.get_admin_chat_users();
