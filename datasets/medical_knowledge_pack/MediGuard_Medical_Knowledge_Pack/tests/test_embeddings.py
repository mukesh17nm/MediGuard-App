import json

import pytest

from mgkp import EMBEDDING_DIMENSIONS
from mgkp.embeddings import FakeEmbedder, GeminiEmbedder, check_dimensions, embed_chunks, l2_normalize


class Resp:
    def __init__(self, code, body=None, headers=None):
        self.status_code, self._b, self.headers = code, body or {}, headers or {}
    def json(self): return self._b


class Sess:
    def __init__(self, seq): self.seq, self.calls = list(seq), []
    def post(self, url, headers=None, data=None, timeout=None):
        self.calls.append((url, json.loads(data), headers)); return self.seq.pop(0)


def ok(n, dim=EMBEDDING_DIMENSIONS):
    return Resp(200, {"embeddings": [{"values": [0.1] * dim} for _ in range(n)]})


def test_fake_embedder_dimension_is_1536_and_deterministic():
    a, b = FakeEmbedder().embed(["x", "x"])
    assert len(a) == EMBEDDING_DIMENSIONS and a == b
    assert check_dimensions([a]) == []


def test_dimension_check_catches_wrong_size_and_nan():
    assert check_dimensions([[0.0] * 768])
    assert check_dimensions([[float("nan")] * EMBEDDING_DIMENSIONS])


def test_gemini_request_shape_and_normalisation():
    s = Sess([ok(2)])
    e = GeminiEmbedder(api_key="test-key", session=s, sleep=lambda x: None)
    vecs = e.embed(["a", "b"])
    url, body, headers = s.calls[0]
    assert url.endswith(":batchEmbedContents") and headers["x-goog-api-key"] == "test-key"
    assert all(r["outputDimensionality"] == 1536 and r["taskType"] == "RETRIEVAL_DOCUMENT" for r in body["requests"])
    assert abs(sum(x * x for x in vecs[0]) - 1) < 1e-6


def test_retries_on_429_then_succeeds():
    s = Sess([Resp(429, headers={"Retry-After": "0"}), Resp(503), ok(1)])
    waits = []
    e = GeminiEmbedder(api_key="k", session=s, sleep=waits.append)
    assert len(e.embed(["a"])[0]) == 1536 and len(waits) == 2


def test_non_retryable_error_does_not_leak_key_or_body(caplog):
    s = Sess([Resp(400, {"error": "secret-text-echo"})])
    e = GeminiEmbedder(api_key="SUPERSECRET", session=s, sleep=lambda x: None)
    with pytest.raises(RuntimeError) as ei:
        e.embed(["patient text"])
    assert "SUPERSECRET" not in str(ei.value) and "patient text" not in str(ei.value) and "400" in str(ei.value)


def test_missing_key_raises(monkeypatch):
    monkeypatch.delenv("GEMINI_API_KEY", raising=False)
    with pytest.raises(RuntimeError):
        GeminiEmbedder()


def test_embed_chunks_is_resumable(chunks, tmp_path):
    out = tmp_path / "e.jsonl"
    s1 = embed_chunks(chunks[:3], FakeEmbedder(), out, batch_size=2, pause=0)
    s2 = embed_chunks(chunks[:5], FakeEmbedder(), out, batch_size=2, pause=0)
    assert s1["embedded"] == 3 and s2["already_embedded"] == 3 and s2["embedded"] == 2
    keys = [json.loads(l)["chunk_key"] for l in out.read_text().splitlines()]
    assert len(keys) == len(set(keys)) == 5


def test_embed_dry_run_writes_nothing(chunks, tmp_path):
    out = tmp_path / "e.jsonl"
    st = embed_chunks(chunks, FakeEmbedder(), out, dry_run=True)
    assert st["to_embed"] == len(chunks) and not out.exists()


def test_batch_with_wrong_dimension_is_not_written(chunks, tmp_path):
    class Bad(FakeEmbedder):
        def embed(self, texts): return [[0.0] * 10 for _ in texts]
    out = tmp_path / "e.jsonl"
    st = embed_chunks(chunks[:2], Bad(), out, pause=0)
    assert st["failed_batches"] == 1 and (not out.exists() or out.read_text() == "")
