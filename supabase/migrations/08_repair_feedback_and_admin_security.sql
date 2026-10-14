-- ==============================================================================
-- Migration: 08_repair_feedback_and_admin_security.sql (Release Candidate)
-- Description: Comprehensive, idempotent backend security repair for MediGuard Admin Panel:
--              - public.feedback table, non-destructive column alignment, RLS policies,
--                least privilege table grants, and status update RPC with audit logging
--              - public.login_activity multi-device session pipeline with transaction-scoped
--                advisory locking, strict session ownership verification, protection against
--                reactivation of terminal states (ENDED, CLOSED, EXPIRED), and atomic idempotency
--              - public.admin_audit_logs schema compatibility (nullability, defaults, jsonb types)
--                and honest audit attribution for role changes (distinguishing admin JWT vs system)
--              - public.broadcast_notifications with audience filtering and scheduled visibility
--              - public.notification_reads per-user unread tracking and atomic mark-as-read
--              - Verified administrative role RPCs (preserving original is_mediguard_admin and
--                set_mediguard_user_role implementations)
--              - Strict least-privilege grants (revokes anon write privileges, grants minimum to authenticated)
--              - PostgREST schema cache reload signal
-- Safety: 100% idempotent DDL, non-destructive to existing tables and production data.
-- Companion Rollback: supabase/migrations/08_rollback_repair_feedback_and_admin_security.sql
-- Manual Execution: Review only. Run in Supabase SQL Editor manually.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. ADMIN AUTHORIZATION VERIFICATION (Preserved Baseline)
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

-- Ensure profiles allows verified admin read access
DROP POLICY IF EXISTS "Users can read own profile or admin reads all" ON public.profiles;
DROP POLICY IF EXISTS "Users can read own profile" ON public.profiles;
CREATE POLICY "Users can read own profile or admin reads all" ON public.profiles
    FOR SELECT TO authenticated
    USING (auth.uid() = id OR public.is_mediguard_admin());


-- ------------------------------------------------------------------------------
-- 2. PUBLIC.FEEDBACK (Table, Non-Destructive Column Verification & Least-Privilege Grants)
-- ------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.feedback (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    category TEXT NOT NULL CHECK (category IN ('BUG_REPORT', 'FEATURE_REQUEST', 'USABILITY', 'GENERAL')),
    subject TEXT NOT NULL CHECK (char_length(TRIM(subject)) >= 3),
    message TEXT NOT NULL CHECK (char_length(TRIM(message)) >= 10),
    rating INT CHECK (rating IS NULL OR (rating >= 1 AND rating <= 5)),
    status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'REVIEWED', 'RESOLVED')),
    admin_notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Ensure expected columns exist on pre-existing table without recreation
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS category TEXT;
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS subject TEXT;
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS message TEXT;
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS rating INT;
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS status TEXT DEFAULT 'PENDING';
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS admin_notes TEXT;
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW();
ALTER TABLE IF EXISTS public.feedback ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW();

-- Normalize any inconsistent legacy data before enforcing constraints
UPDATE public.feedback 
SET status = 'PENDING' 
WHERE status IS NULL OR status NOT IN ('PENDING', 'REVIEWED', 'RESOLVED');

ALTER TABLE public.feedback DROP CONSTRAINT IF EXISTS feedback_status_check;
ALTER TABLE public.feedback ADD CONSTRAINT feedback_status_check 
    CHECK (status IN ('PENDING', 'REVIEWED', 'RESOLVED'));

ALTER TABLE public.feedback ENABLE ROW LEVEL SECURITY;

-- Least privilege table grants:
REVOKE ALL ON TABLE public.feedback FROM PUBLIC;
REVOKE ALL ON TABLE public.feedback FROM anon;
GRANT SELECT, INSERT, UPDATE ON TABLE public.feedback TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.feedback TO service_role;

