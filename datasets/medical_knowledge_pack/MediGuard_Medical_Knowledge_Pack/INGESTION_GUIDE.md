# Ingestion guide

## Adding a DailyMed label
1. Find the set ID: `https://dailymed.nlm.nih.gov/dailymed/services/v2/spls.json?drug_name=<name>` in a browser. Prefer
   the manufacturer's current label over an old or repackager label; check the "published" date.
2. `python -m mgkp fetch-dailymed <setid>` downloads the SPL XML into `data\cache\` (git-ignored, not redistributed)
   and writes `drafts\<setid>.draft.json` + `.curation.json`. The draft has **empty content fields**
   (`needs_review`); the sidecar lists which label sections exist for each field. Needs network access to DailyMed.
3. Read each listed section in the XML. Write a short faithful paraphrase into the field, add
   `evidence: [{field, source_section}]`, set `field_status` (`present` or `partial`), and set
   `verification_status` to `extracted_unreviewed`. Leave anything you did not read as null / `not_retrieved`.
   Fill `review_flags` honestly.
4. Append the finished record to `data\starter\records.jsonl` (or your own file).
5. `python -m mgkp validate --input <file>` then `python -m mgkp ingest-local --input <file>` (dry run).
   Read `reports\ingestion_report.md`: counts for imported / updated / duplicate / invalid / uncertain / skipped, plus
   brand/generic collisions, look-alike names and conflicts.
6. `python -m mgkp ingest-local --input <file> --apply` records accepted records in `state\ingest_state.json`
   (local bookkeeping only; no database is touched).

## Behaviour on re-runs
- Identical content: `duplicate` (no-op). New `record_id`: `imported`.
- Same record, newer source version/date **and** `record_version` incremented: `updated`.
- Same record, changed text but no source change or no version bump: `uncertain` (held for review).
- Incoming source older than stored: `uncertain`.
- Two different documents for the same ingredient/form/strength that disagree on a field: `uncertain`, flagged.
- Nothing is silently overwritten or chosen.

## Expansion plan (suggested order)
1. Curate the most common medicines in your users' prescriptions, from the current reference-labeller label.
2. Capture the sections the starter records are missing (adverse reactions, interactions, populations, overdosage).
3. Have a pharmacist/clinician review and then set `clinician_reviewed` **yourself, with a record of who and when**
   (add a reviewer field to your workflow; the schema leaves room via `review_flags`).
4. Add Indian-market sources only after reading their terms (see `DATA_SOURCES_AND_LICENSES.md`).
5. Add brand names only from a verified source, with a collision check (`ingest-local` reports them).

## Cost note
A real DailyMed label is ~100k+ characters. If you automate extraction with a language model, keep the section text
as input and still require human review; model summaries can omit or alter facts.
