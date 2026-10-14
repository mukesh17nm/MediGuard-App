-- ==============================================================================
-- Migration Rollback: 08_rollback_repair_feedback_and_admin_security.sql
-- Description: Genuinely safe and reversible rollback for Migration 08:
--              - Non-destructive to existing user data: preserves public.feedback,
--                public.login_activity, public.admin_audit_logs, public.broadcast_notifications,
--                and public.notification_reads data. No silent DROP TABLE CASCADE.
--              - Drops Migration 08 triggers and trigger functions on public.profiles
--              - Drops newly added RPCs: update_feedback_status_with_audit, get_unread_notification_count,
--                mark_notification_as_read, send_broadcast_notification, get_active_user_stats
--              - Reverts record_login_activity to its Migration 07 baseline definition
--              - Reverts public.profiles SELECT policy back to strict self-only access (Migration 05 baseline)
--              - Reverts public.feedback RLS policies to Migration 06 baseline
--              - Reverts public.login_activity session_status constraint and policies to Migration 07 baseline
--              - Reverts public.admin_audit_logs RLS policy to Migration 07 baseline
--              - Preserves and re-verifies baseline is_mediguard_admin and set_mediguard_user_role
--              - Signals PostgREST to reload schema cache
-- Safety: Non-destructive to all operational and audit data.
-- Manual Execution: Review only. Run in Supabase SQL Editor manually if rollback is required.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. DROP AUDIT TRIGGER ON PROFILES
-- ------------------------------------------------------------------------------
DROP TRIGGER IF EXISTS trg_audit_profiles ON public.profiles;
DROP FUNCTION IF EXISTS public.trg_audit_profile_role_changes();

-- ------------------------------------------------------------------------------
-- 2. DROP NEW RPC FUNCTIONS INTRODUCED BY MIGRATION 08
-- ------------------------------------------------------------------------------
DROP FUNCTION IF EXISTS public.update_feedback_status_with_audit(UUID, TEXT, TEXT);
DROP FUNCTION IF EXISTS public.get_unread_notification_count();
DROP FUNCTION IF EXISTS public.mark_notification_as_read(UUID);
DROP FUNCTION IF EXISTS public.send_broadcast_notification(TEXT, TEXT, TEXT, TEXT, TIMESTAMP WITH TIME ZONE);
DROP FUNCTION IF EXISTS public.get_active_user_stats();

-- ------------------------------------------------------------------------------
-- 3. RESTORE PROFILES RLS POLICY (Revert to Migration 05 self-only access)
-- ------------------------------------------------------------------------------
DROP POLICY IF EXISTS "Users can read own profile or admin reads all" ON public.profiles;
DROP POLICY IF EXISTS "Users can read own profile" ON public.profiles;
CREATE POLICY "Users can read own profile" ON public.profiles
    FOR SELECT TO authenticated
    USING (auth.uid() = id);

-- ------------------------------------------------------------------------------
-- 4. RESTORE FEEDBACK RLS POLICIES (Migration 06 baseline, preserves existing feedback data)
-- ------------------------------------------------------------------------------
DROP POLICY IF EXISTS "Users can read own feedback or admin reads all" ON public.feedback;
CREATE POLICY "Users can read own feedback or admin reads all" ON public.feedback
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

DROP POLICY IF EXISTS "Users can insert own feedback" ON public.feedback;
CREATE POLICY "Users can insert own feedback" ON public.feedback
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id AND status = 'PENDING');

DROP POLICY IF EXISTS "Admins can update feedback" ON public.feedback;
CREATE POLICY "Admins can update feedback" ON public.feedback
    FOR UPDATE TO authenticated
    USING (public.is_mediguard_admin())
    WITH CHECK (public.is_mediguard_admin());

-- ------------------------------------------------------------------------------
-- 5. RESTORE LOGIN_ACTIVITY CONSTRAINT & RPC (Migration 07 baseline, preserves login history)
-- ------------------------------------------------------------------------------
ALTER TABLE IF EXISTS public.login_activity DROP CONSTRAINT IF EXISTS login_activity_session_status_check;
ALTER TABLE IF EXISTS public.login_activity ADD CONSTRAINT login_activity_session_status_check 
    CHECK (session_status IN ('ACTIVE', 'ENDED', 'EXPIRED'));

-- Revert record_login_activity to Migration 07 baseline
CREATE OR REPLACE FUNCTION public.record_login_activity(
    p_session_id UUID,
    p_event_type TEXT,
    p_platform TEXT DEFAULT 'Android',
    p_device_info TEXT DEFAULT NULL,
    p_city TEXT DEFAULT NULL
)
RETURNS UUID
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_user_id UUID;
    v_clean_platform TEXT;
    v_clean_device TEXT;
    v_clean_city TEXT;
    v_existing_id UUID;
    v_new_id UUID;
