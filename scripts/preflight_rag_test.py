#!/usr/bin/env python3
"""
MediGuard RAG Read-Only Preflight Test
======================================
Generates ONE real gemini-embedding-001 query vector (1536 dimensions, RETRIEVAL_QUERY)
and queries the Supabase match_medical_knowledge RPC against existing database records.

Authentication Options (in order of priority):
  1. Interactive Sign-In (--login or --email <email>):
     -> Prompts for email/password securely using getpass (hidden input, no echo).
     -> Authenticates against Supabase Auth endpoint (/auth/v1/token?grant_type=password).
     -> Keeps access token in memory only.
     -> Authorization: Bearer <user_access_token>
     -> apikey: <SUPABASE_KEY> (anon/public key)
  2. SUPABASE_ACCESS_TOKEN (environment variable only, from signed-in user):
     -> Authorization: Bearer <SUPABASE_ACCESS_TOKEN>
     -> apikey: <SUPABASE_KEY> (anon/public key)
  3. SUPABASE_SERVICE_ROLE_KEY (environment or local.properties):
     -> Authorization: Bearer <SUPABASE_SERVICE_ROLE_KEY>
     -> apikey: <SUPABASE_SERVICE_ROLE_KEY>
  4. SUPABASE_KEY (anon/public key from environment or local.properties):
     -> Authorization: Bearer <SUPABASE_KEY>
     -> apikey: <SUPABASE_KEY>

Safety Guarantees:
  - 100% Read-Only: Zero INSERT, UPDATE, UPSERT, or DELETE operations.
  - Zero Credential Exposure: Never prints or logs passwords, access tokens, refresh tokens, or API keys.
  - In-Memory Only: Tokens are never written to disk, local.properties, or log files.
  - Exception Redaction: All sensitive credentials are stripped from error traces.
  - Matches Edge Function semantics: outputDimensionality 1536, match_threshold 0.50.

Usage:
  # Interactive sign-in with MediGuard test account
  python scripts/preflight_rag_test.py --login

  # Interactive sign-in with prefilled email
  python scripts/preflight_rag_test.py --email "testuser@example.com"

  # Non-interactive using environment access token or service role key
  python scripts/preflight_rag_test.py
"""

import os
import sys
import json
import getpass
import argparse
import urllib.request
import urllib.error
from pathlib import Path

EMBEDDING_MODEL = "gemini-embedding-001"
EMBEDDING_DIMENSIONS = 1536
RPC_MATCH_THRESHOLD = 0.50
RPC_MATCH_COUNT = 4


class SupabaseAuthError(RuntimeError):
    """Structured, safe exception for Supabase Auth errors with diagnostics."""
    def __init__(self, message: str, status_code: int = None, error_code: str = None, error_desc: str = None):
        super().__init__(message)
        self.status_code = status_code
        self.error_code = error_code
        self.error_desc = error_desc


def mask_secret(value: str) -> str:
    """Masks secret keys for safe terminal printing."""
    if not value or not isinstance(value, str):
        return "[NOT SET]"
    val = value.strip()
    if len(val) <= 8:
        return "***"
    return f"{val[:3]}...{val[-3:]} (len {len(val)})"