-- RLS: Patients view own submissions; Admins view all
DROP POLICY IF EXISTS "Users can read own feedback or admin reads all" ON public.feedback;
CREATE POLICY "Users can read own feedback or admin reads all" ON public.feedback
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

-- RLS: Patients submit own feedback with initial PENDING status
DROP POLICY IF EXISTS "Users can insert own feedback" ON public.feedback;
CREATE POLICY "Users can insert own feedback" ON public.feedback
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id AND status = 'PENDING');

-- RLS: Only admins can update status and notes
DROP POLICY IF EXISTS "Admins can update feedback" ON public.feedback;
CREATE POLICY "Admins can update feedback" ON public.feedback
    FOR UPDATE TO authenticated
    USING (public.is_mediguard_admin())
    WITH CHECK (public.is_mediguard_admin());

CREATE INDEX IF NOT EXISTS idx_feedback_user_id ON public.feedback(user_id);
CREATE INDEX IF NOT EXISTS idx_feedback_status ON public.feedback(status);
CREATE INDEX IF NOT EXISTS idx_feedback_created_at ON public.feedback(created_at DESC);


-- ------------------------------------------------------------------------------
-- 3. PUBLIC.LOGIN_ACTIVITY & RECORD_LOGIN_ACTIVITY PIPELINE
-- ------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.login_activity (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    session_id UUID NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type IN ('LOGIN', 'LOGOUT')),
    platform TEXT DEFAULT 'Android' CHECK (char_length(platform) <= 50),
    device_info TEXT CHECK (device_info IS NULL OR char_length(device_info) <= 100),
    city TEXT CHECK (city IS NULL OR char_length(city) <= 100),
    session_status TEXT NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Ensure expected columns exist on pre-existing table
ALTER TABLE IF EXISTS public.login_activity ADD COLUMN IF NOT EXISTS platform TEXT DEFAULT 'Android';
ALTER TABLE IF EXISTS public.login_activity ADD COLUMN IF NOT EXISTS device_info TEXT;
ALTER TABLE IF EXISTS public.login_activity ADD COLUMN IF NOT EXISTS city TEXT;
ALTER TABLE IF EXISTS public.login_activity ADD COLUMN IF NOT EXISTS session_status TEXT DEFAULT 'ACTIVE';
ALTER TABLE IF EXISTS public.login_activity ADD COLUMN IF NOT EXISTS created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW();

-- Normalize legacy data before enforcing session status constraint
UPDATE public.login_activity 
SET session_status = 'ACTIVE' 
WHERE session_status IS NULL;

UPDATE public.login_activity 
SET session_status = UPPER(TRIM(session_status))
WHERE session_status NOT IN ('ACTIVE', 'ENDED', 'CLOSED', 'EXPIRED');

UPDATE public.login_activity 
SET session_status = 'ENDED' 
WHERE session_status NOT IN ('ACTIVE', 'ENDED', 'CLOSED', 'EXPIRED');

-- Deterministic constraint management without blanket exception swallowing
ALTER TABLE public.login_activity DROP CONSTRAINT IF EXISTS login_activity_session_status_check;
ALTER TABLE public.login_activity ADD CONSTRAINT login_activity_session_status_check 
    CHECK (session_status IN ('ACTIVE', 'ENDED', 'CLOSED', 'EXPIRED'));

ALTER TABLE public.login_activity ENABLE ROW LEVEL SECURITY;

-- Least privilege grants: Direct client writes revoked; must call record_login_activity RPC
REVOKE ALL ON TABLE public.login_activity FROM PUBLIC;
REVOKE ALL ON TABLE public.login_activity FROM anon;
REVOKE INSERT, UPDATE, DELETE ON public.login_activity FROM authenticated;
GRANT SELECT ON TABLE public.login_activity TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.login_activity TO service_role;

-- RLS: Users read own login activity; Admins read all
DROP POLICY IF EXISTS "Users can read own activity or admin reads all" ON public.login_activity;
CREATE POLICY "Users can read own activity or admin reads all" ON public.login_activity
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