BEGIN
    v_user_id := auth.uid();
    IF v_user_id IS NULL THEN
        RAISE EXCEPTION 'Authentication required.';
    END IF;

    IF p_session_id IS NULL THEN
        RAISE EXCEPTION 'Session ID is required.';
    END IF;

    IF p_event_type NOT IN ('LOGIN', 'LOGOUT') THEN
        RAISE EXCEPTION 'Invalid event type: must be LOGIN or LOGOUT.';
    END IF;

    v_clean_platform := COALESCE(SUBSTRING(TRIM(p_platform) FROM 1 FOR 50), 'Android');
    v_clean_device   := SUBSTRING(TRIM(p_device_info) FROM 1 FOR 100);
    v_clean_city     := SUBSTRING(TRIM(p_city) FROM 1 FOR 100);

    IF p_event_type = 'LOGIN' THEN
        SELECT id INTO v_existing_id
        FROM public.login_activity
        WHERE session_id = p_session_id AND event_type = 'LOGIN';

        IF v_existing_id IS NOT NULL THEN
            RETURN v_existing_id;
        END IF;

        INSERT INTO public.login_activity (
            session_id, user_id, event_type, platform, device_info, city, session_status, created_at
        ) VALUES (
            p_session_id, v_user_id, 'LOGIN', v_clean_platform, v_clean_device, v_clean_city, 'ACTIVE', NOW()
        )
        ON CONFLICT (session_id, event_type)
        DO UPDATE SET session_status = 'ACTIVE'
        RETURNING id INTO v_new_id;

        RETURN v_new_id;
    ELSE
        SELECT id INTO v_existing_id
        FROM public.login_activity
        WHERE session_id = p_session_id AND event_type = 'LOGOUT';

        IF v_existing_id IS NOT NULL THEN
            RETURN v_existing_id;
        END IF;

        UPDATE public.login_activity
        SET session_status = 'ENDED'
        WHERE session_id = p_session_id AND user_id = v_user_id;

        INSERT INTO public.login_activity (
            session_id, user_id, event_type, platform, device_info, city, session_status, created_at
        ) VALUES (
            p_session_id, v_user_id, 'LOGOUT', v_clean_platform, v_clean_device, v_clean_city, 'ENDED', NOW()
        )
        ON CONFLICT (session_id, event_type)
        DO UPDATE SET session_status = 'ENDED'
        RETURNING id INTO v_new_id;

        RETURN v_new_id;
    END IF;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) FROM anon;
GRANT EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) TO authenticated;

-- ------------------------------------------------------------------------------
-- 6. RESTORE ADMIN_AUDIT_LOGS POLICY (Migration 07 baseline, preserves audit history)
-- ------------------------------------------------------------------------------
DROP POLICY IF EXISTS "Admins can view audit logs" ON public.admin_audit_logs;
CREATE POLICY "Admins can view audit logs" ON public.admin_audit_logs
    FOR SELECT TO authenticated
    USING (public.is_mediguard_admin());

-- ------------------------------------------------------------------------------
-- 7. RESTORE ORIGINAL ADMIN FUNCTIONS (Migration 06 baseline)
-- ------------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.is_mediguard_admin()
RETURNS BOOLEAN
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    RETURN EXISTS (
        SELECT 1
        FROM public.profiles
        WHERE id = auth.uid()
          AND role = 'ADMIN'
          AND (is_suspended IS NULL OR is_suspended = false)
    );
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.is_mediguard_admin() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.is_mediguard_admin() FROM anon;
GRANT EXECUTE ON FUNCTION public.is_mediguard_admin() TO authenticated;

CREATE OR REPLACE FUNCTION public.set_mediguard_user_role(
    target_user_id UUID,
    new_role TEXT,
    new_is_suspended BOOLEAN
)
RETURNS VOID
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only administrators can modify user roles and suspension status.';
    END IF;

    IF target_user_id IS NULL THEN
        RAISE EXCEPTION 'Invalid user ID.';
    END IF;

    IF new_role NOT IN ('USER', 'ADMIN') THEN
        RAISE EXCEPTION 'Invalid role: Must be USER or ADMIN.';
    END IF;

    IF target_user_id = auth.uid() AND (new_role <> 'ADMIN' OR new_is_suspended = true) THEN
        RAISE EXCEPTION 'Cannot demote or suspend your own administrator account.';
    END IF;

    UPDATE public.profiles
    SET role = new_role,
        is_suspended = COALESCE(new_is_suspended, false),
        updated_at = NOW()
    WHERE id = target_user_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'User profile not found.';
    END IF;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.set_mediguard_user_role(UUID, TEXT, BOOLEAN) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.set_mediguard_user_role(UUID, TEXT, BOOLEAN) FROM anon;
GRANT EXECUTE ON FUNCTION public.set_mediguard_user_role(UUID, TEXT, BOOLEAN) TO authenticated;

-- ------------------------------------------------------------------------------
-- 8. NOTE ON OPTIONAL TABLE REMOVAL (MANUAL / BACKUP REQUIRED)
-- ------------------------------------------------------------------------------
-- By default, tables (broadcast_notifications, notification_reads, feedback, login_activity)
-- are NOT dropped during rollback to prevent irreversible data loss.
-- If full teardown of notification tables is explicitly intended in a non-production test environment:
-- UNCOMMENT ONLY AFTER CREATING A MANUAL EXPORT/BACKUP:
-- DROP TABLE IF EXISTS public.notification_reads CASCADE;
-- DROP TABLE IF EXISTS public.broadcast_notifications CASCADE;

-- ------------------------------------------------------------------------------
-- 9. RELOAD SCHEMA CACHE
-- ------------------------------------------------------------------------------
NOTIFY pgrst, 'reload schema';
