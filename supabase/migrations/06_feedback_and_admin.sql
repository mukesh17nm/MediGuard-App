-- 06_feedback_and_admin.sql
-- Description: Creates feedback submission table with RLS, adds admin query/review policies,
-- and defines safe administrative functions for user management.

-- 1. ADMIN CHECK HELPER FUNCTION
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

-- 2. FEEDBACK TABLE
CREATE TABLE IF NOT EXISTS public.feedback (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    category TEXT NOT NULL CHECK (category IN ('BUG_REPORT', 'FEATURE_REQUEST', 'USABILITY', 'GENERAL')),
    subject TEXT NOT NULL CHECK (char_length(subject) >= 3),
    message TEXT NOT NULL CHECK (char_length(message) >= 10),
    rating INT CHECK (rating IS NULL OR (rating >= 1 AND rating <= 5)),
    status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'REVIEWED', 'RESOLVED')),
    admin_notes TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

-- Enable RLS on feedback
ALTER TABLE public.feedback ENABLE ROW LEVEL SECURITY;

-- Patients can view their own feedback submissions, or Admins can view all submissions
DROP POLICY IF EXISTS "Users can read own feedback or admin reads all" ON public.feedback;
CREATE POLICY "Users can read own feedback or admin reads all" ON public.feedback
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id OR public.is_mediguard_admin());

-- Patients can submit feedback with their own user_id
DROP POLICY IF EXISTS "Users can insert own feedback" ON public.feedback;
CREATE POLICY "Users can insert own feedback" ON public.feedback
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id AND status = 'PENDING');

-- Admins can update review status and admin notes
DROP POLICY IF EXISTS "Admins can update feedback" ON public.feedback;
CREATE POLICY "Admins can update feedback" ON public.feedback
    FOR UPDATE TO authenticated
    USING (public.is_mediguard_admin())
    WITH CHECK (public.is_mediguard_admin());

CREATE INDEX IF NOT EXISTS idx_feedback_user_id ON public.feedback(user_id);
CREATE INDEX IF NOT EXISTS idx_feedback_status ON public.feedback(status);
CREATE INDEX IF NOT EXISTS idx_feedback_created_at ON public.feedback(created_at DESC);

-- 3. PROFILES ADMIN READ ACCESS
DROP POLICY IF EXISTS "Users can read own profile or admin reads all" ON public.profiles;
DROP POLICY IF EXISTS "Users can read own profile" ON public.profiles;
CREATE POLICY "Users can read own profile or admin reads all" ON public.profiles
    FOR SELECT TO authenticated
    USING (auth.uid() = id OR public.is_mediguard_admin());

-- 4. UPDATE ROLE-ESCALATION TRIGGER TO PERMIT VERIFIED ADMIN ASSIGNMENTS
CREATE OR REPLACE FUNCTION public.prevent_profile_role_escalation()
RETURNS TRIGGER 
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    -- On INSERT: Ensure role cannot be initialized to anything other than 'USER' unless admin
    IF TG_OP = 'INSERT' THEN
        IF NEW.role IS NOT NULL AND NEW.role <> 'USER' AND NOT public.is_mediguard_admin() THEN
            RAISE EXCEPTION 'Unauthorized: Users cannot self-assign elevated roles.';
        END IF;
    END IF;

    -- On UPDATE: Prevent altering primary key id and prevent non-admin role alteration
    IF TG_OP = 'UPDATE' THEN
        IF NEW.id IS DISTINCT FROM OLD.id THEN
            RAISE EXCEPTION 'Cannot modify user profile primary key ID.';
        END IF;

        IF NEW.role IS DISTINCT FROM OLD.role AND NOT public.is_mediguard_admin() THEN
            RAISE EXCEPTION 'Unauthorized: Users cannot change their assigned role.';
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- 5. ADMINISTRATIVE ROLE & SUSPENSION RPC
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
    -- Verify caller is an active administrator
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
