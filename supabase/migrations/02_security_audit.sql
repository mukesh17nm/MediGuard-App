-- 02_security_audit.sql
-- Description: Hardens RLS policies by restricting them to the authenticated role.
-- Preserves existing user ID checks.

-- 1. Profiles Table Policies
DROP POLICY IF EXISTS "Users can read own profile" ON profiles;
CREATE POLICY "Users can read own profile" ON profiles
    AS PERMISSIVE FOR SELECT
    TO authenticated
    USING (auth.uid() = id);

DROP POLICY IF EXISTS "Users can update own profile" ON profiles;
CREATE POLICY "Users can update own profile" ON profiles
    AS PERMISSIVE FOR UPDATE
    TO authenticated
    USING (auth.uid() = id);

DROP POLICY IF EXISTS "Users can insert own profile" ON profiles;
CREATE POLICY "Users can insert own profile" ON profiles
    AS PERMISSIVE FOR INSERT
    TO authenticated
    WITH CHECK (auth.uid() = id);

-- 2. Medicines Table Policies
DROP POLICY IF EXISTS "Users can read own medicines" ON medicines;
CREATE POLICY "Users can read own medicines" ON medicines
    AS PERMISSIVE FOR SELECT
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can insert own medicines" ON medicines;
CREATE POLICY "Users can insert own medicines" ON medicines
    AS PERMISSIVE FOR INSERT
    TO authenticated
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update own medicines" ON medicines;
CREATE POLICY "Users can update own medicines" ON medicines
    AS PERMISSIVE FOR UPDATE
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete own medicines" ON medicines;
CREATE POLICY "Users can delete own medicines" ON medicines
    AS PERMISSIVE FOR DELETE
    TO authenticated
    USING (auth.uid() = user_id);

-- 3. Schedules Table Policies
DROP POLICY IF EXISTS "Users can read own schedules" ON medicine_schedules;
CREATE POLICY "Users can read own schedules" ON medicine_schedules
    AS PERMISSIVE FOR SELECT
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can insert own schedules" ON medicine_schedules;
CREATE POLICY "Users can insert own schedules" ON medicine_schedules
    AS PERMISSIVE FOR INSERT
    TO authenticated
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update own schedules" ON medicine_schedules;
CREATE POLICY "Users can update own schedules" ON medicine_schedules
    AS PERMISSIVE FOR UPDATE
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete own schedules" ON medicine_schedules;
CREATE POLICY "Users can delete own schedules" ON medicine_schedules
    AS PERMISSIVE FOR DELETE
    TO authenticated
    USING (auth.uid() = user_id);

-- 4. Dose History Table Policies
DROP POLICY IF EXISTS "Users can read own dose history" ON dose_history;
CREATE POLICY "Users can read own dose history" ON dose_history
    AS PERMISSIVE FOR SELECT
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can insert own dose history" ON dose_history;
CREATE POLICY "Users can insert own dose history" ON dose_history
    AS PERMISSIVE FOR INSERT
    TO authenticated
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update own dose history" ON dose_history;
CREATE POLICY "Users can update own dose history" ON dose_history
    AS PERMISSIVE FOR UPDATE
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete own dose history" ON dose_history;
CREATE POLICY "Users can delete own dose history" ON dose_history
    AS PERMISSIVE FOR DELETE
    TO authenticated
    USING (auth.uid() = user_id);

-- 5. Documents Table Policies
DROP POLICY IF EXISTS "Users can read own documents" ON documents;
CREATE POLICY "Users can read own documents" ON documents
    AS PERMISSIVE FOR SELECT
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can insert own documents" ON documents;
CREATE POLICY "Users can insert own documents" ON documents
    AS PERMISSIVE FOR INSERT
    TO authenticated
    WITH CHECK (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can update own documents" ON documents;
CREATE POLICY "Users can update own documents" ON documents
    AS PERMISSIVE FOR UPDATE
    TO authenticated
    USING (auth.uid() = user_id);

DROP POLICY IF EXISTS "Users can delete own documents" ON documents;
CREATE POLICY "Users can delete own documents" ON documents
    AS PERMISSIVE FOR DELETE
    TO authenticated
    USING (auth.uid() = user_id);

-- 6. Harden Profile Trigger
REVOKE EXECUTE ON FUNCTION public.handle_new_user() FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION public.handle_new_user() FROM anon;
REVOKE EXECUTE ON FUNCTION public.handle_new_user() FROM authenticated;

CREATE OR REPLACE FUNCTION public.handle_new_user() 
RETURNS TRIGGER 
SECURITY DEFINER
SET search_path = ''
AS $$
BEGIN
  INSERT INTO public.profiles (id, email)
  VALUES (new.id, new.email);
  RETURN new;
END;
$$ LANGUAGE plpgsql;
