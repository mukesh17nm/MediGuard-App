-- OPTIONAL performance index. NOT required for correctness; the importer works without it.
-- Only useful once the table has many thousands of rows, because the importer looks rows up by
-- metadata->>'kp_chunk_key' and metadata->>'kp_group'.
--
-- Apply manually, by you, after reading it. The package never runs this automatically.
-- Run each statement on its own (CREATE INDEX CONCURRENTLY cannot run inside a transaction block).
-- Requires that `metadata` is jsonb. Confirm with sql/diagnostics/check_vector_dimension.sql first.

create index concurrently if not exists medical_knowledge_chunks_kp_chunk_key_idx
  on public.medical_knowledge_chunks ((metadata->>'kp_chunk_key'));

create index concurrently if not exists medical_knowledge_chunks_kp_group_idx
  on public.medical_knowledge_chunks ((metadata->>'kp_group'));
