-- READ-ONLY. Lists rows this package inserted (metadata.kp = true), so you can inspect or,
-- if YOU decide to, retire them by hand. The package itself never deletes rows.
select id,
       metadata->>'kp_record_id' as record_id,
       metadata->>'kp_topic'     as topic,
       metadata->>'kp_chunk_key' as chunk_key,
       metadata->>'source_updated_at' as source_updated_at,
       left(content, 80) as content_preview
from public.medical_knowledge_chunks
where (metadata->>'kp') = 'true'
order by metadata->>'kp_record_id', metadata->>'kp_topic';
