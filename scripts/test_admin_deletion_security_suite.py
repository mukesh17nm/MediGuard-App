#!/usr/bin/env python3
"""
MediGuard Admin Deletion Security & Schema Dependency Verification Suite.
Validates parameters, dependencies, foreign key cascades, and least-privilege architecture.
"""

import os
import sys
import unittest
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')

SUPABASE_URL = os.environ.get('SUPABASE_URL', '').rstrip('/')
SERVICE_KEY = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')

class TestAdminDeletionSecurity(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.headers = {
            'apikey': SERVICE_KEY,
            'Authorization': f'Bearer {SERVICE_KEY}',
            'Accept': 'application/openapi+json'
        }
        resp = requests.get(f'{SUPABASE_URL}/rest/v1/', headers=cls.headers, timeout=15)
        cls.spec = resp.json()
        cls.defs = cls.spec.get('definitions', {})
        cls.paths = cls.spec.get('paths', {})

    def test_live_audit_logs_has_required_columns(self):
        audit_def = self.defs.get('admin_audit_logs', {})
        props = audit_def.get('properties', {})
        self.assertIn('action', props)
        self.assertIn('details', props)
        self.assertIn('target_user_id', props)
        self.assertIn('admin_id', props)
        self.assertIn('actor_user_id', props)

    def test_live_is_mediguard_admin_is_deployed(self):
        self.assertIn('/rpc/is_mediguard_admin', self.paths)

    def test_live_user_tables_exist(self):
        expected_tables = [
            'profiles', 'medicines', 'medicine_schedules', 'dose_history',
            'documents', 'messages', 'feedback', 'login_activity',
            'user_activity_logs', 'notification_reads', 'broadcast_notifications'
        ]
        for tbl in expected_tables:
            self.assertIn(tbl, self.defs, f"Table {tbl} must exist in live database schema")

    def test_sql_syntax_and_name_resolution(self):
        with open('supabase/migrations/ENABLE_ADMIN_DELETION.sql', 'r', encoding='utf-8') as f:
            sql = f.read()

        # 1. search_path must be explicitly empty
        self.assertIn("SET search_path = ''", sql)

        # 2. COALESCE must NOT be schema-qualified (pg_catalog.coalesce is invalid PostgreSQL syntax)
        self.assertNotIn("pg_catalog.coalesce", sql, "COALESCE must not be schema-qualified")
        self.assertIn("COALESCE(", sql, "Standard COALESCE syntax must be used")

        # 3. btrim must be schema-qualified
        self.assertIn("pg_catalog.btrim", sql, "pg_catalog.btrim must be used for trimming")
        self.assertNotIn("pg_catalog.trim", sql, "pg_catalog.trim is invalid, btrim must be used")

        # 4. Independent role and email lookup: a null email must never overwrite ADMIN role
        self.assertIn("v_user_exists_in_auth", sql, "Auth existence must be tracked independently")
        self.assertIn("v_user_exists_in_profiles", sql, "Profile existence must be tracked independently")
        self.assertIn("IF v_user_email IS NULL AND v_user_exists_in_auth THEN", sql, "Email fallback must only populate v_user_email")
        self.assertNotIn("'USER' INTO v_user_email, v_user_role", sql, "v_user_role must never be overwritten with 'USER' on fallback")

        # 4b. Orphan profile handling and blank reason handling
        self.assertIn("CASE WHEN v_user_exists_in_auth THEN p_target_user_id ELSE NULL END", sql, "Orphan profile target_user_id FK guard")
        self.assertIn("NULLIF(pg_catalog.btrim(p_audit_reason), '')", sql, "Blank audit reason must be converted to null then coalesced")

        # 5. Inter-admin protection
        self.assertIn("pg_catalog.upper(COALESCE(v_user_role, 'USER')) = 'ADMIN'", sql)

        # 6. Historical administrative reference checks (ON DELETE RESTRICT defense)
        self.assertIn("created_by = p_target_user_id", sql)
        self.assertIn("admin_id = p_target_user_id", sql)

        # 7. Non-swallowed audit logging
        self.assertNotIn("EXCEPTION WHEN OTHERS THEN", sql.split("INSERT INTO public.admin_audit_logs")[1].split("DELETE FROM")[0])

        # 8. Least privilege: no broad table deletion grants
        self.assertNotIn("GRANT DELETE ON public.broadcast_notifications TO authenticated", sql)
        self.assertNotIn("GRANT DELETE ON public.profiles TO authenticated", sql)

        # 9. Function revocations and grants
        self.assertIn("REVOKE ALL ON FUNCTION public.delete_broadcast_notification(UUID) FROM PUBLIC", sql)
        self.assertIn("GRANT EXECUTE ON FUNCTION public.delete_broadcast_notification(UUID) TO authenticated", sql)
        self.assertIn("REVOKE ALL ON FUNCTION public.admin_delete_user_account(UUID, TEXT) FROM PUBLIC", sql)
        self.assertIn("GRANT EXECUTE ON FUNCTION public.admin_delete_user_account(UUID, TEXT) TO authenticated", sql)

    def test_simulate_independent_role_retrieval_logic(self):
        """Simulates the PL/pgSQL variable assignment logic for null email with ADMIN role."""
        def evaluate_deletion_guard(profile_email, profile_role, auth_email):
            v_user_email = profile_email
            v_user_role = profile_role
            v_target_exists = False

            if profile_email is not None or profile_role is not None:
                v_target_exists = True

            if v_user_email is None:
                v_user_email = auth_email
                if auth_email is not None:
                    v_target_exists = True

            if not v_target_exists:
                return "RETURN_FALSE"

            effective_role = (v_user_role or "USER").upper()
            if effective_role == "ADMIN":
                return "RAISE_ADMIN_RESTRICTION"

            return "PROCEED_TO_AUDIT_AND_DELETE"

        # Case 1: Normal user with email and role USER
        self.assertEqual(evaluate_deletion_guard("patient@mediguard.app", "USER", "patient@mediguard.app"), "PROCEED_TO_AUDIT_AND_DELETE")

        # Case 2: ADMIN user with NULL email in profile (CRITICAL SECURITY CASE)
        # Must still be caught as ADMIN and blocked!
        self.assertEqual(evaluate_deletion_guard(None, "ADMIN", "admin@mediguard.app"), "RAISE_ADMIN_RESTRICTION")

        # Case 3: ADMIN user with email in profile
        self.assertEqual(evaluate_deletion_guard("admin@mediguard.app", "ADMIN", "admin@mediguard.app"), "RAISE_ADMIN_RESTRICTION")

        # Case 4: Nonexistent user in both tables
        self.assertEqual(evaluate_deletion_guard(None, None, None), "RETURN_FALSE")

if __name__ == '__main__':
    unittest.main()
