-- READ-ONLY. Run in the Supabase SQL editor. Changes nothing.
-- For pgvector columns, atttypmod holds the declared dimension (e.g. 1536).
select c.relname  as table_name,
       a.attname  as column_name,
       format_type(a.atttypid, a.atttypmod) as declared_type,
       a.atttypmod as dimension_if_vector
from pg_attribute a
join pg_class c on c.oid = a.attrelid
join pg_namespace n on n.oid = c.relnamespace
where n.nspname = 'public'
  and c.relname = 'medical_knowledge_chunks'
  and a.attnum > 0 and not a.attisdropped
order by a.attnum;

-- Dimension actually stored in existing rows (should equal the declared dimension):
select vector_dims(embedding) as stored_dims, count(*) as rows
from public.medical_knowledge_chunks
where embedding is not null
group by 1;

-- Row count and how many rows were added by this package (metadata.kp = true):
select count(*) as total_rows,
       count(*) filter (where (metadata->>'kp') = 'true') as mgkp_rows
from public.medical_knowledge_chunks;
