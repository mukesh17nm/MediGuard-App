# MediGuard Medical Knowledge Pack

A **starter** pack: a small, source-traceable medicine dataset plus the tooling to validate, expand, embed and load it
into your existing MediGuard Supabase RAG tables **without changing your schema or deleting anything**.

> This is not a comprehensive medical database and no record has been reviewed by a clinician.
> Passing the software tests does not establish clinical safety. See `MEDICAL_SAFETY_LIMITATIONS.md`.

## What is in the box
| Item | Details |
|---|---|
| `data/starter/records.jsonl` | **4 records** (metformin, atorvastatin, amlodipine, amoxicillin), each from one specific DailyMed SPL label, retrieved 2026-10-20. Paraphrased, section-cited, `extracted_unreviewed`. Some fields are null because they were not retrieved. |
| `mgkp/` | Python package: schema validation, normalisation, dedupe/collision/conflict detection, chunking, Gemini embeddings (batching/retry), insert-only Supabase adapter, read-only compatibility checker, DailyMed SPL fetch/parse, prescription RAG guard, evaluation. |
| `schema/`, `sql/` | JSON Schema; read-only diagnostics SQL; one OPTIONAL index migration with rollback. |
| `tests/`, `ocr_eval/tests/` | 103 tests. |
| `data/eval/eval_questions.jsonl` | 16 **synthetic** chat cases (evidence pointers and expected behaviours only). |
| `ocr_eval/` | Optional OCR metrics (CER/WER/field accuracy) and annotation guide. Not needed for the knowledge base. |

## What it does NOT contain
No bulk download of DailyMed, MedlinePlus, CDSCO or WHO ATC. No MedlinePlus drug text (ASHP-copyrighted). No CDSCO or
ATC records (see `DATA_SOURCES_AND_LICENSES.md`). No brand-name data. No patient data. No keys.

## Quick start (Windows, Python 3.11+)
```powershell
powershell -ExecutionPolicy Bypass -File .\setup_windows.ps1
.\.venv\Scripts\Activate.ps1
python -m pytest                       # all offline
python -m mgkp validate                # schema + provenance
python -m mgkp ingest-local            # DRY RUN, writes reports\ingestion_report.md
python -m mgkp build-chunks            # build\chunks.jsonl
python -m mgkp eval                    # local synthetic evaluation
```
No Supabase or Gemini credentials are needed for any of the above. For loading into Supabase see
`SUPABASE_INTEGRATION.md`; for adding records see `INGESTION_GUIDE.md`.

## Safe-by-default behaviours
Dry-run is the default; the Supabase client has no delete/update methods; unknown stays `null`; changed/outdated/
conflicting records are flagged, never silently chosen; fake test embeddings are refused for real ingestion.
