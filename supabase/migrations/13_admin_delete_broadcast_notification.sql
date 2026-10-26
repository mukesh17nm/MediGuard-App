-- ==============================================================================
-- Migration 13: Admin Delete Broadcast Notification RPC & Policies
-- Allows authorized MediGuard administrators to selectively delete broadcast 
-- notifications so that deleted announcements are immediately hidden from all users.
-- ==============================================================================

-- 1. Secure RPC function for deleting a selective broadcast notification
CREATE OR REPLACE FUNCTION public.delete_broadcast_notification(
    p_notification_id UUID
)
RETURNS BOOLEAN
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_admin_id UUID;
    v_rows_deleted INT;
BEGIN
    -- Verify caller is a verified MediGuard administrator
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only administrators can delete broadcast notifications.';
    END IF;

    v_admin_id := auth.uid();

    -- Delete from broadcast_notifications (notification_reads cascades automatically via FK)
    DELETE FROM public.broadcast_notifications
    WHERE id = p_notification_id;

    GET DIAGNOSTICS v_rows_deleted = ROW_COUNT;

    -- Audit trail logging
    BEGIN
        INSERT INTO public.admin_audit_logs (
            admin_id, action, target_user_id, details
        ) VALUES (
            v_admin_id,
            'DELETE_BROADCAST_NOTIFICATION',
            NULL,
            jsonb_build_object(
                'notification_id', p_notification_id,
                'deleted_at', NOW()
            )
        );
    EXCEPTION WHEN OTHERS THEN
        -- Graceful fallback if audit table schema differs
    END;

    RETURN v_rows_deleted > 0;
END;
$$ LANGUAGE plpgsql;

GRANT EXECUTE ON FUNCTION public.delete_broadcast_notification(UUID) TO authenticated;

-- 2. Dual layer: grant DELETE permission & RLS policy for direct PostgREST delete by admins
GRANT DELETE ON public.broadcast_notifications TO authenticated;

DROP POLICY IF EXISTS "Admins can delete broadcast notifications" ON public.broadcast_notifications;
CREATE POLICY "Admins can delete broadcast notifications" ON public.broadcast_notifications
    FOR DELETE TO authenticated
    USING (public.is_mediguard_admin());

-- 3. Also grant UPDATE for soft-delete fallback (setting status = 'DELETED')
GRANT UPDATE (status) ON public.broadcast_notifications TO authenticated;

DROP POLICY IF EXISTS "Admins can update broadcast notifications" ON public.broadcast_notifications;
CREATE POLICY "Admins can update broadcast notifications" ON public.broadcast_notifications
    FOR UPDATE TO authenticated
    USING (public.is_mediguard_admin())
    WITH CHECK (public.is_mediguard_admin());
