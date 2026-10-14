-- 03_harden_live_rls.sql
-- Description: Idempotent migration to enforce explicit 'authenticated' role restrictions,
-- harden UPDATE policies with WITH CHECK clauses, and strictly preserve existing linked-record ownership validation.

-- 1. STORAGE OBJECT POLICIES (Prescriptions Bucket)
DROP POLICY IF EXISTS "Users can upload their own prescriptions" ON storage.objects;
DROP POLICY IF EXISTS "Users can view their own prescriptions" ON storage.objects;
DROP POLICY IF EXISTS "Users can update their own prescriptions" ON storage.objects;
DROP POLICY IF EXISTS "Users can delete their own prescriptions" ON storage.objects;

CREATE POLICY "Users can upload their own prescriptions" ON storage.objects
    FOR INSERT TO authenticated
    WITH CHECK (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

CREATE POLICY "Users can view their own prescriptions" ON storage.objects
    FOR SELECT TO authenticated
    USING (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

CREATE POLICY "Users can update their own prescriptions" ON storage.objects
    FOR UPDATE TO authenticated
    USING (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    )
    WITH CHECK (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

CREATE POLICY "Users can delete their own prescriptions" ON storage.objects
    FOR DELETE TO authenticated
    USING (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

-- 2. PROFILES TABLE
DROP POLICY IF EXISTS "Users can read own profile" ON profiles;
DROP POLICY IF EXISTS "Users can update own profile" ON profiles;
DROP POLICY IF EXISTS "Users can insert own profile" ON profiles;

CREATE POLICY "Users can read own profile" ON profiles
    FOR SELECT TO authenticated
    USING (auth.uid() = id);

CREATE POLICY "Users can update own profile" ON profiles
    FOR UPDATE TO authenticated
    USING (auth.uid() = id)
    WITH CHECK (auth.uid() = id);

CREATE POLICY "Users can insert own profile" ON profiles
    FOR INSERT TO authenticated
    WITH CHECK (auth.uid() = id);

-- 3. MEDICINES TABLE
DROP POLICY IF EXISTS "Users can read own medicines" ON medicines;
DROP POLICY IF EXISTS "Users can insert own medicines" ON medicines;
DROP POLICY IF EXISTS "Users can update own medicines" ON medicines;
DROP POLICY IF EXISTS "Users can delete own medicines" ON medicines;

CREATE POLICY "Users can read own medicines" ON medicines 
    FOR SELECT TO authenticated 
    USING (auth.uid() = user_id);
    
CREATE POLICY "Users can insert own medicines" ON medicines 
    FOR INSERT TO authenticated 
    WITH CHECK (auth.uid() = user_id);
    
CREATE POLICY "Users can update own medicines" ON medicines 
    FOR UPDATE TO authenticated 
    USING (auth.uid() = user_id) 
    WITH CHECK (auth.uid() = user_id);
    
CREATE POLICY "Users can delete own medicines" ON medicines 
    FOR DELETE TO authenticated 
    USING (auth.uid() = user_id);

-- 4. SCHEDULES TABLE
DROP POLICY IF EXISTS "Users can read own schedules" ON medicine_schedules;
DROP POLICY IF EXISTS "Users can insert own schedules" ON medicine_schedules;
DROP POLICY IF EXISTS "Users can update own schedules" ON medicine_schedules;
DROP POLICY IF EXISTS "Users can delete own schedules" ON medicine_schedules;

CREATE POLICY "Users can read own schedules" ON medicine_schedules 
    FOR SELECT TO authenticated 
    USING (auth.uid() = user_id);

CREATE POLICY "Users can insert own schedules" ON medicine_schedules 
    FOR INSERT TO authenticated 
    WITH CHECK (
        auth.uid() = user_id AND 
        EXISTS (
            SELECT 1 FROM medicines m 
            WHERE m.id = medicine_schedules.medicine_id 
              AND m.user_id = auth.uid()
        )
    );

CREATE POLICY "Users can update own schedules" ON medicine_schedules 
    FOR UPDATE TO authenticated 
    USING (
        auth.uid() = user_id AND 
        EXISTS (
            SELECT 1 FROM medicines m 
            WHERE m.id = medicine_schedules.medicine_id 
              AND m.user_id = auth.uid()
        )
    )
    WITH CHECK (
        auth.uid() = user_id AND 
        EXISTS (
            SELECT 1 FROM medicines m 
            WHERE m.id = medicine_schedules.medicine_id 
              AND m.user_id = auth.uid()
        )
    );

CREATE POLICY "Users can delete own schedules" ON medicine_schedules 
    FOR DELETE TO authenticated 
    USING (auth.uid() = user_id);

-- 5. DOSE HISTORY TABLE
DROP POLICY IF EXISTS "Users can read own dose history" ON dose_history;
DROP POLICY IF EXISTS "Users can insert own dose history" ON dose_history;
DROP POLICY IF EXISTS "Users can update own dose history" ON dose_history;
DROP POLICY IF EXISTS "Users can delete own dose history" ON dose_history;

CREATE POLICY "Users can read own dose history" ON dose_history 
    FOR SELECT TO authenticated 
    USING (auth.uid() = user_id);

CREATE POLICY "Users can insert own dose history" ON dose_history 
    FOR INSERT TO authenticated 
    WITH CHECK (
        auth.uid() = user_id AND 
        EXISTS (
            SELECT 1 FROM medicines m 
            WHERE m.id = dose_history.medicine_id 
              AND m.user_id = auth.uid()
        ) AND 
        (
            dose_history.schedule_id IS NULL OR 
            EXISTS (
                SELECT 1 FROM medicine_schedules s 
                WHERE s.id = dose_history.schedule_id 
                  AND s.user_id = auth.uid() 
                  AND s.medicine_id = dose_history.medicine_id
            )
        )
    );

CREATE POLICY "Users can update own dose history" ON dose_history 
    FOR UPDATE TO authenticated 
    USING (
        auth.uid() = user_id AND 
        EXISTS (
            SELECT 1 FROM medicines m 
            WHERE m.id = dose_history.medicine_id 
              AND m.user_id = auth.uid()
        ) AND 
        (
            dose_history.schedule_id IS NULL OR 
            EXISTS (
                SELECT 1 FROM medicine_schedules s 
                WHERE s.id = dose_history.schedule_id 
                  AND s.user_id = auth.uid() 
                  AND s.medicine_id = dose_history.medicine_id
            )
        )
    )
    WITH CHECK (
        auth.uid() = user_id AND 
        EXISTS (
            SELECT 1 FROM medicines m 
            WHERE m.id = dose_history.medicine_id 
              AND m.user_id = auth.uid()
        ) AND 
        (
            dose_history.schedule_id IS NULL OR 
            EXISTS (
                SELECT 1 FROM medicine_schedules s 
                WHERE s.id = dose_history.schedule_id 
                  AND s.user_id = auth.uid() 
                  AND s.medicine_id = dose_history.medicine_id
            )
        )
    );

CREATE POLICY "Users can delete own dose history" ON dose_history 
    FOR DELETE TO authenticated 
    USING (auth.uid() = user_id);

-- 6. DOCUMENTS TABLE
DROP POLICY IF EXISTS "Users can read own documents" ON documents;
DROP POLICY IF EXISTS "Users can insert own documents" ON documents;
DROP POLICY IF EXISTS "Users can update own documents" ON documents;
DROP POLICY IF EXISTS "Users can delete own documents" ON documents;

CREATE POLICY "Users can read own documents" ON documents 
    FOR SELECT TO authenticated 
    USING (auth.uid() = user_id);

CREATE POLICY "Users can insert own documents" ON documents 
    FOR INSERT TO authenticated 
    WITH CHECK (
        auth.uid() = user_id AND 
        (
            documents.medicine_id IS NULL OR 
            EXISTS (
                SELECT 1 FROM medicines m 
                WHERE m.id = documents.medicine_id 
                  AND m.user_id = auth.uid()
            )
        )
    );

CREATE POLICY "Users can update own documents" ON documents 
    FOR UPDATE TO authenticated 
    USING (
        auth.uid() = user_id AND 
        (
            documents.medicine_id IS NULL OR 
            EXISTS (
                SELECT 1 FROM medicines m 
                WHERE m.id = documents.medicine_id 
                  AND m.user_id = auth.uid()
            )
        )
    )
    WITH CHECK (
        auth.uid() = user_id AND 
        (
            documents.medicine_id IS NULL OR 
            EXISTS (
                SELECT 1 FROM medicines m 
                WHERE m.id = documents.medicine_id 
                  AND m.user_id = auth.uid()
            )
        )
    );

CREATE POLICY "Users can delete own documents" ON documents 
    FOR DELETE TO authenticated 
    USING (auth.uid() = user_id);

-- 7. HARDEN PROFILE TRIGGER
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
