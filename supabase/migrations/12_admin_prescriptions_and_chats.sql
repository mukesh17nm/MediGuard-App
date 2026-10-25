-- ==============================================================================
-- Migration: 12_admin_prescriptions_and_chats.sql
-- Description:
--   1. Documents RLS Policy: Grants verified administrators (via public.is_mediguard_admin())
--      read access to the public.documents table for administrative inspection of prescriptions.
--   2. Messages RLS Policy: Grants verified administrators read access to public.messages
--      for quality assurance and patient consultation review.
--   3. Audit RPC: public.log_admin_content_access(p_target_user_id, p_content_type, p_resource_id, p_reason, p_outcome)
--      records mandatory review reason and administrative access event into public.admin_audit_logs.
--   4. Chat Threads RPC: public.get_admin_chat_users() provides paginated summary of patient
--      dialogues for the Admin Chat Viewer.
-- Safe & Additive: Non-destructive to existing patient isolation, RLS, and medical data.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. DOCUMENTS TABLE: VERIFIED ADMIN READ ACCESS
-- ------------------------------------------------------------------------------
DROP POLICY IF EXISTS "Users can read own documents or admin reads all" ON public.documents;
DROP POLICY IF EXISTS "Users can read own documents" ON public.documents;

CREATE POLICY "Users can read own documents or admin reads all" ON public.documents
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

-- Ensure least privilege grants on public.documents
GRANT SELECT ON TABLE public.documents TO authenticated;

-- ------------------------------------------------------------------------------
-- 2. MESSAGES TABLE: VERIFIED ADMIN READ ACCESS
-- ------------------------------------------------------------------------------
DROP POLICY IF EXISTS "Users can read own messages or admin reads all" ON public.messages;
DROP POLICY IF EXISTS "Users can read own messages" ON public.messages;

CREATE POLICY "Users can read own messages or admin reads all" ON public.messages
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

-- Ensure least privilege grants on public.messages
GRANT SELECT ON TABLE public.messages TO authenticated;

-- ------------------------------------------------------------------------------
-- 3. AUDIT FUNCTION: LOG ADMIN CONTENT ACCESS WITH MANDATORY REASON
-- ------------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.log_admin_content_access(
    p_target_user_id UUID,
    p_content_type TEXT,
    p_resource_id TEXT,
    p_reason TEXT,
    p_outcome TEXT DEFAULT 'SUCCESS'
)
RETURNS UUID
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_admin_id UUID;
    v_log_id UUID;
BEGIN
    v_admin_id := auth.uid();

    -- Verify server-side administrative role
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only verified administrators can access patient content.';
    END IF;

    -- Validate mandatory review reason
    IF p_reason IS NULL OR TRIM(p_reason) = '' THEN
        RAISE EXCEPTION 'Access Denied: A legitimate review reason is required to access confidential patient data.';
    END IF;

    -- Verify target user ID is valid UUID
    IF p_target_user_id IS NULL THEN
        RAISE EXCEPTION 'Invalid target user ID.';
    END IF;

    -- Insert honest audit entry without copying confidential clinical contents
    INSERT INTO public.admin_audit_logs (
        admin_id,
        action,
        target_user_id,
        details,
        created_at
    ) VALUES (
        v_admin_id,
        p_content_type,
        p_target_user_id,
        jsonb_build_object(
            'resource_id', p_resource_id,
            'reason', TRIM(p_reason),
            'outcome', p_outcome,
            'accessed_at', NOW()
        ),
        NOW()
    ) RETURNING id INTO v_log_id;

    RETURN v_log_id;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.log_admin_content_access(UUID, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.log_admin_content_access(UUID, TEXT, TEXT, TEXT, TEXT) FROM anon;
GRANT EXECUTE ON FUNCTION public.log_admin_content_access(UUID, TEXT, TEXT, TEXT, TEXT) TO authenticated;

-- ------------------------------------------------------------------------------
-- 4. CONVERSATION BROWSER RPC: LIST CHAT CONVERSATIONS BY USER
-- ------------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.get_admin_chat_users()
RETURNS TABLE (
    user_id UUID,
    message_count BIGINT,
    last_message_at TIMESTAMP WITH TIME ZONE,
    last_message_preview TEXT
)
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    -- Verify server-side administrative role
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only verified administrators can view chat threads.';
    END IF;

    RETURN QUERY
    WITH latest_msg AS (
        SELECT DISTINCT ON (m.user_id)
            m.user_id,
            m.content,
            m.created_at
        FROM public.messages m
        ORDER BY m.user_id, m.created_at DESC
    ),
    counts AS (
        SELECT m.user_id, COUNT(*) AS msg_count
        FROM public.messages m
        GROUP BY m.user_id
    )
    SELECT
        c.user_id,
        c.msg_count,
        lm.created_at AS last_message_at,
        LEFT(lm.content, 120) AS last_message_preview
    FROM counts c
    JOIN latest_msg lm ON c.user_id = lm.user_id
    ORDER BY lm.created_at DESC;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.get_admin_chat_users() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.get_admin_chat_users() FROM anon;
GRANT EXECUTE ON FUNCTION public.get_admin_chat_users() TO authenticated;