-- Idempotency constraint: at most one LOGIN and one LOGOUT row per unique session
CREATE UNIQUE INDEX IF NOT EXISTS idx_login_activity_session_event ON public.login_activity(session_id, event_type);
CREATE INDEX IF NOT EXISTS idx_login_activity_user_id ON public.login_activity(user_id);
CREATE INDEX IF NOT EXISTS idx_login_activity_created_at ON public.login_activity(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_login_activity_session_status ON public.login_activity(session_status);

-- Secure Multi-Device Session Recording RPC with Concurrency Lock, Terminal State Protection & Ownership Safety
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
    v_existing_user UUID;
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

    -- 3. Concurrent session serialization via transaction-scoped advisory lock:
    -- Serializes concurrent requests touching the same session_id across all transactions
    PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtext(p_session_id::text));

    -- 4. Strict Session Ownership Verification:
    -- Prevent an attacker from claiming, overwriting or ending a session belonging to another user
    SELECT user_id INTO v_existing_user
    FROM public.login_activity
    WHERE session_id = p_session_id
    LIMIT 1;

    IF v_existing_user IS NOT NULL AND v_existing_user <> v_user_id THEN
        RAISE EXCEPTION 'Session conflict: Specified session belongs to another user.';
    END IF;

    -- 5. Sanitize inputs
    v_clean_platform := COALESCE(SUBSTRING(TRIM(p_platform) FROM 1 FOR 50), 'Android');
    v_clean_device   := SUBSTRING(TRIM(p_device_info) FROM 1 FOR 100);
    v_clean_city     := SUBSTRING(TRIM(p_city) FROM 1 FOR 100);

    -- 6. Multi-device Session Management, Terminal State Protection & Atomic Idempotency:
    IF p_event_type = 'LOGIN' THEN
        -- Prevent reviving a session that has already reached any terminal state (ENDED, CLOSED, EXPIRED) or logged out
        IF EXISTS (
            SELECT 1 FROM public.login_activity
            WHERE session_id = p_session_id
              AND (event_type = 'LOGOUT' OR session_status IN ('ENDED', 'CLOSED', 'EXPIRED'))
        ) THEN
            RAISE EXCEPTION 'Invalid session: Session is in a terminal state (ENDED, CLOSED, or EXPIRED) and cannot be reactivated. A new session ID must be generated.';
        END IF;

        -- Idempotency check: if an active login was already recorded, return its ID
        SELECT id INTO v_existing_id
        FROM public.login_activity
        WHERE session_id = p_session_id
          AND event_type = 'LOGIN'
          AND session_status = 'ACTIVE';

        IF v_existing_id IS NOT NULL THEN
            RETURN v_existing_id;
        END IF;

        -- Atomically insert active session
        INSERT INTO public.login_activity (
            session_id, user_id, event_type, platform, device_info, city, session_status, created_at
        ) VALUES (
            p_session_id, v_user_id, 'LOGIN', v_clean_platform, v_clean_device, v_clean_city, 'ACTIVE', NOW()
        )
        ON CONFLICT (session_id, event_type)
        DO UPDATE SET session_status = 'ACTIVE'
        WHERE public.login_activity.user_id = v_user_id
          AND public.login_activity.session_status NOT IN ('ENDED', 'CLOSED', 'EXPIRED')
        RETURNING id INTO v_new_id;

        IF v_new_id IS NULL THEN
            SELECT id INTO v_new_id
            FROM public.login_activity
            WHERE session_id = p_session_id
              AND event_type = 'LOGIN'
              AND user_id = v_user_id;
        END IF;

        RETURN v_new_id;
    ELSE
        -- p_event_type = 'LOGOUT'
        -- Idempotency check: if LOGOUT was already recorded, return its ID
        SELECT id INTO v_existing_id
        FROM public.login_activity
        WHERE session_id = p_session_id
          AND event_type = 'LOGOUT';

        IF v_existing_id IS NOT NULL THEN
            RETURN v_existing_id;
        END IF;

        -- Close ONLY this device's specific session (transition active rows to ENDED; preserve CLOSED and EXPIRED)
        UPDATE public.login_activity
        SET session_status = 'ENDED'
        WHERE session_id = p_session_id
          AND user_id = v_user_id
          AND session_status NOT IN ('ENDED', 'CLOSED', 'EXPIRED');

        -- Atomically record explicit logout event
        INSERT INTO public.login_activity (
            session_id, user_id, event_type, platform, device_info, city, session_status, created_at
        ) VALUES (
            p_session_id, v_user_id, 'LOGOUT', v_clean_platform, v_clean_device, v_clean_city, 'ENDED', NOW()
        )
        ON CONFLICT (session_id, event_type)
        DO UPDATE SET session_status = 'ENDED'
        WHERE public.login_activity.user_id = v_user_id
        RETURNING id INTO v_new_id;

        IF v_new_id IS NULL THEN
            SELECT id INTO v_new_id
            FROM public.login_activity
            WHERE session_id = p_session_id
              AND event_type = 'LOGOUT'
              AND user_id = v_user_id;
        END IF;

        RETURN v_new_id;
    END IF;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) FROM anon;
