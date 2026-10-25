# Data schema

Formal schema: `schema/medical_record.schema.json` (JSON Schema 2020-12). One JSON object per line in `.jsonl`.

## Rules that matter
- **null means unknown/not retrieved - never "none".** Every content field has an entry in `field_status`:
  `present`, `partial` (source has more than was captured), `derived`, `not_retrieved`, `not_in_source`.
  A null value requires `not_retrieved` or `not_in_source`; a value requires `present`/`partial`/`derived`.
- Empty lists are invalid, and items such as "None", "No known interactions", "N/A" are rejected.
- Every valued field needs an `evidence` entry `{field, source_section}`. `record_id` must end with `source_document_id`.
- `verification_status`: `extracted_unreviewed`, `needs_review` (held back from ingestion by default),
  `clinician_reviewed` (never set by this package), `synthetic_test_only` (skipped unless `--include-synthetic`).
- `review_flags` records known weaknesses (truncated read, repackager label, older label version, strength discrepancy).
- `record_version` increments when you re-curate a record; ingestion refuses changed content without a bump.

## Fields
Identity: `generic_name`, `brand_names` (null unless verified), `active_ingredients`, `strengths`, `dosage_forms`,
`route`. Brand, generic, strength, form and route are separate fields; records are per **label/product**, and
combination products have several ingredients and a different ingredient key.
Content: `therapeutic_uses`, `common_side_effects`, `serious_side_effects`, `emergency_warning_signs`,
`contraindications`, `precautions`, `drug_interactions`, `pregnancy_and_breastfeeding_information`,
`administration_information`, `overdose_information`, `patient_friendly_summary`.
Provenance: `source_name`, `source_url` (API), `citation_url` (human-readable page), `source_document_id`,
`source_section`, `source_updated_at` (label effective date), `source_published_at`, `source_version`, `labeler`,
`retrieved_at`, `license_or_usage_notes`, `country_or_jurisdiction`.

Note: `emergency_warning_signs` is null in all starter records - the labels' wording was not separately captured, and
this package refuses to invent signs.

## Retrieval chunks
One chunk per non-null content field (`mgkp/chunking.py`). Text starts with the medicine, form, strength and source,
and ends with the label sections. `partial` chunks say so. `metadata` carries `kp`, `kp_chunk_key`, `kp_group`,
`ingredient_key`, `citation_url`, `source_updated_at`, `retrieved_at`, `verification_status`.
`kp_chunk_key` = `record_id#field#hash(text)`, which makes ingestion idempotent.
