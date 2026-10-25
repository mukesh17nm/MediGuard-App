# Changelog

## 0.1.0-starter - 2026-10-20
- Initial package: schema, pipeline, Supabase adapter and compatibility checker, embedding script, prescription RAG
  guard, DailyMed draft adapter, evaluation, OCR evaluation tools, documentation.
- Starter dataset: 4 DailyMed labels (metformin Granules India v15; atorvastatin Agnitio v1; amlodipine RemedyRepack v18;
  amoxicillin RemedyRepack v12), all `extracted_unreviewed`.
- Known gaps: sections truncated during retrieval (see each record's `review_flags`); no MedlinePlus, CDSCO or ATC data.
