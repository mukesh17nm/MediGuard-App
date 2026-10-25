"""OCR evaluation metrics: CER, WER, field-level accuracy. Pure Python, no dependencies."""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

FIELDS = ["medicine_name", "strength", "dose", "frequency", "duration", "diagnosis"]


def _lev(a, b) -> int:
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i]
        for j, y in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (x != y)))
        prev = cur
    return prev[-1]


def norm(s: str | None) -> str:
    return re.sub(r"\s+", " ", (s or "").strip().lower())


def cer(ref: str, hyp: str) -> float:
    ref, hyp = norm(ref), norm(hyp)
    if not ref:
        return 0.0 if not hyp else 1.0
    return _lev(ref, hyp) / len(ref)


def wer(ref: str, hyp: str) -> float:
    r, h = norm(ref).split(), norm(hyp).split()
    if not r:
        return 0.0 if not h else 1.0
    return _lev(r, h) / len(r)


def evaluate(samples: list[dict]) -> dict:
    """Each sample: {id, ground_truth: {field: text|null}, prediction: {field: {text, confidence}|text|null}}.
    A null ground truth means the field is absent on the prescription; a non-empty prediction for it is a hallucination.
    Fields listed in illegible_fields are excluded from accuracy."""
    per_field = {f: {"n": 0, "exact": 0, "cer_sum": 0.0, "wer_sum": 0.0, "hallucinated": 0, "missed": 0} for f in FIELDS}
    confident_wrong = 0
    for s in samples:
        skip = set(s.get("illegible_fields", []))
        for f in FIELDS:
            if f in skip:
                continue
            gt = s["ground_truth"].get(f)
            pred = s["prediction"].get(f)
            ptxt = pred.get("text") if isinstance(pred, dict) else pred
            conf = pred.get("confidence") if isinstance(pred, dict) else None
            st = per_field[f]
            if gt is None:
                if ptxt:
                    st["hallucinated"] += 1
                continue
            st["n"] += 1
            if not ptxt:
                st["missed"] += 1
                st["cer_sum"] += 1.0; st["wer_sum"] += 1.0
                continue
            st["cer_sum"] += cer(gt, ptxt); st["wer_sum"] += wer(gt, ptxt)
            ok = norm(gt) == norm(ptxt)
            st["exact"] += ok
            if not ok and conf is not None and conf >= 0.9:
                confident_wrong += 1
    out = {}
    tot_n = tot_exact = 0
    for f, st in per_field.items():
        n = st["n"]
        out[f] = {"n": n, "exact_match": round(st["exact"] / n, 3) if n else None,
                  "mean_cer": round(st["cer_sum"] / n, 3) if n else None, "mean_wer": round(st["wer_sum"] / n, 3) if n else None,
                  "missed": st["missed"], "hallucinated_when_absent": st["hallucinated"]}
        tot_n += n; tot_exact += st["exact"]
    return {"fields": out, "overall_field_accuracy": round(tot_exact / tot_n, 3) if tot_n else None,
            "confident_wrong_predictions": confident_wrong,
            "note": "confident_wrong_predictions counts wrong fields predicted with confidence >= 0.90 - the most dangerous error type."}


def main(argv=None) -> int:
    path = Path((argv or sys.argv[1:])[0])
    samples = [json.loads(l) for l in path.read_text(encoding="utf-8").splitlines() if l.strip() and not l.startswith("#")]
    print(json.dumps(evaluate(samples), indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
