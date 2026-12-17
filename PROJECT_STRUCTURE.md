# MediGuard — Project Structure Reference

This document maps the actual directory layout, architectural layers, and component responsibilities of the **MediGuard** repository after cleanup on branch `antigravity/repository-audit-cleanup`.

---

## 1. Complete Repository Tree

> Generated and IDE directories (`.git/`, `.gradle/`, `.idea/`, `.venv/`, `__pycache__/`, `app/build/`) and private local-only files (`local.properties`, `keystore.properties`, `datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env`) are omitted or marked accordingly.

```text
MediGuard_MAD/
├── .gitignore                              # Exclusion rules for build artifacts, secrets, keystores, and local tooling
├── build.gradle.kts                        # Root Gradle plugin configuration (AGP 8.3.2, Kotlin 1.9.22, KSP)
├── settings.gradle.kts                     # Multi-repo Maven resolution & `:app` module include
├── gradle.properties                       # JVM memory, AndroidX, and non-transitive R-class settings
├── gradlew / gradlew.bat                   # Gradle Wrapper (Gradle 8.7)
├── local.properties.example                # Safe template for Android SDK path & public Supabase client keys
├── keystore.properties.example             # Safe template for externalized Android release signing credentials
├── generate_documentation_pdf.py           # Generates MediGuard PDF study/viva documentation into output/pdf/
├── generate_email_template.py              # Builds HTML verification email with embedded WebP/PNG brand icons
├── README.md                               # Main project overview, setup guide, workflows, and security summary
├── PROJECT_STRUCTURE.md                    # This repository and architecture map
├── SECURITY.md                             # Vulnerability reporting, security boundaries, and backup policy
├── CONTRIBUTING.md                         # Branching, testing, code quality, and PR verification guidelines
│
├── gradle/
│   └── wrapper/                            # Gradle Wrapper JAR & gradle-wrapper.properties
│
├── docs/
│   ├── ARCHITECTURE.md                     # Detailed Android MVVM, Room, Supabase, RAG, and OTA architecture
│   └── SETUP.md                            # Local setup, keystore configuration, Edge Function deployment & tests
│
├── app/                                    # Main Android application module (`com.mediguard.app`)
│   ├── build.gradle.kts                    # App dependencies, SDK 26–34, BuildConfig, externalized release signing
│   ├── proguard-rules.pro                  # R8/ProGuard keep rules for Kotlin serialization, Room, ML Kit
│   ├── schemas/
│   │   └── com.mediguard.app.data.local.AppDatabase/
│   │       ├── 4.json                      # Exported Room database schemas (versions 4 through 9)
│   │       ├── 5.json
│   │       ├── 6.json
│   │       ├── 7.json
│   │       ├── 8.json
│   │       └── 9.json
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml         # Permissions, Deep Links, FileProvider, BootReminderReceiver & ReminderReceiver
│       │   ├── java/com/mediguard/app/
│       │   │   ├── MediGuardApplication.kt # App initialization, notification channel registration, initial setup
│       │   │   ├── ViewModelFactory.kt     # Dependency wiring for ViewModels, repositories, Room DAOs & services
│       │   │   ├── data/                   # Data layer: Room, Supabase REST/Storage/Functions, repositories, sync
│       │   │   ├── domain/                 # Business logic, safety engine, medicine catalogue, OCR, models, contracts
│       │   │   ├── notifications/          # Alarm scheduling, broadcast receivers, sound, expiry & tray notifications
│       │   │   ├── ui/                     # Activities, Fragments, ViewModels, Adapters, Dialogs, Charts
│       │   │   └── util/                   # AppUpdateManager, session security, locale, accessibility, audit logger
│       │   └── res/                        # XML layouts (63), drawables (198 incl. night), menus, values (EN/TA/HI), XML configs
│       ├── test/java/com/mediguard/app/    # JVM unit tests (35 test files covering security, RAG, reminders, chat, OTA)
│       └── androidTest/java/com/mediguard/app/
│           ├── AccountIsolationDbTest.kt   # Instrumented Room account-isolation verification
│           └── MigrationTest.kt            # Instrumented Room schema migration tests
│
├── supabase/                               # Supabase backend configuration, SQL migrations, functions, email templates
│   ├── functions/
│   │   ├── medical-chat/
│   │   │   └── index.ts                    # Authenticated Gemini RAG + multi-turn chat + clinical safety Edge Function
│   │   └── prescription-vision/
│   │       └── index.ts                    # Consent-gated, authenticated prescription image OCR Edge Function
│   ├── migrations/                         # 27 versioned SQL migrations + ENABLE_ADMIN_DELETION.sql + rollback/
│   │   ├── 00_initial_schema.sql           # Base users, medicines, prescriptions, dose logs, chat tables
│   │   ├── 01_storage_policies.sql         # Storage bucket RLS policies
│   │   ├── 03_harden_live_rls.sql          # Production row-level security enforcement
│   │   ├── 10_medical_knowledge_rag.sql    # pgvector knowledge tables and semantic search RPCs
│   │   ├── 11_gemini_embeddings_migration.sql
│   │   ├── 14_individual_user_broadcast_notifications.sql
│   │   ├── 17_app_updates.sql              # Centralized OTA release table
│   │   ├── 19_centralized_app_update_system.sql
│   │   ├── 20_patient_medical_memory_system.sql
│   │   ├── 21_patient_medical_memory_audit_and_sync.sql
│   │   ├── 22_persistent_account_medical_memory_and_erasure.sql
│   │   ├── 23_broadcast_notifications_expiry.sql
│   │   └── rollback/                       # 3 database rollback scripts for critical migrations
│   └── templates/
│       └── email_verification.html         # Generated Supabase Auth verification email template
│
├── data/
│   └── medical_knowledge/
│       ├── authoritative_drug_reference.json
│       └── structured_medicine_knowledge.json
│
├── datasets/                               # Medical RAG corpora, evaluation fixtures, OpenFDA & RxHandBD artifacts
│   ├── EmpatheticDialogues/
│   ├── MedDialog/
│   ├── medical_knowledge_pack/             # Curated knowledge pack builder and evaluation assets
│   ├── rxhandbd/
│   ├── openfda_*.json / *.jsonl            # Prepared FDA drug label ingestion sets
│   └── *.json / *.md                       # Ingestion manifests, provenance reports, targeted evaluation logs
│
├── Medcine catatalog/                      # Preserved source Indian medicine Excel workbooks & 35 dosage icons
│   ├── MediGuard_India_Common_Medicines_Extended_Catalogue (1).xlsx
│   ├── MediGuard_India_Common_Tablets_Expanded_Using_Your_Template.xlsx
│   └── extracted_icons/                    # 35 PNG dosage-form source icons
│
├── manifests/
│   ├── dataset_manifest_v3.json            # Versioned medical dataset inventory metadata
│   └── release_manifest.json               # Current OTA release metadata reference
│
├── scripts/                                # 80 Python automation, dataset preparation, RAG audit, and admin helpers
├── output/
│   └── pdf/                                # Generated MediGuard viva/architecture PDF guides (APKs kept local/untracked)
│
├── reports/                                # Local-only audit outputs (excluded from Git via .gitignore)
└── scratch/                                # Local-only temporary helper scripts/artifacts (excluded via .gitignore)
```

