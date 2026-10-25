"""Idempotent, insert-only adapter for the existing `medical_knowledge_chunks` table.

Safety properties (asserted by tests):
  * There is NO delete/update/truncate method on the client.
  * Default is dry-run; writes need apply=True.
  * Rows already present (same metadata.kp_chunk_key) are skipped.
  * A changed chunk (same kp_group, new hash) is INSERTED as a new row and the old one is reported as
    "superseded - retire manually"; nothing is removed automatically.
  * The service-role key is read from the environment, server-side only.
"""
from __future__ import annotations

import json
import logging
import os
import random
import time
from pathlib import Path
from typing import Any, Iterable

import requests

log = logging.getLogger("mgkp.supabase")
ROOT = Path(__file__).resolve().parent.parent

DEFAULT_MAPPING: dict[str, Any] = {
    "table": "medical_knowledge_chunks",
    "content_column": "content",
    "embedding_column": "embedding",
    "metadata_column": "metadata",
    "extra_columns": {},
    "extra_columns_from_chunk": {},
    "rpc": {"name": "match_medical_knowledge", "embedding_param": "query_embedding",
            "count_param": "match_count", "threshold_param": "match_threshold"},
    "expected_dimensions": 1536,
}


def load_mapping(path: str | Path | None = None) -> dict[str, Any]:
    mapping = json.loads(json.dumps(DEFAULT_MAPPING))
    if path:
        user = json.loads(Path(path).read_text(encoding="utf-8"))
        for k, v in user.items():
            if k.startswith("_"):
                continue
            if isinstance(v, dict) and isinstance(mapping.get(k), dict):
                # keys starting with "_" are comments/examples and must never become database columns
                mapping[k].update({kk: vv for kk, vv in v.items() if not kk.startswith("_")})
            else:
                mapping[k] = v
    return mapping


def _dig(obj: dict[str, Any], dotted: str) -> Any:
    cur: Any = obj
    for part in dotted.split("."):
        cur = cur.get(part) if isinstance(cur, dict) else None
    return cur


def vector_literal(vec: list[float]) -> str:
    return "[" + ",".join(f"{x:.8g}" for x in vec) + "]"


def build_row(chunk: dict[str, Any], mapping: dict[str, Any]) -> dict[str, Any]:
    row: dict[str, Any] = {
        mapping["content_column"]: chunk["text"],
        mapping["embedding_column"]: vector_literal(chunk["embedding"]),
        mapping["metadata_column"]: chunk["metadata"],
    }
    row.update(mapping.get("extra_columns", {}))
    for col, path in mapping.get("extra_columns_from_chunk", {}).items():
        row[col] = _dig(chunk, path)
    return row


class SupabaseClient:
    """Minimal PostgREST client. Intentionally has no delete/update methods."""

    def __init__(self, url: str | None = None, key: str | None = None, session: requests.Session | None = None,
                 sleep=time.sleep, max_retries: int = 5):
        self.url = (url or os.environ.get("SUPABASE_URL", "")).rstrip("/")
        self._key = key or os.environ.get("SUPABASE_SERVICE_ROLE_KEY", "")
        if not self.url or not self._key:
            raise RuntimeError("SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY must be set in the environment / local .env")
        self.session, self._sleep, self.max_retries = session or requests.Session(), sleep, max_retries

    def _headers(self, extra: dict[str, str] | None = None) -> dict[str, str]:
        h = {"apikey": self._key, "Authorization": f"Bearer {self._key}", "Content-Type": "application/json"}
        h.update(extra or {})
        return h

    def _call(self, method: str, path: str, *, params=None, body=None, headers=None) -> requests.Response:
        delay = 1.5
        for attempt in range(1, self.max_retries + 1):
            try:
                r = self.session.request(method, f"{self.url}{path}", params=params,
                                         data=json.dumps(body) if body is not None else None,
                                         headers=self._headers(headers), timeout=60)
            except requests.RequestException as exc:
                log.warning("network error (%s), attempt %d", type(exc).__name__, attempt)
                self._sleep(delay + random.random()); delay = min(delay * 2, 30); continue
            if r.status_code in (429, 500, 502, 503, 504):
                self._sleep(float(r.headers.get("Retry-After", delay)) + random.random()); delay = min(delay * 2, 30); continue
            if r.status_code >= 400:
                # status + PostgREST error code only; never the request body (it contains medical text and vectors)
                code = ""
                try:
                    code = r.json().get("code", "")
                except Exception:
                    pass
                raise RuntimeError(f"Supabase {method} {path} failed: HTTP {r.status_code} {code}".strip())
            return r
        raise RuntimeError(f"Supabase {method} {path} failed after retries")

    def get_openapi(self) -> dict[str, Any]:
        return self._call("GET", "/rest/v1/", headers={"Accept": "application/openapi+json"}).json()

    def existing_values(self, table: str, meta_col: str, meta_key: str, values: list[str]) -> set[str]:
        found: set[str] = set()
        for i in range(0, len(values), 40):
            vs = values[i:i + 40]
            quoted = ",".join('"' + v.replace('"', '\\"') + '"' for v in vs)
            r = self._call("GET", f"/rest/v1/{table}", params={
                "select": f"k:{meta_col}->>{meta_key}", f"{meta_col}->>{meta_key}": f"in.({quoted})"})
            found.update(row["k"] for row in r.json() if row.get("k"))
        return found

    def insert_rows(self, table: str, rows: list[dict[str, Any]]) -> None:
        self._call("POST", f"/rest/v1/{table}", body=rows, headers={"Prefer": "return=minimal"})

    def rpc(self, name: str, body: dict[str, Any]) -> Any:
        return self._call("POST", f"/rest/v1/rpc/{name}", body=body).json()


def plan_and_ingest(chunks: list[dict[str, Any]], mapping: dict[str, Any], client: SupabaseClient | None, *,
                    apply: bool = False, batch_size: int = 25) -> dict[str, Any]:
    """chunks must already contain 'embedding'. Returns a plan/result summary."""
    dims = mapping["expected_dimensions"]
    bad = [c["chunk_key"] for c in chunks if len(c.get("embedding", [])) != dims]
    if bad:
        raise ValueError(f"{len(bad)} chunk(s) have the wrong embedding dimension (expected {dims}); first: {bad[0]}")
    table, meta = mapping["table"], mapping["metadata_column"]
    if client is not None:
        present = client.existing_values(table, meta, "kp_chunk_key", [c["chunk_key"] for c in chunks])
        groups = {c["group"] for c in chunks}
        group_rows = client.existing_values(table, meta, "kp_group", sorted(groups))
    else:
        present, group_rows = set(), set()
    new = [c for c in chunks if c["chunk_key"] not in present]
    # A group that already exists in the DB but with a different hash means the source content changed.
    superseded = sorted({c["group"] for c in new if c["group"] in group_rows})
    result = {"mode": "apply" if apply else "dry-run", "database_contacted": client is not None,
              "chunks_in": len(chunks), "already_present_skipped": len(chunks) - len(new), "to_insert": len(new),
              "superseded_groups_review_manually": superseded, "inserted": 0,
              "note": ("Offline dry-run assumes nothing exists yet." if client is None else "")}
    if not apply or client is None:
        return result
    for i in range(0, len(new), batch_size):
        client.insert_rows(table, [build_row(c, mapping) for c in new[i:i + batch_size]])
        result["inserted"] += len(new[i:i + batch_size])
    return result
