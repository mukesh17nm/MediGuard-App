import json
import re
import subprocess
import sys
from pathlib import Path


def run(root, *args):
    return subprocess.run([sys.executable, "-m", "mgkp", *args], cwd=root, capture_output=True, text=True)


def test_cli_validate_and_dry_run_need_no_credentials(root, tmp_path):
    assert run(root, "validate").returncode == 0
    r = run(root, "ingest-local", "--state", str(tmp_path / "s.json"), "--report-dir", str(tmp_path))
    assert r.returncode == 0 and (tmp_path / "ingestion_report.json").exists()
    assert not (tmp_path / "s.json").exists()


def test_cli_chunks_then_fake_embed_then_offline_supabase_dry_run(root, tmp_path):
    c, e = tmp_path / "c.jsonl", tmp_path / "e.jsonl"
    assert run(root, "build-chunks", "--output", str(c)).returncode == 0
    assert run(root, "embed", "--fake", "--chunks", str(c), "--output", str(e)).returncode == 0
    r = run(root, "supabase-ingest", "--embedded", str(e))
    assert r.returncode == 0 and '"database_contacted": false' in r.stdout
    assert run(root, "supabase-ingest", "--embedded", str(e), "--apply").returncode == 2  # fake embeddings refused


def test_cli_supabase_check_offline_with_fixture(root):
    r = run(root, "supabase-check", "--schema-file", "data/fixtures/openapi_example.json")
    assert r.returncode == 0 and "RESULT" in r.stdout


def test_env_example_has_placeholders_only(root):
    txt = (root / ".env.example").read_text()
    for line in txt.splitlines():
        if "=" in line and not line.startswith("#"):
            k, v = line.split("=", 1)
            assert v.strip() == "" or v.strip().startswith(("your-", "https://your-")) or v.strip().isdigit() or v.strip() in ("gemini-embedding-001",), line


def test_gitignore_protects_secrets_and_cache(root):
    g = (root / ".gitignore").read_text()
    for p in (".env", "data/cache/", "state/", "build/"):
        assert p in g


def test_no_secret_like_strings_in_repo(root):
    pats = [re.compile(r"AIza[0-9A-Za-z_\-]{30,}"), re.compile(r"eyJ[A-Za-z0-9_\-]{20,}\.[A-Za-z0-9_\-]{20,}\.[A-Za-z0-9_\-]{10,}"),
            re.compile(r"sk-[A-Za-z0-9]{20,}"), re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----"),
            re.compile(r"service_role['\"]?\s*[:=]\s*['\"]ey")]
    for p in root.rglob("*"):
        if p.is_file() and p.suffix in {".py", ".md", ".json", ".jsonl", ".sql", ".txt", ".example", ".ini", ".xml", ".bat", ".ps1"} \
                and ".git" not in p.parts and "__pycache__" not in p.parts and p.name != "test_cli_and_repo.py":
            t = p.read_text(encoding="utf-8", errors="ignore")
            for pat in pats:
                assert not pat.search(t), f"secret-like string in {p}"
