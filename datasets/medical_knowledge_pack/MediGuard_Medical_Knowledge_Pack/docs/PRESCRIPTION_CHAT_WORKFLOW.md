# Prescription chat workflow (guidance + reference code)

Reference implementation: `mgkp/rag_guard.py` (Python). Port the logic to your Supabase Edge Function (TypeScript);
the tests in `tests/test_rag_guard.py` describe the behaviour to preserve.

## Turn flow
1. **Inputs:** the user's question + the selected prescription's extracted items (name, confidence, legibility,
   strength, dose, frequency, duration). Persist these server-side per chat session and send them with every turn, so
   follow-ups ("Does it interact with anything?") keep the context.
2. **Resolve the target medicine.** A medicine named in the question wins; "it/this" uses the active item; with
   several items and no clear target, ask which one.
3. **Decide identity status** (`resolve_identity`):
   - `CONFIRMED` - the user typed/confirmed the name.
   - `OCR_HIGH_CONFIDENCE` - exact dataset match, OCR confidence >= 0.90, and no look-alike candidate. Still labelled
     "as read from the prescription".
   - `NEEDS_CONFIRMATION` - low confidence, non-exact match, or similar to several medicines.
   - `UNREADABLE` - the name could not be read.
   Reference retrieval runs only for the first two statuses. Otherwise the reply asks for confirmation.
4. **Retrieve** chunks filtered by ingredient key and detected topic (in production: your `match_medical_knowledge`
   RPC plus a metadata filter on `ingredient_key`, so a similar-sounding medicine can never be returned).
5. **Build the prompt** with two separated blocks: `FROM THE PRESCRIPTION` (OCR, unverified) and
   `FROM MEDICAL REFERENCES` (numbered, each with its link). Topics with no data are listed as `NOT AVAILABLE`.
6. **If evidence is insufficient, do not call the model.** Return `plan.fallback_reply()`.
7. **Post-check** the model's answer with `check_answer()` and regenerate or fall back on violations.
   It is a heuristic safety net (regex-level), not proof of correctness.

## Images
Do not assume a local file path is visible to the model. Either (a) send the image bytes to a backend that calls an
image-capable model, or (b) rely on text extracted on-device. Either way the extracted fields enter the prompt only as
unverified OCR text.

## Answer format
Short headings (Use, Common side effects, Serious warnings, Precautions, Interactions), simple bullets, citations as
`[1]` linking to the DailyMed label page, and a closing line asking the user to verify with a doctor or pharmacist.
Serious-warning text comes only from retrieved evidence; do not add emergency signs the label did not list.

## Not allowed
Inventing a diagnosis, medicine, dose, frequency, duration or plan; advising to start, stop, skip or change a medicine;
treating "not retrieved" as "none".

## Known limits of the guard
- The medicine catalogue holds 4 starter medicines. Anything else is `not in dataset` and gets a referral reply.
- Look-alike detection is character-similarity based and misses some pairs (for example tramadol/trazodone score
  below the threshold). Keep the user-confirmation step.
- `check_answer` is regex-based and can miss paraphrased violations.
