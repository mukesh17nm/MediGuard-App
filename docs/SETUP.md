# MediGuard Setup & Developer Guide

Follow these steps to configure, build, test, and run **MediGuard** locally without exposing credentials.

---

## 1. Prerequisites

- **Android Studio**: Hedgehog / Jellyfish or newer (AGP `8.3.2`, Kotlin `1.9.22`, Gradle `8.7`)
- **JDK**: Java 17 (`sourceCompatibility` / `targetCompatibility` = `17`)
- **Android SDK**: `compileSdk = 34`, `minSdk = 26`, `targetSdk = 34`
- **Python**: Python 3.10+ (for dataset, verification, and documentation utility scripts)
- **Supabase CLI** (optional, required only if deploying Edge Functions or SQL migrations)

---

## 2. Configure Android Environment (`local.properties`)

1. Copy the template file:
   ```bash
   cp local.properties.example local.properties
   ```
2. Open `local.properties` (already in `.gitignore`) and fill in:
   ```properties
   sdk.dir=C:\\Users\\<your-user>\\AppData\\Local\\Android\\Sdk
   SUPABASE_URL=https://<your-project-id>.supabase.co
   SUPABASE_KEY=<your-supabase-anon-or-publishable-key>
   ```

> [!IMPORTANT]
> Never put `GEMINI_API_KEY` or `SUPABASE_SERVICE_ROLE_KEY` in `local.properties` for Android client builds. `GEMINI_API_KEY` belongs exclusively in Supabase Edge Function secrets.

---

## 3. Release Signing Configuration (Optional)

By default, if no release keystore is configured, `app/build.gradle.kts` falls back safely to the debug signing config so local builds and existing OTA test chains remain functional.

For production release signing:
1. Copy `keystore.properties.example` to `keystore.properties` (git-ignored):
   ```properties
   storeFile=path/to/mediguard-release.jks
   storePassword=your-keystore-password
   keyAlias=your-key-alias
   keyPassword=your-key-password
   ```
2. Alternatively, export `MEDIGUARD_KEYSTORE_FILE`, `MEDIGUARD_KEYSTORE_PASSWORD`, `MEDIGUARD_KEY_ALIAS`, and `MEDIGUARD_KEY_PASSWORD` as CI environment variables.

---

## 4. Build, Test & Lint Commands

Run from the repository root (`D:\PROGRAM\PROJECT\Mad_project\MediGuard_MAD` or your local clone):

```bash
# Run all JVM unit tests
./gradlew testDebugUnitTest

# Run Android static Lint checks
./gradlew lintDebug

# Build Debug APK
./gradlew assembleDebug

# Build Minified Release APK
./gradlew assembleRelease

# Syntax-check Python utility scripts
python -m py_compile generate_documentation_pdf.py generate_email_template.py
```

---

## 5. Supabase Backend Setup (Server-Side)

1. Apply SQL migrations in numerical order from `supabase/migrations/` (`00_initial_schema.sql` through `23_broadcast_notifications_expiry.sql`) in your Supabase project's SQL Editor or via Supabase CLI.
2. Configure Edge Function secrets on your Supabase project (never in source control):
   - `GEMINI_API_KEY`
   - `SUPABASE_URL` (auto-provided by Supabase Edge runtime)
   - `SUPABASE_ANON_KEY` (auto-provided by Supabase Edge runtime)
   - Optional: `GEMINI_MODEL` (defaults to `gemini-2.5-flash`), `GEMINI_EMBEDDING_MODEL` (defaults to `gemini-embedding-001`)
3. Deploy Edge Functions (`medical-chat` and `prescription-vision`) using Supabase CLI only after reviewing changes:
   ```bash
   supabase functions deploy medical-chat
   supabase functions deploy prescription-vision
   ```

---

## 6. Medical Knowledge Pack / Python Scripts

For ingestion or RAG evaluation scripts under `scripts/` or `datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/`:
1. Copy `datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env.example` to `.env` (git-ignored).
2. Populate server-side `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, and `GEMINI_API_KEY` inside that `.env`.
3. Install Python requirements inside a virtual environment before running ingestion or `pytest`.
