-- Rollback for sql/optional/001_kp_chunk_key_index.sql. Drops only the two indexes created there.
-- Touches no table data. Run each statement on its own.

drop index concurrently if exists public.medical_knowledge_chunks_kp_chunk_key_idx;
drop index concurrently if exists public.medical_knowledge_chunks_kp_group_idx;
