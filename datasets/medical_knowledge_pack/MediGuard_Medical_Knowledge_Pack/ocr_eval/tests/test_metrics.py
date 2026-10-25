import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from ocr_eval.metrics import cer, evaluate, wer  # noqa: E402

HERE = Path(__file__).resolve().parents[1]


def test_cer_wer_basics():
    assert cer("abcd", "abcd") == 0 and cer("abcd", "abed") == 0.25 and cer("", "x") == 1.0
    assert wer("take one tablet", "take two tablet") == 1 / 3 and wer("a b", "") == 1.0


def test_case_and_whitespace_ignored():
    assert cer("Twice  Daily", "twice daily") == 0


def test_synthetic_example_scores():
    rows = [json.loads(l) for l in (HERE / "synthetic_example.jsonl").read_text().splitlines()]
    assert all(r["synthetic"] for r in rows)
    r = evaluate(rows)
    assert r["fields"]["strength"]["exact_match"] == 1.0
    assert r["fields"]["medicine_name"]["exact_match"] == 0.5
    assert r["fields"]["dose"]["missed"] == 1
    assert r["fields"]["duration"]["hallucinated_when_absent"] == 1
    assert r["confident_wrong_predictions"] == 1   # frequency 'once daily' @0.92


def test_illegible_fields_excluded():
    row = {"ground_truth": {"medicine_name": "x"}, "prediction": {"medicine_name": "y"}, "illegible_fields": ["medicine_name"]}
    assert evaluate([row])["fields"]["medicine_name"]["n"] == 0


def test_annotation_schema_valid_json():
    json.loads((HERE / "annotation_schema.json").read_text())