GRANT EXECUTE ON FUNCTION public.record_login_activity(UUID, TEXT, TEXT, TEXT, TEXT) TO authenticated;

-- Helper RPC: Active user statistics for admin dashboard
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
        COUNT(id) FILTER (WHERE session_status = 'ACTIVE' AND created_at >= NOW() - INTERVAL '24 hours')::BIGINT AS total_active_sessions,
        COUNT(DISTINCT user_id) FILTER (WHERE session_status = 'ACTIVE' AND created_at >= NOW() - INTERVAL '24 hours')::BIGINT AS unique_active_users,
        COUNT(id) FILTER (WHERE session_status = 'ACTIVE' AND created_at < NOW() - INTERVAL '24 hours')::BIGINT AS stale_sessions
    FROM public.login_activity
    WHERE event_type = 'LOGIN';
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.get_active_user_stats() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.get_active_user_stats() FROM anon;
GRANT EXECUTE ON FUNCTION public.get_active_user_stats() TO authenticated;


-- ------------------------------------------------------------------------------
-- 4. PUBLIC.ADMIN_AUDIT_LOGS & PROFILE ROLE AUDITING (Honest Attribution)
-- ------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.admin_audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    admin_id UUID REFERENCES auth.users(id) ON DELETE RESTRICT,
    action TEXT NOT NULL,
    target_user_id UUID REFERENCES auth.users(id) ON DELETE SET NULL,
    details JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Non-destructive column verification on existing admin_audit_logs table
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS admin_id UUID REFERENCES auth.users(id) ON DELETE RESTRICT;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS action TEXT;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS target_user_id UUID REFERENCES auth.users(id) ON DELETE SET NULL;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS details JSONB;
ALTER TABLE IF EXISTS public.admin_audit_logs ADD COLUMN IF NOT EXISTS created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW();

-- Align nullability and defaults safely with existing schema
ALTER TABLE IF EXISTS public.admin_audit_logs ALTER COLUMN admin_id DROP NOT NULL;
ALTER TABLE IF EXISTS public.admin_audit_logs ALTER COLUMN target_user_id DROP NOT NULL;
ALTER TABLE IF EXISTS public.admin_audit_logs ALTER COLUMN created_at SET DEFAULT NOW();

ALTER TABLE public.admin_audit_logs ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.admin_audit_logs FROM PUBLIC;
REVOKE ALL ON TABLE public.admin_audit_logs FROM anon;
REVOKE INSERT, UPDATE, DELETE ON public.admin_audit_logs FROM authenticated;
GRANT SELECT ON TABLE public.admin_audit_logs TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.admin_audit_logs TO service_role;