def load_credentials(repo_root: Path) -> dict:
    """
    Loads Supabase and Gemini credentials, tracking configuration provenance.
    Supports SUPABASE_URL, SUPABASE_ANON_KEY / SUPABASE_KEY / SUPABASE_PUBLISHABLE_KEY,
    SUPABASE_SERVICE_ROLE_KEY, GEMINI_API_KEY / GOOGLE_API_KEY.
    SUPABASE_ACCESS_TOKEN is loaded strictly from environment variables.
    """
    provenance = {}

    # 1. Environment variables (highest priority)
    creds = {
        "gemini_api_key": os.environ.get("GEMINI_API_KEY", os.environ.get("GOOGLE_API_KEY", "")).strip(),
        "supabase_url": os.environ.get("SUPABASE_URL", "").strip().rstrip("/"),
        "service_role_key": os.environ.get("SUPABASE_SERVICE_ROLE_KEY", "").strip(),
        "anon_key": os.environ.get("SUPABASE_ANON_KEY", os.environ.get("SUPABASE_KEY", os.environ.get("SUPABASE_PUBLISHABLE_KEY", ""))).strip(),
        "access_token": os.environ.get("SUPABASE_ACCESS_TOKEN", "").strip(),
        "auth_source": "",
    }

    if creds["gemini_api_key"]:
        provenance["gemini_api_key"] = "environment variable"
    if creds["supabase_url"]:
        provenance["supabase_url"] = "environment variable"
    if creds["service_role_key"]:
        provenance["service_role_key"] = "environment variable"
    if creds["anon_key"]:
        provenance["anon_key"] = "environment variable"
    if creds["access_token"]:
        provenance["access_token"] = "environment variable ($env:SUPABASE_ACCESS_TOKEN)"

    # 2. local.properties fallback
    local_props = repo_root / "local.properties"
    if local_props.exists():
        try:
            with open(local_props, "r", encoding="utf-8") as f:
                for line in f:
                    line = line.strip()
                    if not line or line.startswith("#") or "=" not in line:
                        continue
                    key, val = line.split("=", 1)
                    key = key.strip()
                    val = val.strip().strip('"').strip("'").replace(r"\:", ":")

                    if key in ("GEMINI_API_KEY", "GOOGLE_API_KEY") and not creds["gemini_api_key"]:
                        creds["gemini_api_key"] = val
                        provenance["gemini_api_key"] = "local.properties"
                    elif key == "SUPABASE_URL" and not creds["supabase_url"]:
                        creds["supabase_url"] = val.rstrip("/")
                        provenance["supabase_url"] = "local.properties"
                    elif key == "SUPABASE_SERVICE_ROLE_KEY" and not creds["service_role_key"]:
                        creds["service_role_key"] = val
                        provenance["service_role_key"] = "local.properties"
                    elif key in ("SUPABASE_KEY", "SUPABASE_ANON_KEY", "SUPABASE_PUBLISHABLE_KEY") and not creds["anon_key"]:
                        creds["anon_key"] = val
                        provenance["anon_key"] = "local.properties"
                    # Note: SUPABASE_ACCESS_TOKEN is strictly excluded from local.properties
        except Exception as e:
            print(f"[!] Warning reading local.properties: {e}")

    creds["provenance"] = provenance
    return creds


def authenticate_user_password(
    supabase_url: str,
    anon_key: str,
    email: str,
    password: str,
    timeout: int = 15
) -> str:
    """
    Authenticates a test user against Supabase Auth using email and password.
    Returns access_token in memory only.
    Never prints, logs, or persists credentials or tokens.
    """
    endpoint = f"{supabase_url}/auth/v1/token?grant_type=password"
    clean_email = email.strip()
    payload = {
        "email": clean_email,
        "password": password
    }
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        endpoint,
        data=data,
        headers={
            "Content-Type": "application/json",
            "apikey": anon_key,
        },
        method="POST"
    )

    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = json.loads(resp.read().decode("utf-8"))
            token = body.get("access_token")
            if not token or not isinstance(token, str):
                raise ValueError("Supabase Auth did not return an access_token.")
            return token.strip()
    except urllib.error.HTTPError as e:
        raw_err = e.read().decode("utf-8", errors="replace")
        safe_err = raw_err.replace(password, "[REDACTED]").replace(anon_key, "[REDACTED]")

        error_code = "unknown_error"
        error_desc = "Authentication failed"
        try:
            err_json = json.loads(safe_err)
            error_code = err_json.get("error") or err_json.get("error_code") or f"HTTP_{e.code}"
            error_desc = (
                err_json.get("error_description")
                or err_json.get("message")
                or err_json.get("msg")
                or safe_err[:120]
            )
        except Exception:
            error_desc = f"HTTP {e.code}: {safe_err[:120]}"

        msg = f"Supabase Auth error (HTTP {e.code}: {error_code}) - {error_desc}"
        raise SupabaseAuthError(
            message=msg,
            status_code=e.code,
            error_code=error_code,
            error_desc=error_desc
        )
    except Exception as e:
        safe_msg = str(e).replace(password, "[REDACTED]").replace(anon_key, "[REDACTED]")
        raise SupabaseAuthError(message=f"Supabase login connection error: {safe_msg}")


