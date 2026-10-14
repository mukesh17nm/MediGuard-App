-- Initial Schema for MediGuard
-- Ensure UUID extension
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-------------------------------------------------------------------------------
-- 1. PROFILES TABLE
-------------------------------------------------------------------------------
CREATE TABLE profiles (
    id UUID PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
    display_name TEXT,
    email TEXT,
    preferred_language TEXT DEFAULT 'English',
    blood_group TEXT,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

-- Enable RLS
ALTER TABLE profiles ENABLE ROW LEVEL SECURITY;

CREATE POLICY "Users can read own profile" ON profiles
    FOR SELECT USING (auth.uid() = id);

CREATE POLICY "Users can update own profile" ON profiles
    FOR UPDATE USING (auth.uid() = id);

CREATE POLICY "Users can insert own profile" ON profiles
    FOR INSERT WITH CHECK (auth.uid() = id);

-------------------------------------------------------------------------------
-- 2. MEDICINES TABLE
-------------------------------------------------------------------------------
CREATE TABLE medicines (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    name TEXT NOT NULL,
    strength TEXT,
    dose TEXT,
    unit TEXT,
    frequency TEXT,
    start_date BIGINT NOT NULL,
    end_date BIGINT,
    instructions TEXT,
    notes TEXT,
    reminders_enabled BOOLEAN DEFAULT true,
    status TEXT DEFAULT 'Active',
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    deleted_at TIMESTAMP WITH TIME ZONE
);

-- Enable RLS
ALTER TABLE medicines ENABLE ROW LEVEL SECURITY;

CREATE POLICY "Users can read own medicines" ON medicines
    FOR SELECT USING (auth.uid() = user_id);

CREATE POLICY "Users can insert own medicines" ON medicines
    FOR INSERT WITH CHECK (auth.uid() = user_id);

CREATE POLICY "Users can update own medicines" ON medicines
    FOR UPDATE USING (auth.uid() = user_id);

CREATE POLICY "Users can delete own medicines" ON medicines
    FOR DELETE USING (auth.uid() = user_id);

-------------------------------------------------------------------------------
-- 3. SCHEDULES TABLE
-------------------------------------------------------------------------------
CREATE TABLE medicine_schedules (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    medicine_id UUID NOT NULL REFERENCES medicines(id) ON DELETE CASCADE,
    time_of_day TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    deleted_at TIMESTAMP WITH TIME ZONE
);

ALTER TABLE medicine_schedules ENABLE ROW LEVEL SECURITY;
CREATE POLICY "Users can read own schedules" ON medicine_schedules
    FOR SELECT USING (auth.uid() = user_id);
CREATE POLICY "Users can insert own schedules" ON medicine_schedules
    FOR INSERT WITH CHECK (auth.uid() = user_id);
CREATE POLICY "Users can update own schedules" ON medicine_schedules
    FOR UPDATE USING (auth.uid() = user_id);
CREATE POLICY "Users can delete own schedules" ON medicine_schedules
    FOR DELETE USING (auth.uid() = user_id);

-------------------------------------------------------------------------------
-- 4. DOSE HISTORY TABLE
-------------------------------------------------------------------------------
CREATE TABLE dose_history (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
    medicine_id UUID NOT NULL REFERENCES medicines(id) ON DELETE CASCADE,
    schedule_id UUID REFERENCES medicine_schedules(id) ON DELETE CASCADE,
    scheduled_time_ms BIGINT NOT NULL,
    actual_action_time_ms BIGINT,
    status TEXT NOT NULL, -- Taken, Missed, Skipped, Snoozed
    created_at TIMESTAMP WITH TIME ZONE DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE DEFAULT NOW()
);

ALTER TABLE dose_history ENABLE ROW LEVEL SECURITY;
CREATE POLICY "Users can read own dose history" ON dose_history
    FOR SELECT USING (auth.uid() = user_id);
CREATE POLICY "Users can insert own dose history" ON dose_history
    FOR INSERT WITH CHECK (auth.uid() = user_id);
CREATE POLICY "Users can update own dose history" ON dose_history
    FOR UPDATE USING (auth.uid() = user_id);
CREATE POLICY "Users can delete own dose history" ON dose_history
    FOR DELETE USING (auth.uid() = user_id);

-------------------------------------------------------------------------------
-- FUNCTION: Handle new user profile
-------------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.handle_new_user() 
RETURNS TRIGGER AS $$
BEGIN
  INSERT INTO public.profiles (id, email)
  VALUES (new.id, new.email);
  RETURN new;
END;
$$ LANGUAGE plpgsql SECURITY DEFINER;

CREATE TRIGGER on_auth_user_created
  AFTER INSERT ON auth.users
  FOR EACH ROW EXECUTE PROCEDURE public.handle_new_user();
