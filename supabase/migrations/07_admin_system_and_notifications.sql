-- ==============================================================================
-- Migration: 07_admin_system_and_notifications.sql (Final Revision)
-- Description: Multi-device session tracking with unique session_id scoping,
--              broadcast notifications with scheduled visibility, per-user read state,
--              and non-destructive audit log compatibility.
-- Preserves: is_mediguard_admin(), set_mediguard_user_role(), existing admin_audit_logs.
-- Safe & Idempotent: Can be executed multiple times without error or data loss.
-- IMPORTANT: Review only. Do not execute automatically against live Supabase.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. COMPATIBILITY & SECURITY ON EXISTING admin_audit_logs TABLE
-- ------------------------------------------------------------------------------
-- Ensure expected columns exist on the existing admin_audit_logs table without recreation
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS admin_id UUID REFERENCES auth.users(id) ON DELETE RESTRICT;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS action TEXT;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS target_user_id UUID REFERENCES auth.users(id) ON DELETE SET NULL;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS details JSONB;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW();

-- Ensure RLS is active on the existing admin_audit_logs table
ALTER TABLE IF EXISTS public.admin_audit_logs ENABLE ROW LEVEL SECURITY;

-- Restrict SELECT strictly to verified administrators
DROP POLICY IF EXISTS "Admins can view audit logs" ON public.admin_audit_logs;
CREATE POLICY "Admins can view audit logs" ON public.admin_audit_logs
    FOR SELECT TO authenticated
    USING (public.is_mediguard_admin());

-- Revoke direct client write privileges to prevent clients from forging audit trails
REVOKE INSERT, UPDATE, DELETE ON public.admin_audit_logs FROM PUBLIC;
REVOKE INSERT, UPDATE, DELETE ON public.admin_audit_logs FROM anon;
REVOKE INSERT, UPDATE, DELETE ON public.admin_audit_logs FROM authenticated;
GRANT SELECT ON public.admin_audit_logs TO authenticated;

-- Non-intrusive trigger to automatically record role & suspension updates into admin_audit_logs
-- Leaves existing set_mediguard_user_role() and is_mediguard_admin() functions completely untouched.
CREATE OR REPLACE FUNCTION public.trg_audit_profile_role_changes()
RETURNS TRIGGER
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF (OLD.role IS DISTINCT FROM NEW.role) OR (OLD.is_suspended IS DISTINCT FROM NEW.is_suspended) THEN
        INSERT INTO public.admin_audit_logs (admin_id, action, target_user_id, details, created_at)
        VALUES (
            COALESCE(auth.uid(), NEW.id),
            CASE 
                WHEN OLD.role IS DISTINCT FROM NEW.role THEN 'ROLE_CHANGE'
                WHEN NEW.is_suspended = true THEN 'SUSPENSION'
                ELSE 'REACTIVATION'
            END,
            NEW.id,
            jsonb_build_object(
                'old_role', OLD.role,
                'new_role', NEW.role,
                'old_suspended', OLD.is_suspended,
                'new_suspended', NEW.is_suspended
            ),
            NOW()
        );
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_audit_profiles ON public.profiles;
CREATE TRIGGER trg_audit_profiles
    AFTER UPDATE ON public.profiles
    FOR EACH ROW
    EXECUTE FUNCTION public.trg_audit_profile_role_changes();


