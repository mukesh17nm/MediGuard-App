#!/usr/bin/env python3
"""
Unit Tests for scripts/preflight_rag_test.py
Validates interactive authentication, precedence, headers, and secret redaction offline.
Zero network calls.
"""

import os
import sys
import io
import unittest
import urllib.error
from unittest.mock import patch, MagicMock
from pathlib import Path

# Add project root to sys.path
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from scripts.preflight_rag_test import (
    load_credentials,
    authenticate_user_password,
    select_supabase_auth,
    query_match_medical_knowledge_rpc,
)


class TestPreflightAuth(unittest.TestCase):
    def test_precedence_user_token(self):
        creds = {
            "access_token": "secret-user-jwt-value",
            "service_role_key": "secret-service-role-key",
            "anon_key": "secret-anon-public-key",
            "gemini_api_key": "secret-gemini-key",
            "auth_source": "SUPABASE_ACCESS_TOKEN",
        }
        mode, apikey, bearer, redact = select_supabase_auth(creds)
        self.assertEqual(mode, "Authenticated User (SUPABASE_ACCESS_TOKEN)")
        self.assertEqual(apikey, "secret-anon-public-key")
        self.assertEqual(bearer, "secret-user-jwt-value")
        self.assertIn("secret-user-jwt-value", redact)
        self.assertIn("secret-anon-public-key", redact)

    def test_precedence_interactive_login(self):
        creds = {
            "access_token": "secret-interactive-jwt",
            "service_role_key": "secret-service-role-key",
            "anon_key": "secret-anon-public-key",
            "gemini_api_key": "secret-gemini-key",
            "auth_source": "Interactive Login: test@example.com",
        }
        mode, apikey, bearer, redact = select_supabase_auth(creds)
        self.assertEqual(mode, "Authenticated User (Interactive Login: test@example.com)")
        self.assertEqual(apikey, "secret-anon-public-key")
        self.assertEqual(bearer, "secret-interactive-jwt")

    def test_precedence_service_role(self):
        creds = {
            "access_token": "",
            "service_role_key": "secret-service-role-key",
            "anon_key": "secret-anon-public-key",
            "gemini_api_key": "secret-gemini-key",
        }
        mode, apikey, bearer, redact = select_supabase_auth(creds)
        self.assertEqual(mode, "Service Role (SUPABASE_SERVICE_ROLE_KEY)")
        self.assertEqual(apikey, "secret-service-role-key")
        self.assertEqual(bearer, "secret-service-role-key")

    def test_precedence_anon_key(self):
        creds = {
            "access_token": "",
            "service_role_key": "",
            "anon_key": "secret-anon-public-key",
            "gemini_api_key": "secret-gemini-key",
        }
        mode, apikey, bearer, redact = select_supabase_auth(creds)
        self.assertEqual(mode, "Anonymous Public Key (SUPABASE_KEY)")
        self.assertEqual(apikey, "secret-anon-public-key")
        self.assertEqual(bearer, "secret-anon-public-key")

    def test_access_token_not_read_from_local_properties(self):
        creds = load_credentials(Path("."))
        self.assertEqual(creds.get("access_token"), os.environ.get("SUPABASE_ACCESS_TOKEN", "").strip())

    @patch("urllib.request.urlopen")
    def test_interactive_login_success(self, mock_urlopen):
        mock_resp = MagicMock()
        mock_resp.read.return_value = b'{"access_token": "mock-interactive-jwt-12345", "token_type": "bearer"}'
        mock_urlopen.return_value.__enter__.return_value = mock_resp

        token = authenticate_user_password(
            supabase_url="https://example.supabase.co",
            anon_key="mock-anon-key",
            email="testuser@example.com",
            password="testpassword123"
        )
        self.assertEqual(token, "mock-interactive-jwt-12345")

        # Verify request headers and endpoint
        call_req = mock_urlopen.call_args[0][0]
        self.assertEqual(call_req.headers["Apikey"], "mock-anon-key")
        self.assertIn("/auth/v1/token?grant_type=password", call_req.full_url)

    @patch("urllib.request.urlopen")
    def test_interactive_login_failure_redaction(self, mock_urlopen):
        mock_err = urllib.error.HTTPError(
            url="https://example.supabase.co/auth/v1/token",
            code=400,
            msg="Bad Request",
            hdrs={},
            fp=io.BytesIO(b'{"error": "invalid_grant", "error_description": "Invalid login credentials for testpassword123"}')
        )
        mock_urlopen.side_effect = mock_err

        with self.assertRaises(RuntimeError) as ctx:
            authenticate_user_password(
                supabase_url="https://example.supabase.co",
                anon_key="mock-anon-key",
                email="testuser@example.com",
                password="testpassword123"
            )

        err_msg = str(ctx.exception)
        self.assertNotIn("testpassword123", err_msg)
        self.assertIn("Invalid login credentials", err_msg)
        self.assertEqual(ctx.exception.status_code, 400)
        self.assertEqual(ctx.exception.error_code, "invalid_grant")

    @patch("urllib.request.urlopen")
    def test_rpc_request_headers_and_payload(self, mock_urlopen):
        mock_resp = MagicMock()
        mock_resp.read.return_value = b'[{"id": "123", "similarity": 0.72}]'
        mock_urlopen.return_value.__enter__.return_value = mock_resp

        res = query_match_medical_knowledge_rpc(
            supabase_url="https://example.supabase.co",
            api_key="mock-anon-key",
            bearer_token="mock-user-jwt",
            query_vector=[0.1] * 1536,
            match_threshold=0.50,
            match_count=4,
            secrets_to_redact=["mock-user-jwt", "mock-anon-key"]
        )
        self.assertEqual(len(res), 1)
        call_req = mock_urlopen.call_args[0][0]
        self.assertEqual(call_req.headers["Apikey"], "mock-anon-key")
        self.assertEqual(call_req.headers["Authorization"], "Bearer mock-user-jwt")
        self.assertEqual(call_req.headers["Content-type"], "application/json")

    @patch("urllib.request.urlopen")
    def test_rpc_error_redaction(self, mock_urlopen):
        mock_err = urllib.error.HTTPError(
            url="https://example.supabase.co",
            code=401,
            msg="Unauthorized",
            hdrs={},
            fp=io.BytesIO(b"Invalid JWT token: secret-user-jwt-12345")
        )
        mock_urlopen.side_effect = mock_err

        with self.assertRaises(RuntimeError) as ctx:
            query_match_medical_knowledge_rpc(
                supabase_url="https://example.supabase.co",
                api_key="mock-anon-key",
                bearer_token="secret-user-jwt-12345",
                query_vector=[0.1] * 1536,
                secrets_to_redact=["secret-user-jwt-12345"]
            )
        self.assertNotIn("secret-user-jwt-12345", str(ctx.exception))
        self.assertIn("[REDACTED]", str(ctx.exception))


if __name__ == "__main__":
    unittest.main()