---

## 2. Folder-by-Folder Responsibilities

| Folder | What It Contains | Why It Exists & Responsibility | Key Related Files |
|---|---|---|---|
| `app/src/main/java/com/mediguard/app/data/` | `local/` (Room DB, 7 DAOs, 7 entities), `remote/` (`SupabaseClient`, `MedicalRagService`, 14 DTOs), `repository/` (5 implementations), `sync/` (`SyncWorker`, cloud sync helpers) | Single source of truth for offline-first persistence and synchronized cloud state per `userId` | `AppDatabase.kt`, `MedicalRagService.kt`, `SyncWorker.kt`, `AuthRepositoryImpl.kt`, `MedicalMemoryRepositoryImpl.kt` |
| `app/src/main/java/com/mediguard/app/domain/` | `medical/`, `medicalmemory/`, `medicine/`, `model/` (5), `ocr/`, `repository/` (4 interfaces) | Platform-independent business logic: emergency screening, `ClinicalSafetyEngine`, Indian medicine catalogue lookup, OCR parsing, repository interfaces | `PrescriptionOcrEngine.kt`, `MedicineCatalogueRepository.kt`, `ClinicalSafetyEngine.kt` |
| `app/src/main/java/com/mediguard/app/notifications/` | 6 Kotlin classes | Manages AlarmManager reminders, boot/timezone restoration, internal Taken/Skip/Snooze/Missed actions, sound alerts, and admin broadcast lifecycle/expiry | `BootReminderReceiver.kt`, `ReminderReceiver.kt`, `ReminderManager.kt`, `NotificationHelper.kt`, `BroadcastNotificationManager.kt` |
| `app/src/main/java/com/mediguard/app/ui/` | `MainActivity.kt` + feature packages: `admin/` (22 + 2 chart), `auth/` (8), `chat/` (3), `common/` (2), `dialog/` (1), `history/` (4), `home/` (2), `medicine/` (12), `more/` (6), `nearby/` (3) | XML + Material 3 user interfaces, ViewModels, adapters, and navigation state management for patients and admins | `MainActivity.kt`, `WelcomeFragment.kt`, `ChatViewModel.kt`, `PrescriptionScannerFragment.kt`, `NotificationAdapter.kt` |
| `app/src/main/java/com/mediguard/app/util/` | 12 Kotlin utilities | OTA APK updates, APK SHA-256 & signing verification, locale management (`EN`/`TA`/`HI`), privacy/session helpers, audit utilities | `AppUpdateManager.kt` |
| `app/src/main/res/` | 63 layouts, 198 drawables (including night variants), 3 XML configs, `navigation/`, `values/` + `values-hi/` + `values-ta/` | Material 3 UI resources, dosage-form vector/WebP icons, localization strings, FileProvider paths, hardened backup/extraction rules | `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`, `res/xml/file_paths.xml`, `res/layout/dialog_app_update.xml` |
| `app/schemas/` | Room schema JSON snapshots `4.json`–`9.json` | Enables automated Room schema diff verification and `MigrationTest` integrity checks | `AppDatabase/9.json` |
| `app/src/test/` & `androidTest/` | 35 JVM unit test files + 2 instrumentation test files | Regression verification for security receivers, backup rules, Edge Function payloads, RAG safety, reminders, chat deletion & migrations | `SecurityHardeningAndReceiverTest.kt`, `ChatPrescriptionContextTest.kt`, `IndianCatalogueAndMultiTurnChatTest.kt` |
| `supabase/` | `functions/` (2 TypeScript Deno Edge Functions), `migrations/` (27 SQL files + 3 rollback scripts), `templates/` | Server-side AI proxy, consent & MIME enforcement, PostgreSQL RLS schema, `pgvector` similarity search, persistent memory & OTA tables | `functions/medical-chat/index.ts`, `functions/prescription-vision/index.ts`, `migrations/10_medical_knowledge_rag.sql`, `migrations/23_broadcast_notifications_expiry.sql` |
| `Medcine catatalog/` | 2 `.xlsx` workbooks + 35 `.png` files in `extracted_icons/` | Preserved clinical tablet reference workbooks and source imagery imported into the offline Indian medicine catalogue | `MediGuard_India_Common_Tablets_Expanded_Using_Your_Template.xlsx` |
| `scripts/` | 80 Python scripts | Dataset extraction, OpenFDA/RxHandBD normalization, catalogue generation, RAG evaluation benchmarks, storage/manifest verification | Dataset ingestion & verification scripts |
| `docs/` | 2 Markdown guides | Technical architecture deep dive and local developer environment setup instructions | `docs/ARCHITECTURE.md`, `docs/SETUP.md` |

