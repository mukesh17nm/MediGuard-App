-- ==============================================================================
-- MediGuard Migration 23: Add Expiry Timestamp to Broadcast Notifications
-- Enables scheduled notifications and automated expiry / dismissal
-- ==============================================================================

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = 'public'
          AND table_name = 'broadcast_notifications'
          AND column_name = 'expires_at'
    ) THEN
        ALTER TABLE public.broadcast_notifications
        ADD COLUMN expires_at TIMESTAMP WITH TIME ZONE NULL;

        COMMENT ON COLUMN public.broadcast_notifications.expires_at IS
        'Optional expiration timestamp after which the broadcast notification is expired and should be cancelled from user notification trays.';
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS idx_broadcast_notifications_expires_at
ON public.broadcast_notifications(expires_at);