-- ------------------------------------------------------------------------------
-- 2. MULTI-DEVICE LOGIN & LOGOUT ACTIVITY PIPELINE
-- ------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.login_activity (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id UUID NOT NULL,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    event_type TEXT NOT NULL CHECK (event_type IN ('LOGIN', 'LOGOUT')),
    platform TEXT NOT NULL DEFAULT 'Android' CHECK (char_length(platform) <= 50),
    device_info TEXT CHECK (device_info IS NULL OR char_length(device_info) <= 100),
    city TEXT CHECK (city IS NULL OR char_length(city) <= 100),
    session_status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (session_status IN ('ACTIVE', 'ENDED', 'EXPIRED')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

ALTER TABLE public.login_activity ENABLE ROW LEVEL SECURITY;

-- Regular users see only their own activity; verified admins see all
DROP POLICY IF EXISTS "Users can read own activity or admin reads all" ON public.login_activity;
CREATE POLICY "Users can read own activity or admin reads all" ON public.login_activity
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

-- Disallow arbitrary direct INSERT/UPDATE/DELETE from client to prevent spoofing
REVOKE INSERT, UPDATE, DELETE ON public.login_activity FROM PUBLIC;
REVOKE INSERT, UPDATE, DELETE ON public.login_activity FROM anon;
REVOKE INSERT, UPDATE, DELETE ON public.login_activity FROM authenticated;
GRANT SELECT ON public.login_activity TO authenticated;

-- Database-level idempotency constraint: each session can have at most one LOGIN and one LOGOUT
CREATE UNIQUE INDEX IF NOT EXISTS idx_login_activity_session_event ON public.login_activity(session_id, event_type);
CREATE INDEX IF NOT EXISTS idx_login_activity_user_id ON public.login_activity(user_id);
CREATE INDEX IF NOT EXISTS idx_login_activity_created_at ON public.login_activity(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_login_activity_session_status ON public.login_activity(session_status);

-- Secure RPC to record multi-device login and logout events with session scoping and idempotency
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
    -- 1. Identify caller strictly from authenticated JWT token
    v_user_id := auth.uid();
    IF v_user_id IS NULL THEN
        RAISE EXCEPTION 'Authentication required.';
    END IF;

    IF p_session_id IS NULL THEN
        RAISE EXCEPTION 'Session ID is required.';
    END IF;

    -- 2. Validate event type
    IF p_event_type NOT IN ('LOGIN', 'LOGOUT') THEN
        RAISE EXCEPTION 'Invalid event type: must be LOGIN or LOGOUT.';
    END IF;

    -- 3. Sanitize inputs
    v_clean_platform := COALESCE(SUBSTRING(TRIM(p_platform) FROM 1 FOR 50), 'Android');
    v_clean_device   := SUBSTRING(TRIM(p_device_info) FROM 1 FOR 100);
    v_clean_city     := SUBSTRING(TRIM(p_city) FROM 1 FOR 100);

    -- 4. Multi-device Session Management & Idempotency:
    IF p_event_type = 'LOGIN' THEN
        -- Check if this specific session was already recorded (idempotency check)
        SELECT id INTO v_existing_id
        FROM public.login_activity
        WHERE session_id = p_session_id
          AND event_type = 'LOGIN';

        IF v_existing_id IS NOT NULL THEN
            -- Idempotent return: do not insert duplicate row
            RETURN v_existing_id;
        END IF;

        -- Insert new active session for THIS specific device/session
        -- Does NOT close other sessions for this user on other devices!
        INSERT INTO public.login_activity (
            session_id, user_id, event_type, platform, device_info, city, session_status, created_at
        ) VALUES (
            p_session_id, v_user_id, 'LOGIN', v_clean_platform, v_clean_device, v_clean_city, 'ACTIVE', NOW()
        ) RETURNING id INTO v_new_id;

        RETURN v_new_id;
    ELSE
        -- p_event_type = 'LOGOUT'
        -- Check if logout was already recorded for this session (idempotency check)
        SELECT id INTO v_existing_id
        FROM public.login_activity
        WHERE session_id = p_session_id
          AND event_type = 'LOGOUT';

        IF v_existing_id IS NOT NULL THEN
            RETURN v_existing_id;
        END IF;

        -- Close ONLY this device's specific session (other devices remain active)
        UPDATE public.login_activity
        SET session_status = 'ENDED'
        WHERE session_id = p_session_id
          AND user_id = v_user_id;

        -- Record explicit logout event for this session
        INSERT INTO public.login_activity (
            session_id, user_id, event_type, platform, device_info, city, session_status, created_at
        ) VALUES (
            p_session_id, v_user_id, 'LOGOUT', v_clean_platform, v_clean_device, v_clean_city, 'ENDED', NOW()
        ) RETURNING id INTO v_new_id;

        RETURN v_new_id;
    END IF;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) FROM anon;
GRANT EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) TO authenticated;

-- Helper function to accurately calculate active user & session counts
-- Accurately handles stale/dead sessions (>24h without explicit logout) without reporting fake logouts
CREATE OR REPLACE FUNCTION public.get_active_user_stats()
RETURNS TABLE (
    total_active_sessions BIGINT,
    unique_active_users BIGINT,
    stale_sessions BIGINT
)
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied.';
    END IF;

    RETURN QUERY
    SELECT 
        -- Count only currently confirmed active sessions within the last 24 hours
        COUNT(id) FILTER (WHERE session_status = 'ACTIVE' AND created_at >= NOW() - INTERVAL '24 hours')::BIGINT AS total_active_sessions,
        COUNT(DISTINCT user_id) FILTER (WHERE session_status = 'ACTIVE' AND created_at >= NOW() - INTERVAL '24 hours')::BIGINT AS unique_active_users,
        -- Stale sessions: sessions never explicitly logged out but exceeding 24 hours
        COUNT(id) FILTER (WHERE session_status = 'ACTIVE' AND created_at < NOW() - INTERVAL '24 hours')::BIGINT AS stale_sessions
    FROM public.login_activity
    WHERE event_type = 'LOGIN';
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.get_active_user_stats() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.get_active_user_stats() FROM anon;
GRANT EXECUTE ON FUNCTION public.get_active_user_stats() TO authenticated;


-- ------------------------------------------------------------------------------
-- 3. BROADCAST NOTIFICATIONS TABLE & PUBLISHING RPC
-- ------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.broadcast_notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    created_by UUID NOT NULL REFERENCES auth.users(id) ON DELETE RESTRICT,
    title TEXT NOT NULL CHECK (char_length(TRIM(title)) BETWEEN 3 AND 100),
    message TEXT NOT NULL CHECK (char_length(TRIM(message)) BETWEEN 5 AND 1000),
    category TEXT NOT NULL CHECK (category IN (
        'IMPORTANT',
        'MAINTENANCE',
        'NEW_FEATURE',
        'REMINDER',
        'GENERAL'
    )),
    target_audience TEXT NOT NULL CHECK (target_audience IN (
        'ALL',
        'PATIENTS',
        'ADMINS'
    )),
    scheduled_at TIMESTAMP WITH TIME ZONE,
    status TEXT NOT NULL DEFAULT 'SENT' CHECK (status IN ('SENT', 'SCHEDULED', 'DRAFT')),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

ALTER TABLE public.broadcast_notifications ENABLE ROW LEVEL SECURITY;

-- Strict Visibility Policy:
-- - Admins can read all broadcasts (draft, scheduled, and sent).
-- - Regular users can ONLY read broadcasts where status = 'SENT', scheduled_at <= NOW(),
--   and target_audience matches their role.
DROP POLICY IF EXISTS "Audience visibility for broadcast notifications" ON public.broadcast_notifications;
CREATE POLICY "Audience visibility for broadcast notifications" ON public.broadcast_notifications
    FOR SELECT TO authenticated
    USING (
        public.is_mediguard_admin()
        OR (
            status = 'SENT'
            AND (scheduled_at IS NULL OR scheduled_at <= NOW())
            AND (
                target_audience = 'ALL'
                OR (target_audience = 'PATIENTS' AND NOT public.is_mediguard_admin())
                OR (target_audience = 'ADMINS' AND public.is_mediguard_admin())
            )
        )
    );

-- Direct client INSERT/UPDATE/DELETE revoked; handled through secure RPC
REVOKE INSERT, UPDATE, DELETE ON public.broadcast_notifications FROM PUBLIC;
REVOKE INSERT, UPDATE, DELETE ON public.broadcast_notifications FROM anon;
REVOKE INSERT, UPDATE, DELETE ON public.broadcast_notifications FROM authenticated;
GRANT SELECT ON public.broadcast_notifications TO authenticated;

CREATE INDEX IF NOT EXISTS idx_broadcast_created_at ON public.broadcast_notifications(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_broadcast_scheduled_at ON public.broadcast_notifications(scheduled_at);
CREATE INDEX IF NOT EXISTS idx_broadcast_status_audience ON public.broadcast_notifications(status, target_audience);

-- Secure RPC for admins to send or schedule a broadcast notification
CREATE OR REPLACE FUNCTION public.send_broadcast_notification(
    p_title TEXT,
    p_message TEXT,
    p_category TEXT,
    p_target_audience TEXT DEFAULT 'ALL',
    p_scheduled_at TIMESTAMP WITH TIME ZONE DEFAULT NULL
)
RETURNS UUID
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_admin_id UUID;
    v_status TEXT;
    v_notif_id UUID;
BEGIN
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only administrators can broadcast notifications.';
    END IF;

    v_admin_id := auth.uid();

    IF p_title IS NULL OR char_length(TRIM(p_title)) < 3 OR char_length(TRIM(p_title)) > 100 THEN
        RAISE EXCEPTION 'Title must be between 3 and 100 characters.';
    END IF;

    IF p_message IS NULL OR char_length(TRIM(p_message)) < 5 OR char_length(TRIM(p_message)) > 1000 THEN
        RAISE EXCEPTION 'Message must be between 5 and 1000 characters.';
    END IF;

    IF p_category NOT IN ('IMPORTANT', 'MAINTENANCE', 'NEW_FEATURE', 'REMINDER', 'GENERAL') THEN
        RAISE EXCEPTION 'Invalid category: %', p_category;
    END IF;

    IF p_target_audience NOT IN ('ALL', 'PATIENTS', 'ADMINS') THEN
        RAISE EXCEPTION 'Invalid target audience: %', p_target_audience;
    END IF;

    IF p_scheduled_at IS NOT NULL AND p_scheduled_at > NOW() THEN
        v_status := 'SCHEDULED';
    ELSE
        v_status := 'SENT';
    END IF;

    INSERT INTO public.broadcast_notifications (
        created_by, title, message, category, target_audience, scheduled_at, status, created_at
    ) VALUES (
        v_admin_id,
        TRIM(p_title),
        TRIM(p_message),
        p_category,
        p_target_audience,
        p_scheduled_at,
        v_status,
        NOW()
    ) RETURNING id INTO v_notif_id;

    -- Automatically audit this administrative action into existing admin_audit_logs
    INSERT INTO public.admin_audit_logs (admin_id, action, target_user_id, details, created_at)
    VALUES (
        v_admin_id,
        'BROADCAST_SENT',
        NULL,
        jsonb_build_object(
            'notification_id', v_notif_id,
            'title', TRIM(p_title),
            'category', p_category,
            'target_audience', p_target_audience,
            'status', v_status
        ),
        NOW()
    );

    RETURN v_notif_id;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.send_broadcast_notification(TEXT, TEXT, TEXT, TEXT, TIMESTAMP WITH TIME ZONE) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.send_broadcast_notification(TEXT, TEXT, TEXT, TEXT, TIMESTAMP WITH TIME ZONE) FROM anon;
GRANT EXECUTE ON FUNCTION public.send_broadcast_notification(TEXT, TEXT, TEXT, TEXT, TIMESTAMP WITH TIME ZONE) TO authenticated;


-- ------------------------------------------------------------------------------
-- 4. PER-USER NOTIFICATION READ STATE
-- ------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.notification_reads (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    notification_id UUID NOT NULL REFERENCES public.broadcast_notifications(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    read_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_notification_user_read UNIQUE (notification_id, user_id)
);

ALTER TABLE public.notification_reads ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Users can read own notification read states" ON public.notification_reads;
CREATE POLICY "Users can read own notification read states" ON public.notification_reads
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can mark notifications as read" ON public.notification_reads;
CREATE POLICY "Users can mark notifications as read" ON public.notification_reads
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id);

GRANT SELECT, INSERT ON public.notification_reads TO authenticated;
REVOKE UPDATE, DELETE ON public.notification_reads FROM authenticated;
REVOKE ALL ON public.notification_reads FROM anon;

CREATE INDEX IF NOT EXISTS idx_notif_reads_user ON public.notification_reads(user_id);
CREATE INDEX IF NOT EXISTS idx_notif_reads_lookup ON public.notification_reads(notification_id, user_id);

-- Secure RPC to mark a notification as read (idempotent upsert)
CREATE OR REPLACE FUNCTION public.mark_notification_as_read(
    p_notification_id UUID
)
RETURNS VOID
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF auth.uid() IS NULL THEN
        RAISE EXCEPTION 'Authentication required.';
    END IF;

    INSERT INTO public.notification_reads (notification_id, user_id, read_at)
    VALUES (p_notification_id, auth.uid(), NOW())
    ON CONFLICT (notification_id, user_id)
    DO UPDATE SET read_at = NOW();
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.mark_notification_as_read(UUID) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.mark_notification_as_read(UUID) FROM anon;
GRANT EXECUTE ON FUNCTION public.mark_notification_as_read(UUID) TO authenticated;

-- Secure RPC to get current unread count for top notification bell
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
      AND (bn.scheduled_at IS NULL OR bn.scheduled_at <= NOW())
      AND (
          bn.target_audience = 'ALL'
          OR (bn.target_audience = 'PATIENTS' AND NOT v_is_admin)
          OR (bn.target_audience = 'ADMINS' AND v_is_admin)
      );

    RETURN COALESCE(v_count, 0);
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.get_unread_notification_count() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.get_unread_notification_count() FROM anon;
GRANT EXECUTE ON FUNCTION public.get_unread_notification_count() TO authenticated;


-- ------------------------------------------------------------------------------
-- 5. AUDIT LOGGING FOR FEEDBACK STATUS UPDATES
-- ------------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.update_feedback_status_with_audit(
    p_feedback_id UUID,
    p_new_status TEXT,
    p_admin_notes TEXT DEFAULT NULL
)
RETURNS VOID
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_admin_id UUID;
    v_target_user_id UUID;
    v_old_status TEXT;
BEGIN
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only administrators can update feedback.';
    END IF;

    v_admin_id := auth.uid();

    IF p_new_status NOT IN ('PENDING', 'REVIEWED', 'RESOLVED') THEN
        RAISE EXCEPTION 'Invalid status: %', p_new_status;
    END IF;

    SELECT user_id, status INTO v_target_user_id, v_old_status
    FROM public.feedback
    WHERE id = p_feedback_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Feedback record not found.';
    END IF;

    UPDATE public.feedback
    SET status = p_new_status,
        admin_notes = COALESCE(p_admin_notes, admin_notes),
        updated_at = NOW()
    WHERE id = p_feedback_id;

    -- Record in existing admin_audit_logs table
    INSERT INTO public.admin_audit_logs (admin_id, action, target_user_id, details, created_at)
    VALUES (
        v_admin_id,
        'FEEDBACK_STATUS_CHANGE',
        v_target_user_id,
        jsonb_build_object(
            'feedback_id', p_feedback_id,
            'old_status', v_old_status,
            'new_status', p_new_status,
            'notes', p_admin_notes
        ),
        NOW()
    );
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.update_feedback_status_with_audit(UUID, TEXT, TEXT) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.update_feedback_status_with_audit(UUID, TEXT, TEXT) FROM anon;
GRANT EXECUTE ON FUNCTION public.update_feedback_status_with_audit(UUID, TEXT, TEXT) TO authenticated;