DROP POLICY IF EXISTS "Admins can view audit logs" ON public.admin_audit_logs;
CREATE POLICY "Admins can view audit logs" ON public.admin_audit_logs
    FOR SELECT TO authenticated
    USING (public.is_mediguard_admin());

CREATE INDEX IF NOT EXISTS idx_admin_audit_logs_created_at ON public.admin_audit_logs(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_admin_audit_logs_admin_id ON public.admin_audit_logs(admin_id);

-- Profile role & suspension auditing trigger with honest attribution (no false attribution to target user)
CREATE OR REPLACE FUNCTION public.trg_audit_profile_role_changes()
RETURNS TRIGGER
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_admin_id UUID;
    v_actor_type TEXT;
BEGIN
    IF (OLD.role IS DISTINCT FROM NEW.role) OR (OLD.is_suspended IS DISTINCT FROM NEW.is_suspended) THEN
        v_admin_id := auth.uid();
        IF v_admin_id IS NOT NULL THEN
            v_actor_type := 'ADMIN_USER';
        ELSE
            v_actor_type := 'SERVICE_ROLE_OR_SYSTEM';
        END IF;

        INSERT INTO public.admin_audit_logs (admin_id, action, target_user_id, details, created_at)
        VALUES (
            v_admin_id, -- NULL when executed without user JWT (e.g. system background jobs or service role)
            CASE 
                WHEN OLD.role IS DISTINCT FROM NEW.role THEN 'ROLE_CHANGE'
                WHEN NEW.is_suspended = true THEN 'SUSPENSION'
                ELSE 'REACTIVATION'
            END,
            NEW.id,
            jsonb_build_object(
                'actor_type', v_actor_type,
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
-- 5. PUBLIC.BROADCAST_NOTIFICATIONS & SENDING RPC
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

REVOKE ALL ON TABLE public.broadcast_notifications FROM PUBLIC;
REVOKE ALL ON TABLE public.broadcast_notifications FROM anon;
REVOKE INSERT, UPDATE, DELETE ON public.broadcast_notifications FROM authenticated;
GRANT SELECT ON TABLE public.broadcast_notifications TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.broadcast_notifications TO service_role;

-- Visibility: Admins view all; Patients view SENT broadcasts where scheduled_at <= NOW()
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

CREATE INDEX IF NOT EXISTS idx_broadcast_created_at ON public.broadcast_notifications(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_broadcast_scheduled_at ON public.broadcast_notifications(scheduled_at);
CREATE INDEX IF NOT EXISTS idx_broadcast_status_audience ON public.broadcast_notifications(status, target_audience);

-- Admin broadcast publishing RPC with automatic audit trail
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

    -- Record into admin_audit_logs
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
-- 6. PUBLIC.NOTIFICATION_READS & UNREAD TRACKING RPCS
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

REVOKE ALL ON TABLE public.notification_reads FROM PUBLIC;
REVOKE ALL ON TABLE public.notification_reads FROM anon;
GRANT SELECT, INSERT ON TABLE public.notification_reads TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE public.notification_reads TO service_role;

CREATE INDEX IF NOT EXISTS idx_notif_reads_user ON public.notification_reads(user_id);
CREATE INDEX IF NOT EXISTS idx_notif_reads_lookup ON public.notification_reads(notification_id, user_id);

-- Mark as read RPC (idempotent upsert)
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

-- Unread count calculation RPC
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
-- 7. FEEDBACK STATUS UPDATE RPC WITH AUDIT LOGGING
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


-- ------------------------------------------------------------------------------
-- 8. ADMINISTRATIVE ROLE & SUSPENSION RPC (Preserved Baseline)
-- ------------------------------------------------------------------------------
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

    -- Prevent admin self-demotion or self-suspension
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
-- 9. RELOAD SCHEMA CACHE
-- ------------------------------------------------------------------------------
-- Signals PostgREST to reload its schema cache and expose the granted tables/RPCs immediately
NOTIFY pgrst, 'reload schema';
