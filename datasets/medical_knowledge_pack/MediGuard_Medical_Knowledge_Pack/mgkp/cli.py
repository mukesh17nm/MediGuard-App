"""Command line: python -m mgkp <command> --help"""
from __future__ import annotations

import argparse
import json
import logging
import sys
from datetime import date
from pathlib import Path

from . import EMBEDDING_DIMENSIONS
from .chunking import chunk_records, write_jsonl
from .compat import analyze_openapi, summarize
from .embeddings import FakeEmbedder, GeminiEmbedder, embed_chunks
from .ingest import report_markdown, run_ingest
from .schema import load_jsonl, validate_many
from .supabase_adapter import SupabaseClient, load_mapping, plan_and_ingest

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_RECORDS = ROOT / "data" / "starter" / "records.jsonl"


def _load_env() -> None:
    try:
        from dotenv import load_dotenv
        load_dotenv(ROOT / ".env")
    except ImportError:
        pass


def cmd_validate(a) -> int:
    recs = load_jsonl(a.input)
    bad = validate_many(recs)
    for i, errs in bad.items():
        print(f"record {i} ({recs[i].get('record_id', '?')}):")
        for e in errs:
            print("   -", e)
    print(f"{len(recs) - len(bad)}/{len(recs)} records valid")
    return 1 if bad else 0


def cmd_ingest_local(a) -> int:
    recs = load_jsonl(a.input)
    rep = run_ingest(recs, a.state, dry_run=not a.apply, include_needs_review=a.include_needs_review,
                     include_synthetic=a.include_synthetic)
    out = Path(a.report_dir)
    out.mkdir(parents=True, exist_ok=True)
    (out / "ingestion_report.json").write_text(json.dumps(rep, indent=2), encoding="utf-8")
    (out / "ingestion_report.md").write_text(report_markdown(rep), encoding="utf-8")
    print(report_markdown(rep))
    return 0


def cmd_chunks(a) -> int:
    recs = [r for r in load_jsonl(a.input) if not validate_many([r])]
    n = write_jsonl(a.output, chunk_records(recs))
    print(f"wrote {n} chunks -> {a.output}")
    return 0


def cmd_embed(a) -> int:
    _load_env()
    chunks = load_jsonl(a.chunks)
    emb = FakeEmbedder() if a.fake else GeminiEmbedder()
    if a.fake:
        print("WARNING: --fake embeddings carry no meaning. Never ingest them into the real table.")
    stats = embed_chunks(chunks, emb, a.output, batch_size=a.batch_size, dry_run=a.dry_run)
    print(json.dumps({**stats, "model": emb.model, "dimensions": emb.dimensions}, indent=2))
    return 1 if stats["failed_batches"] else 0


def cmd_supabase_check(a) -> int:
    _load_env()
    mapping = load_mapping(a.mapping)
    spec = json.loads(Path(a.schema_file).read_text(encoding="utf-8")) if a.schema_file else SupabaseClient().get_openapi()
    findings = analyze_openapi(spec, mapping)
    print(summarize(findings))
    return 1 if any(f["level"] == "error" for f in findings) else 0


def cmd_supabase_ingest(a) -> int:
    _load_env()
    mapping = load_mapping(a.mapping)
    chunks = load_jsonl(a.embedded)
    if any(c.get("embedding_model") == "fake-hash-embedder" for c in chunks) and a.apply:
        print("Refusing: file contains FAKE embeddings.")
        return 2
    client = SupabaseClient() if (a.apply or a.check_existing) else None
    res = plan_and_ingest(chunks, mapping, client, apply=a.apply)
    print(json.dumps(res, indent=2))
    return 0


def cmd_verify_search(a) -> int:
    _load_env()
    mapping = load_mapping(a.mapping)
    emb = GeminiEmbedder()
    vec = emb.embed([a.query])[0]
    assert len(vec) == mapping["expected_dimensions"], "query embedding dimension mismatch"
    rpc = mapping["rpc"]
    body = {rpc["embedding_param"]: "[" + ",".join(f"{x:.8g}" for x in vec) + "]", rpc["count_param"]: a.count}
    if a.threshold is not None:
        body[rpc["threshold_param"]] = a.threshold
    rows = SupabaseClient().rpc(rpc["name"], body)
    for r in rows:
        meta = r.get(mapping["metadata_column"]) or {}
        print(f"{r.get('similarity', '?')}\t{meta.get('kp_record_id', '(not from this package)')}\t{str(r.get(mapping['content_column']))[:90]!r}")
    return 0


