-- ==============================================================================
-- Migration: 18_admin_content_audit_and_notification_badge.sql
-- Description:
--   1. Ensures schema compatibility for public.admin_audit_logs.
--   2. Implements public.log_admin_content_access for auditing admin viewing of prescriptions.
--   3. Updates public.get_unread_notification_count to accurately count individual (USER:<uuid>)
--      broadcast notifications for patients and admins.
-- ==============================================================================

-- 0. Ensure admin_audit_logs column compatibility
ALTER TABLE IF EXISTS public.admin_audit_logs
    ADD COLUMN IF NOT EXISTS actor_user_id UUID REFERENCES auth.users(id) ON DELETE SET NULL;

-- 1. Create or replace public.log_admin_content_access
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
    IF p_reason IS NULL OR pg_catalog.btrim(p_reason) = '' THEN
        RAISE EXCEPTION 'Access Denied: A legitimate review reason is required to access confidential patient data.';
    END IF;

    -- Verify target user ID is valid UUID
    IF p_target_user_id IS NULL THEN
        RAISE EXCEPTION 'Invalid target user ID.';
    END IF;

    -- Insert honest audit entry
    INSERT INTO public.admin_audit_logs (
        admin_id,
        actor_user_id,
        action,
        target_user_id,
        details,
        created_at
    ) VALUES (
        v_admin_id,
        v_admin_id,
        p_content_type,
        p_target_user_id,
        pg_catalog.jsonb_build_object(
            'resource_id', p_resource_id,
            'reason', pg_catalog.btrim(p_reason),
            'outcome', p_outcome,
            'accessed_at', pg_catalog.clock_timestamp()
        ),
        pg_catalog.clock_timestamp()
    ) RETURNING id INTO v_log_id;

    RETURN v_log_id;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.log_admin_content_access(UUID, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.log_admin_content_access(UUID, TEXT, TEXT, TEXT, TEXT) FROM anon;
GRANT EXECUTE ON FUNCTION public.log_admin_content_access(UUID, TEXT, TEXT, TEXT, TEXT) TO authenticated;

-- 2. Update get_unread_notification_count to include targeted USER notifications
CREATE OR REPLACE FUNCTION public.get_unread_notification_count()
RETURNS BIGINT
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user_id UUID;
    v_is_admin BOOLEAN;
    v_count BIGINT;
BEGIN
    v_user_id := auth.uid();
    IF v_user_id IS NULL THEN
        RETURN 0;
    END IF;

    v_is_admin := public.is_mediguard_admin();

    SELECT COUNT(bn.id)::BIGINT INTO v_count
    FROM public.broadcast_notifications bn
    LEFT JOIN public.notification_reads nr
           ON nr.notification_id = bn.id
          AND nr.user_id = v_user_id
    WHERE nr.id IS NULL
      AND bn.status = 'SENT'
      AND (bn.scheduled_at IS NULL OR bn.scheduled_at <= pg_catalog.clock_timestamp())
      AND (
          bn.target_audience = 'ALL'
          OR (bn.target_audience = 'PATIENTS' AND NOT v_is_admin)
          OR (bn.target_audience = 'ADMINS' AND v_is_admin)
          OR bn.target_audience = v_user_id::text
          OR bn.target_audience = ('USER:' || v_user_id::text)
      );

    RETURN COALESCE(v_count, 0);
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.get_unread_notification_count() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.get_unread_notification_count() FROM anon;
GRANT EXECUTE ON FUNCTION public.get_unread_notification_count() TO authenticated;
