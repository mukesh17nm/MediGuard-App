import json
from pathlib import Path

import pytest

from mgkp.compat import analyze_openapi
from mgkp.embeddings import FakeEmbedder
from mgkp.supabase_adapter import SupabaseClient, build_row, load_mapping, plan_and_ingest, vector_literal

FIX = Path(__file__).resolve().parent.parent / "data" / "fixtures"


@pytest.fixture()
def embedded(chunks):
    e = FakeEmbedder()
    sub = chunks[:6]
    return [{**c, "embedding": v} for c, v in zip(sub, e.embed([c["text"] for c in sub]))]


class FakeClient:
    def __init__(self, present=(), groups=()):
        self.present, self.groups, self.inserted = set(present), set(groups), []
    def existing_values(self, table, col, key, values):
        pool = self.present if key == "kp_chunk_key" else self.groups
        return {v for v in values if v in pool}
    def insert_rows(self, table, rows): self.inserted += rows


def test_client_has_no_delete_or_update_methods():
    names = {n for n in dir(SupabaseClient) if not n.startswith("_")}
    assert not {n for n in names if any(w in n.lower() for w in ("delete", "remove", "truncate", "update", "drop", "upsert"))}


def test_dry_run_offline_needs_no_credentials(embedded):
    res = plan_and_ingest(embedded, load_mapping(), None, apply=False)
    assert res["mode"] == "dry-run" and res["database_contacted"] is False and res["to_insert"] == len(embedded) and res["inserted"] == 0


def test_dry_run_with_client_never_inserts(embedded):
    fc = FakeClient()
    res = plan_and_ingest(embedded, load_mapping(), fc, apply=False)
    assert fc.inserted == [] and res["inserted"] == 0


def test_apply_is_idempotent(embedded):
    fc = FakeClient(present={c["chunk_key"] for c in embedded[:2]})
    res = plan_and_ingest(embedded, load_mapping(), fc, apply=True, batch_size=2)
    assert res["already_present_skipped"] == 2 and res["inserted"] == len(embedded) - 2 and len(fc.inserted) == res["inserted"]


def test_changed_chunk_inserts_new_row_and_reports_old_for_manual_retirement(embedded):
    c = embedded[0]
    fc = FakeClient(groups={c["group"]})  # same group exists with a different hash
    res = plan_and_ingest([c], load_mapping(), fc, apply=True)
    assert res["superseded_groups_review_manually"] == [c["group"]] and res["inserted"] == 1


def test_wrong_dimension_blocks_whole_import(embedded):
    embedded[0] = {**embedded[0], "embedding": [0.0] * 768}
    with pytest.raises(ValueError):
        plan_and_ingest(embedded, load_mapping(), FakeClient(), apply=True)


def test_row_shape_and_comment_keys_are_not_columns(embedded, tmp_path):
    m = tmp_path / "m.json"
    m.write_text(json.dumps({"extra_columns": {"_note": "x", "source": "mgkp"}}))
    row = build_row(embedded[0], load_mapping(m))
    assert set(row) == {"content", "embedding", "metadata", "source"}
    assert row["embedding"].startswith("[") and row["metadata"]["kp"] is True


def test_vector_literal_roundtrip_length():
    assert vector_literal([0.5, 0.25]) == "[0.5,0.25]"


def test_missing_credentials_raise(monkeypatch):
    monkeypatch.delenv("SUPABASE_URL", raising=False); monkeypatch.delenv("SUPABASE_SERVICE_ROLE_KEY", raising=False)
    with pytest.raises(RuntimeError):
        SupabaseClient()


def test_error_message_does_not_leak_body_or_key():
    class R:
        status_code = 400; headers = {}
        def json(self): return {"code": "22000", "message": "secret medical text"}
    class S:
        def request(self, *a, **k): return R()
    c = SupabaseClient("https://x.supabase.co", "KEY123", session=S(), sleep=lambda x: None)
    with pytest.raises(RuntimeError) as ei:
        c.insert_rows("t", [{"content": "patient text"}])
    assert "KEY123" not in str(ei.value) and "patient text" not in str(ei.value) and "22000" in str(ei.value)


def test_compat_ok_on_matching_schema():
    f = analyze_openapi(json.loads((FIX / "openapi_example.json").read_text()), load_mapping())
    assert not [x for x in f if x["level"] == "error"]


def test_compat_detects_dimension_mismatch_missing_column_and_required_columns():
    spec = json.loads((FIX / "openapi_example.json").read_text())
    t = spec["definitions"]["medical_knowledge_chunks"]
    t["properties"]["embedding"]["format"] = "extensions.vector(768)"
    t["required"].append("title")
    t["properties"]["title"] = {"type": "string"}
    del t["properties"]["metadata"]
    msgs = " | ".join(x["message"] for x in analyze_openapi(spec, load_mapping()) if x["level"] == "error")
    assert "vector(768)" in msgs and "metadata" in msgs and "title" in msgs


def test_compat_missing_table_and_rpc():
    assert analyze_openapi({"definitions": {}}, load_mapping())[0]["level"] == "error"
    spec = json.loads((FIX / "openapi_example.json").read_text()); spec["paths"] = {}
    assert any("RPC" in x["message"] and x["level"] == "error" for x in analyze_openapi(spec, load_mapping()))
