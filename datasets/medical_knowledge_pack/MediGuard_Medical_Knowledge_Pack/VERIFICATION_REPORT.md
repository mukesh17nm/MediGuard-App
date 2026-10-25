# Verification report (build time, 2026-10-20/21)

| Check | Result |
|---|---|
| Unit/validation tests (`python -m pytest`) | 103 passed, 0 failed (Python 3.13 in build sandbox; target is 3.11+) |
| `python -m mgkp validate` | 4/4 records valid |
| Ingestion dry run on starter records | imported 4, updated 0, duplicate 0, invalid 0, uncertain 0, skipped 0; all 4 carry review flags |
| Synthetic chat evaluation (`python -m mgkp eval`) | 16/16 behaviour cases; expected evidence recall 10/10; top-1 10/10 (LEXICAL retriever, synthetic cases) |
| Dataset coverage | 4 records, 29 chunks; of 40 content cells: 22 present, 7 partial, 11 not retrieved (72.5% with some content) |
| Required files present | yes |
| Non-synthetic records with provenance | 4/4 (document ID, citation URL, section evidence, retrieval date) |
| Secret / email-like string scan | no hits |

Not verified: Supabase connectivity, Gemini embeddings, vector search quality, behaviour against your real table/RPC,
clinical accuracy, Windows execution (built and tested on Linux).
These need your credentials, network access or a clinician.
