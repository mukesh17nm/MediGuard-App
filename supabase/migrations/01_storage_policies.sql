-- 01_storage_policies.sql

-- 1. Create the bucket (Requires Supabase Storage SQL APIs)
INSERT INTO storage.buckets (id, name, public) 
VALUES ('prescriptions', 'prescriptions', false)
ON CONFLICT (id) DO NOTHING;

-- 2. Define RLS on storage.objects

-- Allow users to insert their own objects
CREATE POLICY "Users can upload their own prescriptions" ON storage.objects
    FOR INSERT WITH CHECK (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

-- Allow users to read their own objects
CREATE POLICY "Users can view their own prescriptions" ON storage.objects
    FOR SELECT USING (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

-- Allow users to update their own objects
CREATE POLICY "Users can update their own prescriptions" ON storage.objects
    FOR UPDATE USING (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

-- Allow users to delete their own objects
CREATE POLICY "Users can delete their own prescriptions" ON storage.objects
    FOR DELETE USING (
        bucket_id = 'prescriptions' AND 
        auth.uid()::text = (storage.foldername(name))[1]
    );

-------------------------------------------------------------------------------
-- 3. DOCUMENTS METADATA TABLE (to sync Room DocumentEntity)
-------------------------------------------------------------------------------
CREATE TABLE documents (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    medicine_id UUID REFERENCES medicines(id) ON DELETE SET NULL,
    file_name TEXT NOT NULL,
    mime_type TEXT,
    object_path TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    deleted_at TIMESTAMP WITH TIME ZONE
);

ALTER TABLE documents ENABLE ROW LEVEL SECURITY;

CREATE POLICY "Users can read own documents" ON documents
    FOR SELECT USING (auth.uid() = user_id);

CREATE POLICY "Users can insert own documents" ON documents
    FOR INSERT WITH CHECK (auth.uid() = user_id);

CREATE POLICY "Users can update own documents" ON documents
    FOR UPDATE USING (auth.uid() = user_id);

CREATE POLICY "Users can delete own documents" ON documents
    FOR DELETE USING (auth.uid() = user_id);
