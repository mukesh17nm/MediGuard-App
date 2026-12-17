# Contributing to MediGuard

Thank you for contributing to **MediGuard**. Because MediGuard is a clinical medication companion handling sensitive healthcare workflows, every contribution must prioritize **clinical safety, patient privacy, account isolation, and test verification**.

---

## 1. Development Workflow

1. **Fork or branch from `main`** using a descriptive branch prefix:
   - `feat/<short-description>`
   - `fix/<short-description>`
   - `security/<short-description>`
   - `docs/<short-description>`
2. **Keep local secrets local**:
   - Copy `local.properties.example` to `local.properties` and configure only public/client Supabase values (`SUPABASE_URL`, `SUPABASE_KEY`).
   - Never add `GEMINI_API_KEY`, `SUPABASE_SERVICE_ROLE_KEY`, or keystore credentials into Android `BuildConfig` or tracked files.
3. **Preserve clinical & architectural boundaries**:
   - Follow existing MVVM + Repository + Room + Supabase patterns.
   - Do not modify existing Room migrations (`MIGRATION_3_4` through `MIGRATION_8_9`) destructively; add a new migration and export schema JSON when changing `@Database` entities.
   - Maintain strict user-scoping (`userId`) across Room DAOs, SyncWorker, reminders, and Supabase RLS policies.
   - Preserve clinical safety disclaimers: MediGuard **must never diagnose diseases, prescribe medicines, or alter prescribed dosages**.

---

## 2. Coding Standards

- **Kotlin**: Follow official Kotlin style (`kotlin.code.style=official`). Keep functions focused and null-safe.
- **XML & Material 3**: Use `app:tint` on `ImageView`/`ImageButton`, avoid hardcoded preview `android:text` where `tools:text` is appropriate, and preserve accessibility labels (`contentDescription`) and multi-language strings (`values/`, `values-hi/`, `values-ta/`).
- **SQL Migrations**: Write idempotent DDL in `supabase/migrations/` with explicit `ENABLE ROW LEVEL SECURITY`, least-privilege `REVOKE`/`GRANT` statements, and `SET search_path = ''` (or explicit `public, pg_catalog`) on `SECURITY DEFINER` functions.
- **Python Scripts**: Validate syntax with `python -m py_compile scripts/*.py` and read secrets exclusively from environment variables or git-ignored `.env` files.

---

## 3. Required Pre-PR Checks

Run all checks locally before opening a pull request:

```bash
# 1. Android Unit Tests
./gradlew testDebugUnitTest

# 2. Android Lint (must pass with 0 errors)
./gradlew lintDebug

# 3. Debug APK Compilation Check
./gradlew assembleDebug

# 4. Python Syntax Check
python -m py_compile generate_documentation_pdf.py generate_email_template.py
```

If you modify Supabase migrations or Edge Functions:
- Clearly document the migration file, rollback path, and whether production deployment is required.
- Never run destructive SQL or push directly to production without review and approval.

---

## 4. Pull Request Checklist

- [ ] No `.env`, `local.properties`, `keystore.properties`, `*.jks`, or real tokens included
- [ ] `./gradlew testDebugUnitTest` passes with 0 failures
- [ ] `./gradlew lintDebug` passes with 0 errors
- [ ] Security, consent, and account-isolation checks preserved
- [ ] Relevant unit tests added or updated
- [ ] `README.md` / `PROJECT_STRUCTURE.md` updated if directories or setup changed
