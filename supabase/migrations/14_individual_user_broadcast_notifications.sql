-- ==============================================================================
-- Migration 14: Individual User & Targeted Broadcast Notifications
-- Allows administrators to send broadcast notifications either to ALL users,
-- specific user groups ('PATIENTS', 'ADMINS'), or an INDIVIDUAL user by user UUID.
-- ==============================================================================

-- 1. Update the send_broadcast_notification function to allow individual user UUIDs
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
    v_clean_audience TEXT;
BEGIN
    -- Only administrators can send broadcast notifications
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

    v_clean_audience := TRIM(p_target_audience);

    -- Validate audience: ALL, PATIENTS, ADMINS, or individual user UUID (with or without 'USER:' prefix)
    IF v_clean_audience NOT IN ('ALL', 'PATIENTS', 'ADMINS') 
       AND NOT (v_clean_audience ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$')
       AND NOT (v_clean_audience ~* '^USER:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$') THEN
        RAISE EXCEPTION 'Invalid target audience: %. Must be ALL, PATIENTS, ADMINS, or a valid user UUID.', p_target_audience;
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
        v_clean_audience,
        p_scheduled_at,
        v_status,
        NOW()
    ) RETURNING id INTO v_notif_id;

    -- Audit log
    BEGIN
        INSERT INTO public.admin_audit_logs (
            admin_id, action, target_user_id, details
        ) VALUES (
            v_admin_id,
            'SEND_BROADCAST_NOTIFICATION',
            CASE 
                WHEN v_clean_audience ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN v_clean_audience::UUID
                WHEN v_clean_audience ~* '^USER:[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' THEN SUBSTRING(v_clean_audience FROM 6)::UUID
                ELSE NULL
            END,
            jsonb_build_object(
                'notification_id', v_notif_id,
                'title', TRIM(p_title),
                'category', p_category,
                'target_audience', v_clean_audience,
                'status', v_status
            )
        );
    EXCEPTION WHEN OTHERS THEN
        -- Non-blocking audit failure
    END;

    RETURN v_notif_id;
END;
$$ LANGUAGE plpgsql;

GRANT EXECUTE ON FUNCTION public.send_broadcast_notification(TEXT, TEXT, TEXT, TEXT, TIMESTAMP WITH TIME ZONE) TO authenticated;

-- 2. Update RLS policy so individual users can see notifications sent specifically to them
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
                OR target_audience = auth.uid()::text
                OR target_audience = ('USER:' || auth.uid()::text)
            )
        )
    );

-- 3. Grant direct INSERT policy for administrators as a safety fallback
DROP POLICY IF EXISTS "Admins can insert broadcast notifications" ON public.broadcast_notifications;
CREATE POLICY "Admins can insert broadcast notifications" ON public.broadcast_notifications
    FOR INSERT TO authenticated
    WITH CHECK (public.is_mediguard_admin());
