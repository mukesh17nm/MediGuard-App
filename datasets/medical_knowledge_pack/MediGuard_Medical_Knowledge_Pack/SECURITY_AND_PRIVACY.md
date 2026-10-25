# Security and privacy

- **No secrets in the package.** `.env.example` holds placeholders; `.env` is git-ignored; a test scans every text file
  for key-like strings. This is a pattern check, not a guarantee, so check yourself before pushing.
- **Service-role key = full database access.** Use it only from your computer or Edge Function secrets. Never put it,
  or the Gemini key, in the Android app, `local.properties` committed to Git, or logs. If one leaks, rotate it.
- **Android app** should call only your Edge Function with the signed-in user's token.
- **Logging:** the scripts log status codes only, not request bodies, keys, or prescription text (tests assert this).
- **Patient data:** none included. Eval prompts are synthetic. Prescription images and extracted text are personal
  health data: use TLS, row-level security per user, minimal retention, and do not send them to a model provider unless
  your privacy notice and the provider terms allow it. Check DPDP Act 2023 obligations for Indian users.
- **Medicine dataset** is public reference data; the user's question plus prescription context is not. Do not store
  chat context in the knowledge table.
- **Supply chain:** pin dependency versions for production; the `requirements.txt` ranges are minimums.
- **Downloaded XML** is treated as untrusted: it is parsed with the standard library only, and the set ID is
  validated as a UUID before it is used in a path or URL.
