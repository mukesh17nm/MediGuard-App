-- READ-ONLY. Shows the real body of match_medical_knowledge so you can confirm what it filters on
-- (extra columns, metadata filters, similarity operator) before adding rows.
select p.proname,
       pg_get_function_identity_arguments(p.oid) as arguments,
       pg_get_functiondef(p.oid) as definition
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public' and p.proname = 'match_medical_knowledge';
