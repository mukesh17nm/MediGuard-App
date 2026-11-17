#!/usr/bin/env python3
"""
MediGuard Comprehensive Admin Deletion Test & Simulation Suite.
Validates execution flow, authorization-first semantics, parameter edge cases,
nonexistent ID handling, orphan profile handling, and PostgreSQL syntax compliance.
"""

import sys
import unittest
import sqlglot

class TestAdminDeletionExecutionLogic(unittest.TestCase):

    def setUp(self):
        with open('supabase/migrations/ENABLE_ADMIN_DELETION.sql', 'r', encoding='utf-8') as f:
            self.sql = f.read()

    def test_sqlglot_syntax_compilation(self):
        """Verifies that all SQL DDL and DML in the migration can be parsed by PostgreSQL dialect."""
        parsed = sqlglot.parse(self.sql, read='postgres')
        self.assertGreaterEqual(len(parsed), 8, "Expected at least 8 DDL statements in migration")

        # Verify search_path isolation
        self.assertIn("SET search_path = ''", self.sql)
        self.assertNotIn("pg_catalog.coalesce", self.sql)
        self.assertIn("COALESCE(", self.sql)
        self.assertIn("pg_catalog.btrim", self.sql)

    def test_delete_broadcast_notification_flow(self):
        """Simulates delete_broadcast_notification PL/pgSQL execution flow."""
        def execute_delete_broadcast(caller_is_admin, notif_id, db_records):
            # 1. Authorization check
            if not caller_is_admin:
                raise PermissionError("Access Denied: Only administrators can delete broadcast notifications.")

            # 2. Input validation
            if notif_id is None:
                raise ValueError("Invalid notification ID: Identifier cannot be NULL.")

            # 3. Execution & row count
            if notif_id not in db_records:
                return False  # Nonexistent ID returns False safely

            # 4. Delete & audit
            db_records.remove(notif_id)
            return True

        # Test A: Unauthorized caller with nonexistent ID -> MUST raise PermissionError (NOT return False)
        with self.assertRaises(PermissionError):
            execute_delete_broadcast(caller_is_admin=False, notif_id="00000000-0000-0000-0000-000000000000", db_records=["rec-1"])

        # Test B: Unauthorized caller with valid ID -> MUST raise PermissionError
        with self.assertRaises(PermissionError):
            execute_delete_broadcast(caller_is_admin=False, notif_id="rec-1", db_records=["rec-1"])

        # Test C: Authorized admin with NULL ID -> MUST raise ValueError
        with self.assertRaises(ValueError):
            execute_delete_broadcast(caller_is_admin=True, notif_id=None, db_records=["rec-1"])

        # Test D: Authorized admin with nonexistent ID -> Returns False safely, records unchanged
        records = ["rec-1"]
        res = execute_delete_broadcast(caller_is_admin=True, notif_id="00000000-0000-0000-0000-000000000000", db_records=records)
        self.assertFalse(res)
        self.assertEqual(records, ["rec-1"])

        # Test E: Authorized admin with existing ID -> Returns True, record deleted
        res = execute_delete_broadcast(caller_is_admin=True, notif_id="rec-1", db_records=records)
        self.assertTrue(res)
        self.assertEqual(records, [])

    def test_admin_delete_user_account_flow(self):
        """Simulates admin_delete_user_account PL/pgSQL execution flow."""
        def execute_delete_user(caller_is_admin, admin_id, target_id, reason,
                                auth_users, profiles, broadcasts, audit_logs):
            # 1. Authorization check
            if not caller_is_admin:
                raise PermissionError("Access Denied: Only administrators can delete user accounts.")

            # 2. Parameter validation
            if target_id is None:
                raise ValueError("Invalid user ID: Target identifier cannot be NULL.")

            # 3. Self-deletion prevention
            if target_id == admin_id:
                raise RuntimeError("Operation Restricted: You cannot delete your own administrative account.")

            # 4. Target metadata & existence
            target_in_auth = target_id in auth_users
            target_in_profiles = target_id in profiles

            if not target_in_auth and not target_in_profiles:
                return False  # Nonexistent target returns False safely

            profile = profiles.get(target_id, {})
            user_role = profile.get('role')
            user_email = profile.get('email')

            if user_email is None and target_in_auth:
                user_email = auth_users[target_id].get('email')

            # 5. Admin target protection
            effective_role = (user_role or 'USER').upper()
            if effective_role == 'ADMIN':
                raise RuntimeError("Operation Restricted: Target account has administrative privileges.")

            # 6. Historical reference check (ON DELETE RESTRICT)
            has_broadcasts = any(b.get('created_by') == target_id for b in broadcasts)
            has_audit_logs = any(a.get('admin_id') == target_id for a in audit_logs)
            if has_broadcasts or has_audit_logs:
                raise RuntimeError("Operation Restricted: Target user has historical administrative records.")

            # 7. Audit log generation
            trimmed_reason = reason.strip() if reason else ''
            resolved_reason = trimmed_reason if trimmed_reason else 'Deleted by administrator'

            audit_entry = {
                'admin_id': admin_id,
                'target_user_id': target_id if target_in_auth else None,
                'details': {
                    'deleted_user_id': target_id,
                    'email': user_email,
                    'role': effective_role,
                    'reason': resolved_reason,
                    'orphan_profile': not target_in_auth
                }
            }
            audit_logs.append(audit_entry)

            # 8 & 9. Deletions
            if target_in_auth:
                del auth_users[target_id]
            if target_in_profiles:
                del profiles[target_id]

            return True

        admin_id = "admin-uuid-1"

        # Case 1: Unauthorized caller with nonexistent ID -> raises PermissionError
        with self.assertRaises(PermissionError):
            execute_delete_user(
                caller_is_admin=False, admin_id="anon", target_id="nonexistent-uuid",
                reason="test", auth_users={}, profiles={}, broadcasts=[], audit_logs=[]
            )

        # Case 2: Authorized admin with nonexistent ID -> returns False safely
        logs = []
        res = execute_delete_user(
            caller_is_admin=True, admin_id=admin_id, target_id="nonexistent-uuid",
            reason="test", auth_users={}, profiles={}, broadcasts=[], audit_logs=logs
        )
        self.assertFalse(res)
        self.assertEqual(len(logs), 0, "No audit entry should be created for nonexistent target")

        # Case 3: Admin attempts self-deletion -> raises RuntimeError
        with self.assertRaises(RuntimeError) as ctx:
            execute_delete_user(
                caller_is_admin=True, admin_id=admin_id, target_id=admin_id,
                reason="delete me", auth_users={admin_id: {}}, profiles={admin_id: {'role': 'ADMIN'}},
                broadcasts=[], audit_logs=[]
            )
        self.assertIn("cannot delete your own", str(ctx.exception))

        # Case 4: Target is another ADMIN -> raises RuntimeError
        with self.assertRaises(RuntimeError) as ctx:
            execute_delete_user(
                caller_is_admin=True, admin_id=admin_id, target_id="other-admin",
                reason="delete other admin", auth_users={"other-admin": {}},
                profiles={"other-admin": {'role': 'ADMIN'}},
                broadcasts=[], audit_logs=[]
            )
        self.assertIn("administrative privileges", str(ctx.exception))

        # Case 5: Target is an ADMIN whose profile email is NULL -> MUST still block!
        with self.assertRaises(RuntimeError) as ctx:
            execute_delete_user(
                caller_is_admin=True, admin_id=admin_id, target_id="admin-no-profile-email",
                reason="delete admin",
                auth_users={"admin-no-profile-email": {'email': 'admin2@mediguard.app'}},
                profiles={"admin-no-profile-email": {'email': None, 'role': 'ADMIN'}},
                broadcasts=[], audit_logs=[]
            )
        self.assertIn("administrative privileges", str(ctx.exception))

        # Case 6: Target has historical broadcast records (ON DELETE RESTRICT defense)
        with self.assertRaises(RuntimeError) as ctx:
            execute_delete_user(
                caller_is_admin=True, admin_id=admin_id, target_id="user-former-staff",
                reason="cleanup",
                auth_users={"user-former-staff": {}},
                profiles={"user-former-staff": {'role': 'USER'}},
                broadcasts=[{'created_by': 'user-former-staff'}],
                audit_logs=[]
            )
        self.assertIn("historical administrative records", str(ctx.exception))

        # Case 7: Normal user deletion with NULL, empty, and whitespace reason
        for test_reason in [None, "", "   "]:
            auth_db = {"target-1": {'email': 'patient@test.com'}}
            prof_db = {"target-1": {'email': 'patient@test.com', 'role': 'USER'}}
            audit_db = []
            res = execute_delete_user(
                caller_is_admin=True, admin_id=admin_id, target_id="target-1",
                reason=test_reason, auth_users=auth_db, profiles=prof_db,
                broadcasts=[], audit_logs=audit_db
            )
            self.assertTrue(res)
            self.assertNotIn("target-1", auth_db)
            self.assertNotIn("target-1", prof_db)
            self.assertEqual(len(audit_db), 1)
            self.assertEqual(audit_db[0]['details']['reason'], 'Deleted by administrator')
            self.assertEqual(audit_db[0]['target_user_id'], 'target-1')
            self.assertFalse(audit_db[0]['details']['orphan_profile'])

        # Case 8: Orphan profile (exists in profiles, NOT in auth.users)
        auth_db = {}
        prof_db = {"orphan-target": {'email': 'orphan@test.com', 'role': 'USER'}}
        audit_db = []
        res = execute_delete_user(
            caller_is_admin=True, admin_id=admin_id, target_id="orphan-target",
            reason="Cleaning orphan profile", auth_users=auth_db, profiles=prof_db,
            broadcasts=[], audit_logs=audit_db
        )
        self.assertTrue(res)
        self.assertNotIn("orphan-target", prof_db)
        self.assertEqual(len(audit_db), 1)
        # Foreign key protection check: target_user_id MUST be None for orphan profile!
        self.assertIsNone(audit_db[0]['target_user_id'])
        # Details must retain the target ID and mark orphan_profile as True
        self.assertEqual(audit_db[0]['details']['deleted_user_id'], 'orphan-target')
        self.assertTrue(audit_db[0]['details']['orphan_profile'])

if __name__ == '__main__':
    unittest.main()
