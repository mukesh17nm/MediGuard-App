# OCR evaluation materials (optional)

Nothing in the medicine knowledge pack depends on this folder. Use it only if you want to measure how well your
prescription OCR reads handwriting.

## What is here
- `annotation_schema.json` - fields: medicine name, strength, dose, frequency, duration, diagnosis, plus confidence.
- `synthetic_example.jsonl` - two INVENTED rows that only demonstrate the format and the scripts. They are not
  handwriting, not real prescriptions, and cannot train or validate a production OCR model.
- `metrics.py` - character error rate (CER), word error rate (WER), per-field exact-match accuracy, missed fields,
  fields hallucinated where the prescription has none, and **confident wrong predictions** (wrong but confidence >= 0.90).

Run (Windows): `python -m ocr_eval.metrics ocr_eval\synthetic_example.jsonl`

## Building a real evaluation set (do this properly or not at all)
1. **Consent first.** Written, specific consent from each person (or their guardian) to use their prescription for
   evaluation. Record the consent ID in `consent_reference`; keep the signed forms outside the dataset. Check your
   institution's ethics/privacy rules and local law (in India, the DPDP Act 2023 may apply) before collecting anything.
2. **De-identify before it reaches any shared drive.** Remove patient and prescriber names, addresses, phone numbers,
   ages/DOBs, IDs, clinic letterheads, barcodes/QR codes and signatures. Crop or black out; do not just blur.
   Strip image metadata (EXIF/GPS). Use opaque IDs.
3. **Two independent annotators** transcribe each field without seeing the OCR output. A pharmacist or clinician
   adjudicates disagreements. Mark fields nobody can read as `illegible_fields` rather than guessing.
4. **Hold out a test split** that you never tune on. Report results per field, because medicine name matters more than
   duration.
5. **Report the dangerous error rate**, not just accuracy: confident wrong medicine names and doses.
6. Store images encrypted, restrict access, and set a deletion date.

## Interpreting results
A high CER on a small set says little. Decide in advance what error rate on `medicine_name` and `dose` is acceptable
for a feature that is only ever *assistive*, and keep the app's confirmation step regardless of the score.
