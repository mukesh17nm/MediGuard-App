-- ==============================================================================
-- Migration 19: Centralized Production APK Update System & Storage Hardening
-- Allows authorized administrators to publish verified APK releases to Supabase
-- Storage (mediaguard-datasets/releases/) and guarantees that all users receive
-- the same singular active release.
-- ==============================================================================

-- 1. Ensure public.app_updates columns and constraints
CREATE TABLE IF NOT EXISTS public.app_updates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    version_code INT NOT NULL,
    version_name TEXT NOT NULL,
    title TEXT NOT NULL DEFAULT 'App Update Available',
    release_notes TEXT NOT NULL,
    apk_url TEXT,
    sha256 TEXT,
    apk_size_bytes BIGINT,
    is_mandatory BOOLEAN NOT NULL DEFAULT FALSE,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE IF EXISTS public.app_updates ADD COLUMN IF NOT EXISTS sha256 TEXT;
ALTER TABLE IF EXISTS public.app_updates ADD COLUMN IF NOT EXISTS apk_size_bytes BIGINT;

CREATE INDEX IF NOT EXISTS idx_app_updates_active ON public.app_updates (is_active, version_code DESC);

-- Enable RLS
ALTER TABLE public.app_updates ENABLE ROW LEVEL SECURITY;

-- Allow public read of active app updates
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

-- 2. Trigger: Guarantee exactly ONE release is active as latest
CREATE OR REPLACE FUNCTION public.trg_ensure_single_active_app_update()
RETURNS TRIGGER
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    IF NEW.is_active = TRUE THEN
        UPDATE public.app_updates
        SET is_active = FALSE
        WHERE id IS DISTINCT FROM NEW.id AND is_active = TRUE;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_app_updates_single_active ON public.app_updates;
CREATE TRIGGER trg_app_updates_single_active
    BEFORE INSERT OR UPDATE OF is_active ON public.app_updates
    FOR EACH ROW
    EXECUTE FUNCTION public.trg_ensure_single_active_app_update();

-- 3. Storage Bucket Configuration for mediaguard-datasets/releases/
-- Ensure bucket exists and allows APK mime type
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
    'mediaguard-datasets',
    'mediaguard-datasets',
    false,
    524288000, -- 500 MB limit
    ARRAY[
        'application/json',
        'application/zip',
        'application/octet-stream',
        'application/vnd.android.package-archive',
        'text/plain',
        'text/csv',
        'text/markdown'
    ]::text[]
)
ON CONFLICT (id) DO UPDATE SET
    allowed_mime_types = ARRAY[
        'application/json',
        'application/zip',
        'application/octet-stream',
        'application/vnd.android.package-archive',
        'text/plain',
        'text/csv',
        'text/markdown'
    ]::text[];

-- Allow all authenticated and anonymous users to download released APKs from releases/
DROP POLICY IF EXISTS "Allow read releases in mediaguard-datasets" ON storage.objects;
CREATE POLICY "Allow read releases in mediaguard-datasets"
ON storage.objects FOR SELECT
TO authenticated, anon
USING (
    bucket_id = 'mediaguard-datasets' AND
    (storage.foldername(name))[1] = 'releases'
);

-- Allow only administrators to upload or replace release APKs in releases/
DROP POLICY IF EXISTS "Admins can upload releases in mediaguard-datasets" ON storage.objects;
CREATE POLICY "Admins can upload releases in mediaguard-datasets"
ON storage.objects FOR INSERT
TO authenticated
WITH CHECK (
    bucket_id = 'mediaguard-datasets' AND
    (storage.foldername(name))[1] = 'releases' AND
    public.is_mediguard_admin()
);

DROP POLICY IF EXISTS "Admins can update releases in mediaguard-datasets" ON storage.objects;
CREATE POLICY "Admins can update releases in mediaguard-datasets"
ON storage.objects FOR UPDATE
TO authenticated
USING (
    bucket_id = 'mediaguard-datasets' AND
    (storage.foldername(name))[1] = 'releases' AND
    public.is_mediguard_admin()
);

-- 4. Secure RPC for Publishing a Release with Durable Audit Logging
CREATE OR REPLACE FUNCTION public.publish_app_update(
    p_version_code INT,
    p_version_name TEXT,
    p_title TEXT,
    p_release_notes TEXT,
    p_apk_url TEXT,
    p_sha256 TEXT,
    p_apk_size_bytes BIGINT,
    p_is_mandatory BOOLEAN DEFAULT FALSE,
    p_is_active BOOLEAN DEFAULT TRUE
)
RETURNS UUID
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_admin_id UUID;
    v_update_id UUID;
BEGIN
    v_admin_id := auth.uid();

    -- Strictly verify caller is an administrator
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only verified administrators can publish application releases.';
    END IF;

    -- Validate required release parameters
    IF p_version_code IS NULL OR p_version_code <= 0 THEN
        RAISE EXCEPTION 'Invalid version code: Must be positive integer.';
    END IF;

    IF p_version_name IS NULL OR pg_catalog.btrim(p_version_name) = '' THEN
        RAISE EXCEPTION 'Invalid version name: Cannot be blank.';
    END IF;

    IF p_apk_url IS NULL OR pg_catalog.btrim(p_apk_url) = '' THEN
        RAISE EXCEPTION 'Invalid APK URL: Cannot be blank.';
    END IF;

    -- If marked active, deactivate any existing active releases
    IF p_is_active THEN
        UPDATE public.app_updates
        SET is_active = FALSE
        WHERE is_active = TRUE;
    END IF;

    -- Insert new release record
    INSERT INTO public.app_updates (
        version_code,
        version_name,
        title,
        release_notes,
        apk_url,
        sha256,
        apk_size_bytes,
        is_mandatory,
        is_active,
        created_at
    ) VALUES (
        p_version_code,
        pg_catalog.btrim(p_version_name),
        COALESCE(NULLIF(pg_catalog.btrim(p_title), ''), 'MediGuard v' || p_version_name || ' Update'),
        COALESCE(p_release_notes, 'Performance enhancements and bug fixes.'),
        pg_catalog.btrim(p_apk_url),
        pg_catalog.btrim(p_sha256),
        p_apk_size_bytes,
        p_is_mandatory,
        p_is_active,
        pg_catalog.clock_timestamp()
    ) RETURNING id INTO v_update_id;

    -- Record immutable audit log entry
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
        'PUBLISH_APP_UPDATE',
        NULL,
        pg_catalog.jsonb_build_object(
            'update_id', v_update_id,
            'version_code', p_version_code,
            'version_name', p_version_name,
            'apk_url', p_apk_url,
            'sha256', p_sha256,
            'apk_size_bytes', p_apk_size_bytes,
            'is_mandatory', p_is_mandatory,
            'is_active', p_is_active
        ),
        pg_catalog.clock_timestamp()
    );

    RETURN v_update_id;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.publish_app_update(INT, TEXT, TEXT, TEXT, TEXT, TEXT, BIGINT, BOOLEAN, BOOLEAN) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.publish_app_update(INT, TEXT, TEXT, TEXT, TEXT, TEXT, BIGINT, BOOLEAN, BOOLEAN) FROM anon;
GRANT EXECUTE ON FUNCTION public.publish_app_update(INT, TEXT, TEXT, TEXT, TEXT, TEXT, BIGINT, BOOLEAN, BOOLEAN) TO authenticated;