def cmd_fetch_dailymed(a) -> int:
    from .dailymed import write_draft
    _load_env()
    for sid in a.setid:
        p = write_draft(sid, ROOT / "data" / "cache", a.out, date.today().isoformat())
        print("draft written:", p)
    return 0


def cmd_eval(a) -> int:
    from .evaluation import run_eval
    rep = run_eval(load_jsonl(a.records), load_jsonl(a.questions))
    print(json.dumps(rep, indent=2))
    return 0


def main(argv: list[str] | None = None) -> int:
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(name)s: %(message)s")
    p = argparse.ArgumentParser(prog="mgkp", description="MediGuard Medical Knowledge Pack tools")
    sub = p.add_subparsers(dest="cmd", required=True)

    s = sub.add_parser("validate", help="schema + provenance validation (no network)")
    s.add_argument("--input", default=str(DEFAULT_RECORDS)); s.set_defaults(fn=cmd_validate)

    s = sub.add_parser("ingest-local", help="validate/dedupe/conflict-check and write a report (dry-run unless --apply)")
    s.add_argument("--input", default=str(DEFAULT_RECORDS)); s.add_argument("--state", default=str(ROOT / "state" / "ingest_state.json"))
    s.add_argument("--report-dir", default=str(ROOT / "reports")); s.add_argument("--apply", action="store_true", help="record accepted records in the local state file")
    s.add_argument("--include-needs-review", action="store_true"); s.add_argument("--include-synthetic", action="store_true")
    s.set_defaults(fn=cmd_ingest_local)

    s = sub.add_parser("build-chunks", help="records -> retrieval chunks")
    s.add_argument("--input", default=str(DEFAULT_RECORDS)); s.add_argument("--output", default=str(ROOT / "build" / "chunks.jsonl"))
    s.set_defaults(fn=cmd_chunks)

    s = sub.add_parser("embed", help="generate embeddings (needs GEMINI_API_KEY unless --fake)")
    s.add_argument("--chunks", default=str(ROOT / "build" / "chunks.jsonl")); s.add_argument("--output", default=str(ROOT / "build" / "chunks_embedded.jsonl"))
    s.add_argument("--batch-size", type=int, default=20); s.add_argument("--dry-run", action="store_true"); s.add_argument("--fake", action="store_true")
    s.set_defaults(fn=cmd_embed)

    s = sub.add_parser("supabase-check", help="read-only compatibility check of table + RPC")
    s.add_argument("--mapping"); s.add_argument("--schema-file", help="saved OpenAPI JSON; omit to query your project")
    s.set_defaults(fn=cmd_supabase_check)

    s = sub.add_parser("supabase-ingest", help="insert-only ingestion of embedded chunks (dry-run unless --apply)")
    s.add_argument("--embedded", default=str(ROOT / "build" / "chunks_embedded.jsonl")); s.add_argument("--mapping")
    s.add_argument("--apply", action="store_true"); s.add_argument("--check-existing", action="store_true", help="read-only lookup of existing rows during a dry-run")
    s.set_defaults(fn=cmd_supabase_ingest)

    s = sub.add_parser("verify-search", help="embed a query and call the RPC to eyeball results")
    s.add_argument("--query", required=True); s.add_argument("--mapping"); s.add_argument("--count", type=int, default=5)
    s.add_argument("--threshold", type=float); s.set_defaults(fn=cmd_verify_search)

    s = sub.add_parser("fetch-dailymed", help="download SPL XML to local cache and write DRAFT records for curation")
    s.add_argument("setid", nargs="+"); s.add_argument("--out", default=str(ROOT / "drafts")); s.set_defaults(fn=cmd_fetch_dailymed)

    s = sub.add_parser("eval", help="local retrieval / guard evaluation on the synthetic question set")
    s.add_argument("--records", default=str(DEFAULT_RECORDS)); s.add_argument("--questions", default=str(ROOT / "data" / "eval" / "eval_questions.jsonl"))
    s.set_defaults(fn=cmd_eval)

    a = p.parse_args(argv)
    try:
        return a.fn(a)
    except RuntimeError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
