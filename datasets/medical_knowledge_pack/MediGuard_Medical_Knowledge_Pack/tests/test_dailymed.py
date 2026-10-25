import json

import pytest

from mgkp.dailymed import draft_record, fetch_spl, parse_spl, write_draft
from mgkp.ingest import run_ingest
from mgkp.schema import validate_record


@pytest.fixture(scope="module")
def xml(root):
    return (root / "data" / "fixtures" / "synthetic_spl.xml").read_text(encoding="utf-8")


def test_parse_sections_and_product(xml):
    p = parse_spl(xml)
    assert p["setid"].endswith("0001") and p["version"] == "3" and p["labeler"] == "Synthetic Labs"
    assert {"indications_and_usage", "contraindications", "adverse_reactions"} <= set(p["sections"])
    assert p["products"][0]["routes"] == ["ORAL"] and p["products"][0]["active_ingredients"][0]["strength"] == "10 mg"


def test_draft_is_valid_but_empty_and_held_for_review(xml, tmp_path):
    rec, side = draft_record(parse_spl(xml), "2026-10-20")
    assert validate_record(rec) == []
    assert all(rec[f] is None for f in ("therapeutic_uses", "common_side_effects", "contraindications"))
    assert rec["verification_status"] == "needs_review"
    assert side["suggested_sections_per_field"]["common_side_effects"] == ["adverse_reactions"]
    assert run_ingest([rec], tmp_path / "s.json")["counts"]["uncertain"] == 1


def test_fetch_uses_cache_and_validates_id(tmp_path, xml):
    class R: status_code = 200; text = xml
    class S:
        n = 0
        def get(self, *a, **k): S.n += 1; return R()
    sid = "00000000-0000-4000-8000-000000000001"
    fetch_spl(sid, tmp_path, session=S(), sleep=lambda x: None)
    fetch_spl(sid, tmp_path, session=S(), sleep=lambda x: None)
    assert S.n == 1
    with pytest.raises(ValueError):
        fetch_spl("../../etc/passwd", tmp_path)


def test_fetch_http_error(tmp_path):
    class R: status_code = 503; text = ""
    class S:
        def get(self, *a, **k): return R()
    with pytest.raises(RuntimeError):
        fetch_spl("00000000-0000-4000-8000-000000000002", tmp_path, session=S(), sleep=lambda x: None)


def test_write_draft_files(tmp_path, xml):
    class R: status_code = 200; text = xml
    class S:
        def get(self, *a, **k): return R()
    p = write_draft("00000000-0000-4000-8000-000000000001", tmp_path / "c", tmp_path / "o", "2026-10-20", session=S(), sleep=lambda x: None)
    assert p.exists() and json.loads(p.read_text())["record_id"].endswith("0001")
