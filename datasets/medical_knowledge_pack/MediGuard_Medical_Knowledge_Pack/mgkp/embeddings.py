"""Embedding generation: Gemini REST (real) or a deterministic fake (offline tests only).

Secrets come from the environment (GEMINI_API_KEY). Keys are never logged, and request bodies are not logged.
The model and dimension must match what your existing Edge Function uses for query embeddings.
"""
from __future__ import annotations

import hashlib
import json
import logging
import math
import os
import random
import time
from pathlib import Path
from typing import Any, Iterable, Protocol

import requests

from . import EMBEDDING_DIMENSIONS

log = logging.getLogger("mgkp.embeddings")
API_ROOT = "https://generativelanguage.googleapis.com/v1beta"


class Embedder(Protocol):
    dimensions: int
    model: str

    def embed(self, texts: list[str]) -> list[list[float]]: ...


def l2_normalize(vec: list[float]) -> list[float]:
    n = math.sqrt(sum(x * x for x in vec))
    return [x / n for x in vec] if n else vec


class FakeEmbedder:
    """Deterministic hash-based vectors. For plumbing tests ONLY - carries no semantic meaning."""
    model = "fake-hash-embedder"

    def __init__(self, dimensions: int = EMBEDDING_DIMENSIONS):
        self.dimensions = dimensions

    def embed(self, texts: list[str]) -> list[list[float]]:
        out = []
        for t in texts:
            rng = random.Random(int(hashlib.sha256(t.encode()).hexdigest(), 16))
            out.append(l2_normalize([rng.uniform(-1, 1) for _ in range(self.dimensions)]))
        return out


class GeminiEmbedder:
    def __init__(self, api_key: str | None = None, model: str | None = None, dimensions: int | None = None,
                 max_retries: int = 6, session: requests.Session | None = None, sleep=time.sleep):
        self.api_key = api_key or os.environ.get("GEMINI_API_KEY", "")
        if not self.api_key:
            raise RuntimeError("GEMINI_API_KEY is not set (use an environment variable or a local .env file).")
        self.model = model or os.environ.get("GEMINI_EMBEDDING_MODEL", "gemini-embedding-001")
        self.dimensions = int(dimensions or os.environ.get("EMBEDDING_DIMENSIONS", EMBEDDING_DIMENSIONS))
        self.max_retries, self.session, self._sleep = max_retries, session or requests.Session(), sleep

    def _post(self, payload: dict[str, Any]) -> dict[str, Any]:
        url = f"{API_ROOT}/models/{self.model}:batchEmbedContents"
        delay = 2.0
        for attempt in range(1, self.max_retries + 1):
            try:
                resp = self.session.post(url, headers={"x-goog-api-key": self.api_key, "Content-Type": "application/json"},
                                         data=json.dumps(payload), timeout=60)
            except requests.RequestException as exc:
                log.warning("network error (attempt %d/%d): %s", attempt, self.max_retries, type(exc).__name__)
                self._sleep(delay + random.random()); delay = min(delay * 2, 60); continue
            if resp.status_code == 200:
                return resp.json()
            if resp.status_code in (429, 500, 502, 503, 504):
                wait = float(resp.headers.get("Retry-After", delay))
                log.warning("HTTP %d (attempt %d/%d); waiting %.1fs", resp.status_code, attempt, self.max_retries, wait)
                self._sleep(wait + random.random()); delay = min(delay * 2, 60); continue
            # Non-retryable: report status only (response may echo content; do not log body)
            raise RuntimeError(f"Embedding request failed with HTTP {resp.status_code}")
        raise RuntimeError("Embedding request failed after retries")

    def embed(self, texts: list[str]) -> list[list[float]]:
        payload = {"requests": [{
            "model": f"models/{self.model}", "content": {"parts": [{"text": t}]},
            "taskType": "RETRIEVAL_DOCUMENT", "outputDimensionality": self.dimensions} for t in texts]}
        data = self._post(payload)
        vecs = [e["values"] for e in data.get("embeddings", [])]
        if len(vecs) != len(texts):
            raise RuntimeError(f"expected {len(texts)} embeddings, got {len(vecs)}")
        # Truncated-dimension Gemini embeddings are not unit length; normalise for cosine search.
        return [l2_normalize(v) for v in vecs]


def check_dimensions(vectors: Iterable[list[float]], expected: int = EMBEDDING_DIMENSIONS) -> list[str]:
    errs = []
    for i, v in enumerate(vectors):
        if len(v) != expected:
            errs.append(f"vector {i}: {len(v)} dims, expected {expected}")
        elif any((not isinstance(x, (int, float))) or math.isnan(x) or math.isinf(x) for x in v):
            errs.append(f"vector {i}: contains non-finite or non-numeric values")
    return errs


def embed_chunks(chunks: list[dict[str, Any]], embedder: Embedder, out_path: str | Path, *, batch_size: int = 20,
                 dry_run: bool = False, pause: float = 0.5) -> dict[str, int]:
    """Resumable: chunk_keys already present in out_path are skipped (idempotent)."""
    out_path = Path(out_path)
    done: set[str] = set()
    if out_path.exists():
        with out_path.open(encoding="utf-8") as fh:
            done = {json.loads(l)["chunk_key"] for l in fh if l.strip()}
    todo = [c for c in chunks if c["chunk_key"] not in done]
    stats = {"total": len(chunks), "already_embedded": len(done & {c["chunk_key"] for c in chunks}),
             "to_embed": len(todo), "embedded": 0, "failed_batches": 0}
    if dry_run:
        return stats
    out_path.parent.mkdir(parents=True, exist_ok=True)
    with out_path.open("a", encoding="utf-8", newline="\n") as fh:
        for s in range(0, len(todo), batch_size):
            batch = todo[s:s + batch_size]
            try:
                vecs = embedder.embed([c["text"] for c in batch])
                problems = check_dimensions(vecs, embedder.dimensions)
                if problems:
                    raise RuntimeError("; ".join(problems[:3]))
            except Exception as exc:  # safe log: no text, no key
                log.error("batch %d failed: %s", s // batch_size, str(exc)[:200])
                stats["failed_batches"] += 1
                continue
            for c, v in zip(batch, vecs):
                fh.write(json.dumps({**c, "embedding": v, "embedding_model": embedder.model,
                                     "embedding_dimensions": len(v)}) + "\n")
            fh.flush()
            stats["embedded"] += len(batch)
            time.sleep(pause)
    return stats
