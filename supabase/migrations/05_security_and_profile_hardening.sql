-- 05_security_and_profile_hardening.sql
-- Description: Idempotent migration to harden PostgreSQL security, add message timestamp support,
-- protect profile roles from self-promotion, and enforce strict ownership checks.

-- 1. MESSAGES TABLE ENHANCEMENTS
CREATE TABLE IF NOT EXISTS public.messages (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    content TEXT NOT NULL,
    is_from_user BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

ALTER TABLE public.messages ADD COLUMN IF NOT EXISTS "timestamp" BIGINT;

-- Ensure RLS is active on messages
ALTER TABLE public.messages ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "Users can read own messages" ON public.messages;
CREATE POLICY "Users can read own messages" ON public.messages
    FOR SELECT TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can insert own messages" ON public.messages;
CREATE POLICY "Users can insert own messages" ON public.messages
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update own messages" ON public.messages;
CREATE POLICY "Users can update own messages" ON public.messages
    FOR UPDATE TO authenticated
    USING (auth.uid() = user_id)
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete own messages" ON public.messages;
CREATE POLICY "Users can delete own messages" ON public.messages
    FOR DELETE TO authenticated
    USING (auth.uid() = user_id);

CREATE INDEX IF NOT EXISTS idx_messages_user_timestamp ON public.messages(user_id, "timestamp");

-- 2. PROFILE ROLE ENHANCEMENT & ANTI-ESCALATION TRIGGER
ALTER TABLE public.profiles ADD COLUMN IF NOT EXISTS role TEXT NOT NULL DEFAULT 'USER';

-- Trigger function to prevent regular authenticated users from self-promoting to ADMIN
CREATE OR REPLACE FUNCTION public.prevent_profile_role_escalation()
RETURNS TRIGGER 
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
    -- On INSERT: Ensure role cannot be initialized to anything other than 'USER'
    IF TG_OP = 'INSERT' THEN
        IF NEW.role IS NOT NULL AND NEW.role <> 'USER' THEN
            RAISE EXCEPTION 'Unauthorized: Users cannot self-assign elevated roles.';
        END IF;
    END IF;

    -- On UPDATE: Prevent altering primary key id and prevent role alteration
    IF TG_OP = 'UPDATE' THEN
        IF NEW.id IS DISTINCT FROM OLD.id THEN
            RAISE EXCEPTION 'Cannot modify user profile primary key ID.';
        END IF;

        IF NEW.role IS DISTINCT FROM OLD.role THEN
            RAISE EXCEPTION 'Unauthorized: Users cannot change their assigned role.';
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

REVOKE EXECUTE ON FUNCTION public.prevent_profile_role_escalation() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.prevent_profile_role_escalation() FROM anon;
REVOKE EXECUTE ON FUNCTION public.prevent_profile_role_escalation() FROM authenticated;

DROP TRIGGER IF EXISTS trg_prevent_role_escalation ON public.profiles;
CREATE TRIGGER trg_prevent_role_escalation
    BEFORE INSERT OR UPDATE ON public.profiles
    FOR EACH ROW
    EXECUTE FUNCTION public.prevent_profile_role_escalation();

-- 3. HARDEN PROFILES RLS
DROP POLICY IF EXISTS "Users can update own profile" ON public.profiles;
CREATE POLICY "Users can update own profile" ON public.profiles
    FOR UPDATE TO authenticated
    USING (auth.uid() = id)
    WITH CHECK (auth.uid() = id);

DROP POLICY IF EXISTS "Users can read own profile" ON public.profiles;
CREATE POLICY "Users can read own profile" ON public.profiles
    FOR SELECT TO authenticated
    USING (auth.uid() = id);

DROP POLICY IF EXISTS "Users can insert own profile" ON public.profiles;
CREATE POLICY "Users can insert own profile" ON public.profiles
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = id AND (role IS NULL OR role = 'USER'));

-- 4. VERIFY TABLE GRANTS
GRANT SELECT, INSERT, UPDATE, DELETE ON public.profiles TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.medicines TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.medicine_schedules TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.dose_history TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.documents TO authenticated;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.messages TO authenticated;

REVOKE ALL ON public.profiles FROM anon;
REVOKE ALL ON public.medicines FROM anon;
REVOKE ALL ON public.medicine_schedules FROM anon;
REVOKE ALL ON public.dose_history FROM anon;
REVOKE ALL ON public.documents FROM anon;
REVOKE ALL ON public.messages FROM anon;
