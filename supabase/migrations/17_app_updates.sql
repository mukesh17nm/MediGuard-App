-- ==============================================================================
-- Migration 17: In-App Updates Table & Policies
-- Allows administrators to publish application updates and clients to query for updates.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS public.app_updates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    version_code INT NOT NULL,
    version_name TEXT NOT NULL,
    title TEXT NOT NULL DEFAULT 'App Update Available',
    release_notes TEXT NOT NULL,
    apk_url TEXT,
    is_mandatory BOOLEAN NOT NULL DEFAULT FALSE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Index on version_code and active status
CREATE INDEX IF NOT EXISTS idx_app_updates_active ON public.app_updates (is_active, version_code DESC);

-- Enable RLS
ALTER TABLE public.app_updates ENABLE ROW LEVEL SECURITY;

-- Allow all authenticated and anonymous users to view active app updates
DROP POLICY IF EXISTS "Allow public read active app updates" ON public.app_updates;
CREATE POLICY "Allow public read active app updates"
    ON public.app_updates
    FOR SELECT
    TO authenticated, anon
    USING (is_active = true);

-- Allow administrators full CRUD privileges on app updates
DROP POLICY IF EXISTS "Allow admin manage app updates" ON public.app_updates;
CREATE POLICY "Allow admin manage app updates"
    ON public.app_updates
    FOR ALL
    TO authenticated
    USING (public.is_mediguard_admin())
    WITH CHECK (public.is_mediguard_admin());

-- Pre-seed current release entry (v1.2.0, version_code 2)
INSERT INTO public.app_updates (
    version_code,
    version_name,
    title,
    release_notes,
    apk_url,
    is_mandatory,
    is_active
) VALUES (
    2,
    '1.2.0',
    'MediGuard v1.2.0 Update',
    '• Fixed: Target audience selection in Admin broadcast screen\n• Added: Direct recipient patient name in notification manager\n• Added: Red unread badge on home screen bell icon\n• Fixed: Smooth scrolling in AI chat without jumping\n• Enhanced: High-priority broadcast alerts across all phones',
    'https://lpjlysjhxmdpminrxumh.supabase.co/storage/v1/object/public/mediaguard-datasets/releases/MediGuard_v1.2.0.apk',
    false,
    true
) ON CONFLICT DO NOTHING;
