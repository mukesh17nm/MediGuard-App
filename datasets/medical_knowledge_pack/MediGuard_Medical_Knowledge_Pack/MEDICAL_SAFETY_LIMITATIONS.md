# Medical safety limitations

1. **Not clinically reviewed.** All records are `extracted_unreviewed`. Treat them as drafts for pharmacist/clinician review.
2. **Tiny coverage.** 4 medicines from 4 labels. Anything else must get a "not in my data" reply.
3. **Incomplete records.** 11 of 40 content cells are not retrieved, and 7 are partial (the label has more than was
   captured). Metformin and atorvastatin lack common side effects, and metformin's interactions and pregnancy text are
   absent. Absence in the data never means absence in reality.
4. **Paraphrase risk.** Text was condensed from fetched label content by a summarising tool, then written by hand into
   the curation script. Errors are possible. Verify against the cited label before relying on any line.
5. **Label vintage and market.** The atorvastatin label is from 2022 (version 1); its pregnancy/lactation
   contraindications reflect that version and newer atorvastatin labels may differ. Two labels are US repackager labels.
   None is an Indian label.
6. **Drug labels are population-level.** They do not account for an individual's conditions, other medicines, kidney or
   liver function, pregnancy or age. Only a prescriber or pharmacist can.
7. **OCR and handwriting.** Misread names are a main hazard. The guard requires confirmation unless the OCR is exact and
   confident, and still labels the name as read from the prescription. It cannot detect every look-alike pair.
8. **Language-model risk.** The post-check is heuristic. Test with your real model and prompts, red-team it, and keep the
   deterministic fallbacks.
9. **Emergencies.** The app should show emergency guidance for severe symptoms regardless of retrieval. Nothing here
   replaces that.
10. **Software tests are not clinical validation.** The evaluation measures routing and refusal behaviour on synthetic
    prompts, not whether answers are medically right.

Before real users: clinical review of each record, a regulatory/legal review for health-information claims in your
jurisdiction, and a safety review of the full chat flow.
