-- ==============================================================================
-- Migration 16: Admin Delete User Account RPC & Cascading Deletion Safety
-- Allows authorized MediGuard administrators to permanently delete a user account
-- and its associated records while preventing self-deletion and logging an audit entry.
-- ==============================================================================

CREATE OR REPLACE FUNCTION public.admin_delete_user_account(
    p_target_user_id UUID,
    p_audit_reason TEXT DEFAULT 'Deleted by administrator'
)
RETURNS BOOLEAN
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_admin_id UUID;
    v_user_email TEXT;
    v_user_role TEXT;
    v_user_exists_in_auth BOOLEAN := FALSE;
    v_user_exists_in_profiles BOOLEAN := FALSE;
    v_rows_deleted INT := 0;
    v_profile_rows_deleted INT := 0;
BEGIN
    -- 1. Strict authorization: Caller must be an active, verified MediGuard administrator
    IF NOT public.is_mediguard_admin() THEN
        RAISE EXCEPTION 'Access Denied: Only administrators can delete user accounts.';
    END IF;

    -- 2. Validate input parameter
    IF p_target_user_id IS NULL THEN
        RAISE EXCEPTION 'Invalid user ID: Target identifier cannot be NULL.';
    END IF;

    v_admin_id := auth.uid();

    -- 3. Self-deletion prevention: An administrator cannot delete their own account
    IF p_target_user_id = v_admin_id THEN
        RAISE EXCEPTION 'Operation Restricted: You cannot delete your own administrative account.';
    END IF;

    -- 4. Target metadata & existence lookup (retrieved independently)
    -- Check if target user exists in auth.users
    SELECT EXISTS (
        SELECT 1 FROM auth.users WHERE id = p_target_user_id
    ) INTO v_user_exists_in_auth;

    -- Inspect public.profiles for role and email
    SELECT email, role INTO v_user_email, v_user_role
    FROM public.profiles
    WHERE id = p_target_user_id;

    IF FOUND THEN
        v_user_exists_in_profiles := TRUE;
    END IF;

    -- If target user does not exist in either auth.users or public.profiles, return FALSE safely
    IF NOT v_user_exists_in_auth AND NOT v_user_exists_in_profiles THEN
        RETURN FALSE;
    END IF;

    -- If email was null in profiles, query auth.users without touching v_user_role
    IF v_user_email IS NULL AND v_user_exists_in_auth THEN
        SELECT email INTO v_user_email
        FROM auth.users
        WHERE id = p_target_user_id;
    END IF;

    -- 5. Inter-administrator protection:
    -- Verify role independently; a null email never defaults or overwrites an ADMIN role
    IF pg_catalog.upper(COALESCE(v_user_role, 'USER')) = 'ADMIN' THEN
        RAISE EXCEPTION 'Operation Restricted: Target account has administrative privileges. To protect system integrity and audit continuity, demote the account to USER or suspend it before deletion.';
    END IF;

    -- 6. Historical Administrative Reference Check (ON DELETE RESTRICT protection)
    -- If the account previously created broadcasts or admin audit logs, auth.users deletion
    -- would trigger an ON DELETE RESTRICT constraint violation. Inform the admin clearly.
    IF EXISTS (
        SELECT 1 FROM public.broadcast_notifications
        WHERE created_by = p_target_user_id
    ) OR EXISTS (
        SELECT 1 FROM public.admin_audit_logs
        WHERE admin_id = p_target_user_id
    ) THEN
        RAISE EXCEPTION 'Operation Restricted: Target user has historical administrative records (broadcasts created or audit logs) protected by RESTRICT constraints. To preserve regulatory audit trails, this account cannot be deleted from auth.users. Please suspend the account instead.';
    END IF;

    -- 7. Mandatory Audit Logging: Recorded prior to cascading deletion
    -- Foreign-key safety: target_user_id is only populated if the target exists in auth.users;
    -- for orphan profiles, target_user_id is NULL to prevent FK violation on admin_audit_logs.
    -- The target UUID is always preserved in the details JSONB payload.
    -- Atomic within transaction: If audit logging fails, the transaction rolls back.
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
        'DELETE_USER_ACCOUNT',
        CASE WHEN v_user_exists_in_auth THEN p_target_user_id ELSE NULL END,
        pg_catalog.jsonb_build_object(
            'deleted_user_id', p_target_user_id,
            'email', v_user_email,
            'role', COALESCE(v_user_role, 'USER'),
            'reason', COALESCE(
                NULLIF(pg_catalog.btrim(p_audit_reason), ''),
                'Deleted by administrator'
            ),
            'orphan_profile', NOT v_user_exists_in_auth,
            'deleted_at', pg_catalog.now()
        ),
        pg_catalog.now()
    );

    -- 8. Cascading deletion: Delete user record from auth.users if present
    IF v_user_exists_in_auth THEN
        DELETE FROM auth.users
        WHERE id = p_target_user_id;
        GET DIAGNOSTICS v_rows_deleted = ROW_COUNT;
    END IF;

    -- 9. Profile cleanup: Remove public.profiles record (handles orphan profiles or non-cascaded rows)
    DELETE FROM public.profiles
    WHERE id = p_target_user_id;
    GET DIAGNOSTICS v_profile_rows_deleted = ROW_COUNT;

    RETURN (v_rows_deleted > 0 OR v_profile_rows_deleted > 0);
END;
$$ LANGUAGE plpgsql;

REVOKE ALL ON FUNCTION public.admin_delete_user_account(UUID, TEXT) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.admin_delete_user_account(UUID, TEXT) FROM anon;
GRANT EXECUTE ON FUNCTION public.admin_delete_user_account(UUID, TEXT) TO authenticated;