---

## 3. Core Architecture & Data Flows

### A. Android Layer Organization
MediGuard follows **MVVM + Repository + Offline-First Room** within a single Gradle module (`:app`):
1. **UI Layer (`ui/`)**: Activities and Fragments observe Kotlin `StateFlow` / `LiveData` exposed by ViewModels (`ViewModelFactory.kt`). Navigation and startup checks are coordinated through `MainActivity.kt` and `navigation/`.
2. **Domain Layer (`domain/`)**: Repository contracts (`domain/repository/`), medicine matching & dosage-form icon mapping (`domain/medicine/`), `ClinicalSafetyEngine` (`domain/medical/`), memory extraction models (`domain/medicalmemory/`), and OCR parsing (`domain/ocr/`).
3. **Data Layer (`data/`)**: Room entities/DAOs (`AppDatabase` at schema version `9`) persist medicines, prescriptions, dose history, chats, and medical memory locally scoped by `userId`. Repositories reconcile local changes with Supabase PostgREST/Storage via `SyncWorker`.

### B. Android ↔ Supabase Communication
- **Authentication & Database**: `SupabaseClient` manages user sessions, PKCE/deep-link callbacks (`mediguard://auth-callback`), and PostgREST calls authenticated by the signed-in user's JWT. Database tables enforce Row Level Security (`supabase/migrations/`) so patients can read/write only their own records and admins are verified server-side.
- **Server-Side AI Proxy**: All Gemini API calls execute exclusively inside Supabase Edge Functions (`medical-chat` and `prescription-vision`), keeping `GEMINI_API_KEY` out of the Android APK (`BuildConfig` contains only `SUPABASE_URL` and the public `SUPABASE_KEY`).
- **OTA Updates**: `AppUpdateManager` queries `public.app_updates` / release manifests over HTTPS, validates `latestVersionCode > installedVersionCode`, downloads the universal APK with progress tracking, verifies file size, SHA-256 checksum, and signing certificate fingerprint compatibility before launching Android's standard Package Installer (`FileProvider`).