def select_supabase_auth(creds: dict):
    """
    Selects Supabase authentication credentials in strict priority order:
      1. Interactive user token / SUPABASE_ACCESS_TOKEN
      2. SUPABASE_SERVICE_ROLE_KEY
      3. SUPABASE_KEY (anon/public key)

    Returns tuple:
      (auth_mode_label, apikey_header, bearer_token, secrets_to_redact)
    """
    access_token = creds.get("access_token", "")
    service_role = creds.get("service_role_key", "")
    anon_key = creds.get("anon_key", "")
    gemini_key = creds.get("gemini_api_key", "")
    auth_source = creds.get("auth_source", "")

    all_secrets = [s for s in [access_token, service_role, anon_key, gemini_key] if s]

    if access_token:
        effective_apikey = anon_key or service_role
        label = f"Authenticated User ({auth_source or 'SUPABASE_ACCESS_TOKEN'})"
        return (
            label,
            effective_apikey,
            access_token,
            all_secrets,
        )
    elif service_role:
        return (
            "Service Role (SUPABASE_SERVICE_ROLE_KEY)",
            service_role,
            service_role,
            all_secrets,
        )
    elif anon_key:
        return (
            "Anonymous Public Key (SUPABASE_KEY)",
            anon_key,
            anon_key,
            all_secrets,
        )
    else:
        return (
            None,
            None,
            None,
            all_secrets,
        )


def generate_query_embedding(query: str, api_key: str, timeout: int = 20) -> list:
    """Generates a 1536-dimensional query vector via Google Gemini Embeddings API."""
    endpoint = f"https://generativelanguage.googleapis.com/v1beta/models/{EMBEDDING_MODEL}:embedContent"
    payload = {
        "model": f"models/{EMBEDDING_MODEL}",
        "content": {
            "parts": [{"text": query}]
        },
        "taskType": "RETRIEVAL_QUERY",
        "outputDimensionality": EMBEDDING_DIMENSIONS,
    }

    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        endpoint,
        data=data,
        headers={
            "Content-Type": "application/json",
            "x-goog-api-key": api_key,
        },
        method="POST"
    )

    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = json.loads(resp.read().decode("utf-8"))
            vector = body.get("embedding", {}).get("values", [])
            if not isinstance(vector, list) or len(vector) != EMBEDDING_DIMENSIONS:
                raise ValueError(
                    f"Invalid embedding dimensions: received {len(vector)}, expected {EMBEDDING_DIMENSIONS}"
                )
            return vector
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8", errors="replace")
        masked_err = err_msg.replace(api_key, "[REDACTED]")
        raise RuntimeError(f"Gemini API HTTP {e.code}: {masked_err}")
    except Exception as e:
        safe_msg = str(e).replace(api_key, "[REDACTED]")
        raise RuntimeError(f"Gemini API request failed: {safe_msg}")


def query_match_medical_knowledge_rpc(
    supabase_url: str,
    api_key: str,
    bearer_token: str,
    query_vector: list,
    match_threshold: float = RPC_MATCH_THRESHOLD,
    match_count: int = RPC_MATCH_COUNT,
    timeout: int = 20,
    secrets_to_redact: list = None
) -> list:
    """Executes read-only RPC call to match_medical_knowledge."""
    endpoint = f"{supabase_url}/rest/v1/rpc/match_medical_knowledge"
    payload = {
        "query_embedding": query_vector,
        "match_threshold": match_threshold,
        "match_count": match_count,
    }

    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        endpoint,
        data=data,
        headers={
            "Content-Type": "application/json",
            "apikey": api_key,
            "Authorization": f"Bearer {bearer_token}",
        },
        method="POST"
    )

    redact_list = [s for s in (secrets_to_redact or []) if s and isinstance(s, str) and len(s) > 4]

    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = json.loads(resp.read().decode("utf-8"))
            if not isinstance(body, list):
                raise ValueError(f"Expected list response from RPC, got {type(body)}")
            return body
    except urllib.error.HTTPError as e:
        err_msg = e.read().decode("utf-8", errors="replace")
        for s in redact_list:
            err_msg = err_msg.replace(s, "[REDACTED]")
        raise RuntimeError(f"Supabase RPC HTTP {e.code}: {err_msg}")
    except Exception as e:
        safe_msg = str(e)
        for s in redact_list:
            safe_msg = safe_msg.replace(s, "[REDACTED]")
        raise RuntimeError(f"Supabase RPC call failed: {safe_msg}")


