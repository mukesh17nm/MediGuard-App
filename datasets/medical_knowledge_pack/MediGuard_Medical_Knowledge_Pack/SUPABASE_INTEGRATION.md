# Supabase integration (existing `medical_knowledge_chunks` + `match_medical_knowledge`)

I could not inspect your database. Everything below is written to **check** your schema rather than assume it. The
defaults in `config/supabase_mapping.example.json` (column names `content`, `embedding`, `metadata`; RPC parameters
`query_embedding`, `match_count`, `match_threshold`) are guesses.

## 0. Rules this package follows
No automatic schema change. No delete/update/truncate calls (the client class does not have such methods). Insert-only,
idempotent, dry-run by default. Keys come from `.env` or environment variables, are used only in Python on your
computer, and must never be in the Android app or Git.

## 1. Look at your real schema (read-only)
In the Supabase SQL editor run `sql\diagnostics\check_vector_dimension.sql` and `sql\diagnostics\inspect_rpc_definition.sql`.
Confirm: embedding column is `vector(1536)`, stored rows have 1536 dims, and the RPC body does not filter on other
columns (for example a `source` column) that this package would leave empty.

## 2. Configure
```powershell
copy .env.example .env                     # fill in SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY, GEMINI_API_KEY
copy config\supabase_mapping.example.json config\supabase_mapping.json   # edit to match step 1; delete the "_" example keys
python -m mgkp supabase-check --mapping config\supabase_mapping.json
```
`supabase-check` reads your project's PostgREST OpenAPI document and reports missing columns, vector-dimension
mismatches, required columns the adapter would not fill, and RPC parameter mismatches. It exits non-zero on blockers.
Offline demo: `python -m mgkp supabase-check --schema-file data\fixtures\openapi_example.json` (a synthetic fixture,
not your database).

## 3. Embeddings - match your Edge Function
`GEMINI_EMBEDDING_MODEL` and `EMBEDDING_DIMENSIONS` must be **the same model and output dimensionality your chat
function uses to embed the user's query**, or similarity scores are meaningless. The defaults
(`gemini-embedding-001`, 1536) are assumptions; change them to what you actually use. Vectors are L2-normalised
because truncated Gemini embeddings are not unit length.
```powershell
python -m mgkp build-chunks
python -m mgkp embed --dry-run             # shows how many chunks need embedding
python -m mgkp embed                       # batches of 20, retries 429/5xx with backoff, resumable
```
Logs never contain your key or the text being embedded. `--fake` exists only for tests and cannot be ingested.
Gemini free-tier rate limits apply; the script backs off on HTTP 429 and you can simply re-run to resume.

## 4. Ingest (dry-run first)
```powershell
python -m mgkp supabase-ingest                       # offline plan, no DB contact
python -m mgkp supabase-ingest --check-existing      # read-only lookup of rows already present
python -m mgkp supabase-ingest --apply               # inserts only rows not already present
```
Rows carry `metadata.kp = true`, `kp_chunk_key`, `kp_group`, `ingredient_key`, `citation_url`, etc. If a chunk's text
changed for the same record/topic, a **new** row is inserted and the old group is reported under
`superseded_groups_review_manually`; you decide whether to retire the old row (it never deletes).
If your table has extra NOT NULL columns, add them in `extra_columns` / `extra_columns_from_chunk`.

## 5. Verify search
```powershell
python -m mgkp verify-search --query "amlodipine common side effects" --count 5
```
Expect `kp_record_id` in the results for the new rows and plausible similarity scores. Also try questions about a
medicine NOT in the dataset: the guard (not the vector search) is what stops invented answers, so confirm your
Edge Function filters by `ingredient_key` and applies a similarity threshold.
To list rows this package added: `sql\diagnostics\list_rows_added_by_package.sql`.

## 6. Optional migration and rollback
`sql\optional\001_kp_chunk_key_index.sql` adds two expression indexes on `metadata`. It is **not needed** for
correctness and is never run automatically. Roll back with `sql\optional\001_kp_chunk_key_index.rollback.sql`.
No other schema change is proposed. Rolling back **data** is manual: review rows from the listing query and delete only
those you choose, preferably after a backup.

## 7. Edge Function changes (yours to make)
Pass the prescription context with each turn; resolve identity before retrieval; filter retrieval by `ingredient_key`;
build the two-block prompt and use the fallback replies when evidence is missing; render `citation_url` as links.
Details: `docs\PRESCRIPTION_CHAT_WORKFLOW.md`. Keep the Gemini and service-role keys as Edge Function secrets only.
