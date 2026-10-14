-- ==============================================================================
-- Migration: 09_user_activity_and_admin_storage.sql
-- Description:
--   1. Storage Policy: Grants verified administrators (via public.is_mediguard_admin())
--      read access to user avatars and prescriptions in the 'prescriptions' bucket for
--      the Admin User Details inspection screen, while keeping patient access strictly isolated.
--   2. User Activity Logs: Creates public.user_activity_logs table to record full lifecycle
--      events (login, logout, medicine added/edited/deleted, reminder changed, dose taken/skipped,
--      prescription uploaded, profile updated) with user UUID, timestamp, and RLS policies.
-- Safe & Idempotent: Can be executed multiple times without error or data loss.
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. STORAGE OBJECT POLICY: ALLOW ADMINS TO READ USER AVATARS & PRESCRIPTIONS
-- ------------------------------------------------------------------------------
DROP POLICY IF EXISTS "Users can view their own prescriptions" ON storage.objects;
CREATE POLICY "Users can view their own prescriptions" ON storage.objects
    FOR SELECT TO authenticated
    USING (
        bucket_id = 'prescriptions' AND 
        (auth.uid()::text = (storage.foldername(name))[1] OR public.is_mediguard_admin())
    );

-- ------------------------------------------------------------------------------
-- 2. PUBLIC.USER_ACTIVITY_LOGS TABLE & RLS POLICIES
-- ------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.user_activity_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    event_type TEXT NOT NULL,
    title TEXT NOT NULL,
    details TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Ensure non-destructive column alignment on pre-existing table
ALTER TABLE IF EXISTS public.user_activity_logs ADD COLUMN IF NOT EXISTS event_type TEXT;
ALTER TABLE IF EXISTS public.user_activity_logs ADD COLUMN IF NOT EXISTS title TEXT;
ALTER TABLE IF EXISTS public.user_activity_logs ADD COLUMN IF NOT EXISTS details TEXT;
ALTER TABLE IF EXISTS public.user_activity_logs ADD COLUMN IF NOT EXISTS created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW();

ALTER TABLE public.user_activity_logs ENABLE ROW LEVEL SECURITY;

-- Least privilege grants
REVOKE ALL ON TABLE public.user_activity_logs FROM PUBLIC;
REVOKE ALL ON TABLE public.user_activity_logs FROM anon;
GRANT SELECT, INSERT ON TABLE public.user_activity_logs TO authenticated;
GRANT ALL ON TABLE public.user_activity_logs TO service_role;

-- RLS Policy: Authenticated users can insert their own activity logs
DROP POLICY IF EXISTS "Users can insert own activity logs" ON public.user_activity_logs;
CREATE POLICY "Users can insert own activity logs" ON public.user_activity_logs
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id);

-- RLS Policy: Authenticated users can view their own logs; Admins can view all users' logs
DROP POLICY IF EXISTS "Users read own activity or admin reads all" ON public.user_activity_logs;
CREATE POLICY "Users read own activity or admin reads all" ON public.user_activity_logs
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

-- Immutable audit trail: Authenticated users cannot update or delete logs
REVOKE UPDATE, DELETE ON TABLE public.user_activity_logs FROM authenticated;

-- Indexes for performant chronological and user-specific queries
CREATE INDEX IF NOT EXISTS idx_user_activity_user_id ON public.user_activity_logs(user_id);
CREATE INDEX IF NOT EXISTS idx_user_activity_created_at ON public.user_activity_logs(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_user_activity_user_created ON public.user_activity_logs(user_id, created_at DESC);