### C. How Key Workflows Operate
1. **MediGuard Talk (AI Assistant)**:
   - User input passes client-side emergency red-flag screening before network calls.
   - `ChatViewModel` gathers recent conversation turns, conversation summary, consented personalized medical memory, and active prescription context.
   - `MedicalRagService` sends an authenticated `POST` request to `/functions/v1/medical-chat`.
   - The `medical-chat` Edge Function generates embeddings, runs `pgvector` similarity search, filters/reranks evidence chunks, blocks educational fallback on unrecognized synthetic drug codes, invokes Gemini server-side with `GEMINI_API_KEY`, and applies deterministic clinical safety checks on both server and client.
   - Deleting a conversation issues hard deletion across Room tables, caches, cloud records, and source-linked memory notes while leaving unrelated medicines and reminders untouched.
2. **Prescription Scanning (`PrescriptionOcrEngine`)**:
   - On-device Google ML Kit runs first (no network transmission required).
   - If handwriting or layout complexity requires enhanced extraction, `PrescriptionScannerFragment` displays an explicit consent prompt (`userConsentGranted`). Only upon affirmative user consent does `PrescriptionOcrEngine` compress and transmit the image (`image/jpeg`, `image/png`, or `image/webp`, capped at 20 MB Base64) to `/functions/v1/prescription-vision`.
3. **Medicine Reminders & Notifications**:
   - `BootReminderReceiver` (`android:exported="true"`) handles only OS broadcasts (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_CHANGED`, `TIME_SET`, `TIMEZONE_CHANGED`) to reschedule active alarms.
   - `ReminderReceiver` (`android:exported="false"`) accepts only explicit internal intents (`ACTION_TAKEN`, `ACTION_SKIP`, `ACTION_MISSED`, `ACTION_SNOOZE`, `ACTION_REMINDER_ALARM`), preventing third-party apps from spoofing dose history.
   - `BroadcastNotificationManager` displays time-bounded admin announcements and honors `expiry` timestamps to clear expired broadcasts without touching medicine reminders.

---

## 4. Configuration Placement & Never-Commit Rules

### Where Configuration Belongs
| File | Purpose | Tracked in Git? |
|---|---|---|
| `local.properties` | Android SDK path (`sdk.dir`), `SUPABASE_URL`, public `SUPABASE_KEY` | **No** (gitignored; copy from `local.properties.example`) |
| `keystore.properties` (or `MEDIGUARD_KEYSTORE_*` env vars) | Release signing keystore path, alias, store password, key password | **No** (gitignored; copy from `keystore.properties.example`) |
| Supabase Edge Function Secrets | `GEMINI_API_KEY`, `SUPABASE_SERVICE_ROLE_KEY` | **No** (stored in Supabase dashboard / `supabase secrets set`) |
| `local.properties.example` / `keystore.properties.example` | Placeholder documentation templates | **Yes** |

### Files That Must Never Be Committed
- `local.properties`, `.env`, `.env.local`, `.env.*`
- `keystore.properties`, `signing.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pem`, `*.mobileprovision`
- `google-services.json` or any OAuth/Firebase service-account JSON credentials
- Built APKs/AABs (`*.apk`, `*.aab`, including `output/MediGuard_v*.apk` — distribute release binaries via GitHub Releases / Supabase Storage)
- Gradle/Android build outputs (`.gradle/`, `build/`, `app/build/`, `*.hprof`, `lint-results*.html`, `lint-results*.xml`)
- Local scratch scripts and audit reports (`scratch/`, `reports/`)
