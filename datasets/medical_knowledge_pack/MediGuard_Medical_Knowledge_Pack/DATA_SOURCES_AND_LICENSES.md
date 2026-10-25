# Data sources and licences

Checked on 2026-10-20 with a web-fetch tool (not legal advice). The build environment's shell could not reach any of
these sites, so all retrieval went through a page-summarising fetch tool. That is why records are paraphrases and why
some label sections were not retrieved.

| Source | Used in starter data? | Access findings | Redistribution / attribution |
|---|---|---|---|
| **DailyMed** (NLM) <https://dailymed.nlm.nih.gov/dailymed/> | **Yes** - 4 labels | Public GET web service v2 (`/services/v2/spls/{setid}.xml`). The web-services page states only that GET is supported; it gave no terms or rate limits. | No reuse terms were found on the pages read; the NLM copyright page was **not** read. Records are short paraphrases with citation. Confirm NLM/FDA terms before redistributing outside your own app. Be polite: the adapter caches and waits 1 s between requests. |
| **MedlinePlus** <https://medlineplus.gov/druginformation.html> | **No** | Drug pages are reachable. | NLM's content-use page states MedlinePlus **drug monographs are ASHP-copyrighted** and need the owner's written permission to reproduce. Health-topic summaries are public domain (attribute MedlinePlus). Copyrighted content may not be ingested into health-IT systems without licensing. **Do not ingest drug monographs** unless you license them. Linking to pages is allowed; for patient-facing links use MedlinePlus Connect. |
| **CDSCO** <https://www.cdsco.gov.in/> | **No** | Homepage reachable; relevant sections exist: Alerts, ADR-related notifications, PvPI, Prescribing Information (URLs in the section below). Individual documents were not read. | Site has Copyright Policy, Terms and Disclaimer pages that were **not read**. Review them before any import. No adapter is included because documents are PDFs/notices of mixed structure; use the manual procedure below. |
| **WHO ATC/DDD** <https://www.who.int/tools/atc-ddd-toolkit> | **No** | Toolkit page reachable; the ATC index itself was not retrieved. | No licence statement on the page; "Permissions and licensing" and "Terms of use" links not read. ATC codes are classification only: never use them as a source for dosing or side effects. |

CDSCO pages found: Alerts `https://www.cdsco.gov.in/opencms/opencms/en/Alerts/`, ADR notifications
`https://www.cdsco.gov.in/opencms/opencms/en/Notifications/Adverse-Drug-Reaction-related-Notifications/`, PvPI
`https://www.cdsco.gov.in/opencms/opencms/en/PvPI/`, Prescribing Information
`https://www.cdsco.gov.in/opencms/opencms/en/Notifications/Prescribing-Information/`, Copyright Policy
`https://www.cdsco.gov.in/opencms/opencms//en/Copyright-Policy/`.

## Manual-import procedure (CDSCO, ATC, licensed content)
1. Read the source's terms; record the decision in your repo.
2. Download the document yourself (browser). Keep the file outside this repo if redistribution is not permitted.
3. Create a record by hand or script: `source_name`, `source_url` (the page you downloaded from),
   `source_document_id` (notice number/filename), `source_section`, `source_updated_at` (date printed on the document),
   `retrieved_at`, `license_or_usage_notes`, `country_or_jurisdiction: "IN"`.
4. Put only what the document says into content fields, add an `evidence` entry per field, leave everything else null.
5. Run `python -m mgkp validate`, then `ingest-local` (dry run).

## Indian-market caution
The starter records describe **US labels** (some are US repackager labels). Indian brand names, strengths and
formulations can differ. Do not present them as Indian approvals.