def main():
    parser = argparse.ArgumentParser(description="MediGuard RAG Read-Only Preflight Test")
    parser.add_argument(
        "--login",
        action="store_true",
        help="Interactive sign-in using Supabase test account email and password"
    )
    parser.add_argument(
        "--email",
        type=str,
        default="",
        help="Supabase test account email (prompts for password securely with getpass)"
    )
    parser.add_argument(
        "--query",
        type=str,
        default="What is the recommended dosage for Metformin in adults?",
        help="Test query to embed and retrieve"
    )
    parser.add_argument(
        "--threshold",
        type=float,
        default=RPC_MATCH_THRESHOLD,
        help=f"Cosine similarity threshold (default: {RPC_MATCH_THRESHOLD})"
    )
    parser.add_argument(
        "--count",
        type=int,
        default=RPC_MATCH_COUNT,
        help=f"Number of matches to return (default: {RPC_MATCH_COUNT})"
    )
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parent.parent
    creds = load_credentials(repo_root)
    provenance = creds.get("provenance", {})

    # 1. Interactive Sign-in Flow (Optional)
    if args.login or args.email:
        if not creds["supabase_url"]:
            print("[!] ERROR: SUPABASE_URL is not configured.")
            print("    Set it in local.properties or via $env:SUPABASE_URL.")
            sys.exit(1)
        if not creds["anon_key"]:
            print("[!] ERROR: SUPABASE_KEY (anon public key) is required for Supabase authentication.")
            print("    Configure it in local.properties.")
            sys.exit(1)

        email = args.email.strip()
        if not email:
            try:
                email = input("Supabase Account Email: ").strip()
            except (KeyboardInterrupt, EOFError):
                print("\n[!] Aborted.")
                sys.exit(1)

        if not email:
            print("[!] ERROR: Email cannot be empty.")
            sys.exit(1)

        try:
            password = getpass.getpass("Supabase Account Password (hidden): ")
        except (KeyboardInterrupt, EOFError):
            print("\n[!] Aborted.")
            sys.exit(1)

        if not password:
            print("[!] ERROR: Password cannot be empty.")
            sys.exit(1)

        print(f"\nAuthenticating '{email}' with Supabase Auth...")
        print(f"Target URL: {creds['supabase_url']} (from {provenance.get('supabase_url', 'unknown')})")
        print(f"API Key:    {mask_secret(creds['anon_key'])} (from {provenance.get('anon_key', 'unknown')})")

        try:
            user_token = authenticate_user_password(
                supabase_url=creds["supabase_url"],
                anon_key=creds["anon_key"],
                email=email,
                password=password
            )
            password = None  # Immediately clear plaintext password from memory
            creds["access_token"] = user_token
            creds["auth_source"] = f"Interactive Login: {email}"
            print("[+] Authentication successful (session token kept in memory).")
        except SupabaseAuthError as e:
            password = None
            print(f"\n[-] Authentication Failed: {e.error_desc} (HTTP {e.status_code}, error={e.error_code})")
            print("-" * 70)
            print("Troubleshooting & Verification Checklist:")
            print("  1. Unconfirmed Email:")
            print("     If 'Confirm email' is enabled in your Supabase Auth dashboard, users cannot")
            print("     sign in until their email is confirmed. Open your Supabase Dashboard:")
            print("       -> Authentication > Users")
            print("       -> Check if your user's 'Email Confirmed' column has a timestamp.")
            print("       -> You can manually click 'Confirm user' in the dashboard to enable sign-in.")
            print("  2. Google OAuth vs Password Account:")
            print("     If you originally registered this test account via 'Sign in with Google'")
            print("     in the MediGuard app, it does not have a database password.")
            print("     -> Sign in using an account created via email/password registration,")
            print("        or set SUPABASE_SERVICE_ROLE_KEY to run the preflight test.")
            print("  3. Account or Password Typo:")
            print("     -> Verify the exact email spelling (case-sensitive check: try all lowercase).")
            print("     -> Reset the password in the Supabase Dashboard if necessary.")
            print("  4. Supabase Project Instance:")
            print(f"     -> Verify this user was created in project '{creds['supabase_url'].split('//')[-1].split('.')[0]}'.")
            print("-" * 70)
            sys.exit(1)
        except Exception as e:
            password = None
            print(f"\n[-] Authentication Request Error: {e}")
            sys.exit(1)

    auth_label, apikey_header, bearer_token, secrets_to_redact = select_supabase_auth(creds)

    print("\n" + "=" * 70)
    print("MediGuard RAG: Read-Only Preflight Verification")
    print("=" * 70)
    print(f"Test Query:           \"{args.query}\"")
    print(f"Embedding Model:      {EMBEDDING_MODEL} (1536 dims, taskType: RETRIEVAL_QUERY)")
    print(f"Supabase URL:         {creds['supabase_url'] or '[NOT SET]'} [{provenance.get('supabase_url', 'unknown')}]")
    print(f"Authentication Mode:  {auth_label or '[NO VALID CREDENTIALS]'}")
    print(f"RPC Threshold:        {args.threshold}")
    print(f"RPC Match Limit:      {args.count}")
    print("-" * 70)

    # 2. Credential Validation
    if not creds["gemini_api_key"]:
        print("[!] ERROR: GEMINI_API_KEY is not configured.")
        print("    Set it via $env:GEMINI_API_KEY = \"...\" or in local.properties.")
        sys.exit(1)

    if not creds["supabase_url"]:
        print("[!] ERROR: SUPABASE_URL is not configured.")
        print("    Set it via $env:SUPABASE_URL = \"...\" or in local.properties.")
        sys.exit(1)

    if not auth_label or not bearer_token:
        print("[!] ERROR: No Supabase authentication credential found.")
        print("    Options:")
        print("      1. python scripts/preflight_rag_test.py --login  (interactive email/password)")
        print("      2. $env:SUPABASE_ACCESS_TOKEN = \"...\"           (environment token)")
        print("      3. $env:SUPABASE_SERVICE_ROLE_KEY = \"...\"       (service role key)")
        print("      4. SUPABASE_KEY in local.properties            (anon key)")
        sys.exit(1)

    if not apikey_header:
        print("[!] ERROR: SUPABASE_KEY (anon public key) is required in local.properties")
        print("    or environment to supply the 'apikey' header alongside the access token.")
        sys.exit(1)

    # 3. Embedding Generation (Read-only)
    print("\n[Step 1/2] Generating real query vector with Gemini Embeddings API...")
    try:
        vector = generate_query_embedding(args.query, creds["gemini_api_key"])
        print(f"[+] Success: Generated vector of length {len(vector)} floats.")
        print(f"    Vector sample (first 4 dims): {vector[:4]}")
    except Exception as e:
        print(f"[-] Step 1 FAILED: {e}")
        sys.exit(2)

    # 4. RPC Retrieval (Read-only)
    print(f"\n[Step 2/2] Calling Supabase RPC match_medical_knowledge (threshold={args.threshold})...")
    try:
        matches = query_match_medical_knowledge_rpc(
            supabase_url=creds["supabase_url"],
            api_key=apikey_header,
            bearer_token=bearer_token,
            query_vector=vector,
            match_threshold=args.threshold,
            match_count=args.count,
            secrets_to_redact=secrets_to_redact
        )
        print(f"[+] RPC Response Received: {len(matches)} match(es) retrieved.")
        if matches:
            for idx, m in enumerate(matches, 1):
                drug = m.get("drug_name", "Unknown")
                section = m.get("clinical_section", "Unknown")
                sim = m.get("similarity", 0.0)
                title = m.get("source_title", "Unknown")
                url = m.get("source_url", "Unknown")
                print(f"    [{idx}] Similarity: {sim:.4f} | {drug} ({section})")
                print(f"        Title: {title}")
                print(f"        URL:   {url}")
        else:
            print(f"    Notice: 0 chunks scored above threshold {args.threshold}.")
            print("    This occurs if existing records are tagged with another embedding_model")
            print("    provenance or if similarity scored below threshold.")

        print("\n" + "=" * 70)
        print("[+] PREFLIGHT TEST COMPLETE: 100% Read-Only, 0 rows modified.")
        print("=" * 70)
    except Exception as e:
        print(f"[-] Step 2 FAILED: {e}")
        sys.exit(3)


if __name__ == "__main__":
    main()
