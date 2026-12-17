# MediGuard System Architecture

This document describes the verified technical architecture of the **MediGuard** Android application, its local persistence layer, synchronization engine, clinical safety pipeline, and Supabase backend.

---

## 1. High-Level Architecture

MediGuard follows an **offline-first MVVM + Repository architecture** backed by **Room (SQLite)** on-device and **Supabase (PostgreSQL + Auth + PostgREST + Storage + Deno Edge Functions)** in the cloud.

```mermaid
flowchart TB
    subgraph Android["Android App (com.mediguard.app)"]
        UI["UI Layer (Single-Activity + Navigation Component + ViewBinding)"]
        VM["ViewModels (Home, Medicine, Chat, History, Document, Auth, Admin, MedicalMemory, Nearby)"]
        DOMAIN["Domain & Safety Engines\n(ClinicalSafetyEngine, PrescriptionParser, MedicalMemoryProcessor, DosageForm, IndianMedicineCatalogue)"]
        OCR["On-Device OCR\n(ML Kit Text Recognition + PDF Renderer)"]
        REM["Notifications & Alarms\n(ReminderManager, ReminderReceiver [exported=false], BootReminderReceiver [exported=true])"]
        REPO["Repositories (Auth, Medicine, Document, Admin, MedicalMemory)"]
        ROOM["Room DB v9 (mediguard_database)\n8 Entities + Schema Exports 4..9"]
        SYNC["WorkManager SyncWorker\n(Account-Scoped Bidirectional Sync)"]
    end

    subgraph Supabase["Supabase Cloud Backend"]
        AUTH["Supabase Auth (GoTrue)\nEmail/OTP + Google OAuth"]
        PG["PostgreSQL + pgvector (1536d HNSW)\n15 RLS-Protected Tables + RPCs"]
        STG["Supabase Storage\n(prescriptions bucket, mediaguard-datasets bucket)"]
        EF1["Edge Function: medical-chat\n(RAG + Multi-Turn + Document/Vision)"]
        EF2["Edge Function: prescription-vision\n(Consent-Gated Cloud OCR Fallback)"]
    end

    GEMINI["Google Gemini API\n(gemini-2.5-flash & gemini-embedding-001)\nServer-Side Key Only"]

    UI --> VM
    VM --> DOMAIN
    VM --> OCR
    VM --> REPO
    REPO --> ROOM
    REPO --> AUTH
    REPO --> PG
    REPO --> STG
    SYNC --> ROOM
    SYNC --> PG
    SYNC --> STG
    REM --> ROOM
    VM -->|Authenticated JWT| EF1
    OCR -->|Consent + Authenticated JWT| EF2
    EF1 --> PG
    EF1 --> GEMINI
    EF2 --> GEMINI
```

---

## 2. Android Application Layers

### UI Layer (`ui/`)
- **Single-Activity Host**: [MainActivity.kt](../app/src/main/java/com/mediguard/app/ui/MainActivity.kt) hosts a `NavHostFragment` ([nav_graph.xml](../app/src/main/res/navigation/nav_graph.xml)), verifies user session & role (`USER` vs `ADMIN` vs suspended) via `RoleNavigationResolver`, handles deep links (`mediguard://...`), routes notification intents, and invokes startup broadcast & update checks.
- **Patient Screens**: `WelcomeFragment` (4-slide Material 3 onboarding carousel), `HomeFragment` (Next Dose card, adherence overview, quick actions), `MedicinesFragment` & `AddMedicineFragment` (975-entry Indian medicine autocomplete with 35 visual `DosageForm` icons), `PrescriptionScannerFragment` & `PrescriptionReviewFragment`, `ChatFragment` (MediGuard Talk), `HistoryFragment`, `NearbyHealthcareFragment`, `MoreFragment`, `MedicalMemoryFragment`, and `NotificationsFragment`.
- **Admin Screens**: `AdminDashboardFragment`, `AdminUsersFragment`, `AdminUserDetailsFragment`, `AdminFeedbackFragment`, `AdminReportsFragment`, `AdminSendNotificationFragment`, `AdminPrescriptionsFragment`, and `AdminChatsFragment`.

### Domain & Clinical Safety Layer (`domain/`)
- **`ClinicalSafetyEngine` & `ClinicalSafetyModels`**: Deterministic clinical screening, dosage/frequency validation, and allergy/interaction safety rules.
- **`PrescriptionOcrEngine` & `PrescriptionParser`**:
  1. Primary OCR runs **offline on-device** using Google ML Kit + `PdfRenderer` + EXIF orientation & contrast enhancement.
  2. Optional Cloud AI fallback requires explicit user consent (`userConsentGranted == true`) and invokes the authenticated `prescription-vision` Edge Function.
  3. `PrescriptionParser` parses extracted text into structured `ExtractedMedicine` items with per-field `FieldConfidence` and never fabricates missing strength, frequency, or duration.
- **`IndianMedicineCatalogue` & `DosageForm`**: 975 Indian generic/brand formulations (701 tablet formulations) mapped across 35 visual dosage-form icons persisted via enum name in `MedicineEntity.unit`.
- **`MedicalMemoryProcessor` & `MedicalMemoryRetrievalService`**: Extracts consented, user-scoped notes (allergies, conditions, dietary/communication preferences, family-history segregation) with source conversation attribution and tombstone support.

### Data & Synchronization Layer (`data/`)
- **Room Database (`AppDatabase` v9)**: Stores `UserEntity`, `MedicineEntity`, `ScheduleEntity`, `MessageEntity`, `DoseHistoryEntity`, `DocumentEntity`, `MedicalMemoryEntity`, and `MedicalMemorySummaryEntity` (`app/schemas/` tracks versions `4.json`–`9.json`).
- **Sync Engine (`SyncManager` + `SyncWorker`)**: Coordinates mutual-exclusion (`syncMutex`) account-scoped push/pull synchronization for UUID-authenticated users, handles soft-delete tombstones (`deletedAt`, `last_chat_cleared_<uid>`, `memory_erased_at`), and reconciles missed doses after a 2-hour grace period.
- **Guest Claiming (`GuestDataClaimManager`)**: Safely transfers offline `"guest"` data to an authenticated UUID account upon sign-in.

### Notifications, Alarms & OTA Updates (`notifications/`, `util/`)
- **`ReminderManager`**: Schedules exact alarms (`setAlarmClock` / `setExactAndAllowWhileIdle`), follow-up reminders (+15m/+30m/+45m), and maintains multi-account request code isolation (`userId` + `medicineId` + normalized time).
- **`BootReminderReceiver` (`exported=true`)**: Restores active schedules after `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIME_CHANGED`, or `TIMEZONE_CHANGED`.
- **`ReminderReceiver` (`exported=false`)**: Processes internal alarm triggers and notification/dialog actions (`ACTION_TAKEN`, `ACTION_SNOOZE`, `ACTION_SKIP`, `ACTION_MISSED`) with session isolation.
- **`BroadcastNotificationManager`**: Evaluates active admin broadcasts (`ALL`, `PATIENTS`, `ADMINS`, or `USER:<uuid>`), cancels expired tray notifications via `expires_at`, and enables direct HTTPS update redirection.
- **`AppUpdateManager`**: Checks `public.app_updates` -> `broadcast_notifications` -> `release_manifest.json`, compares `versionCode`, downloads via HTTPS with redirect support, verifies byte length + SHA-256 + package ID + anti-downgrade + fail-closed signing certificate fingerprint, and hands off to Android's package installer via `FileProvider`.

---

## 3. Supabase Backend Architecture

- **PostgreSQL Schema (`supabase/migrations/00`–`23`)**:
  - Core patient tables: `profiles`, `medicines`, `medicine_schedules`, `dose_history`, `documents`, `messages`, `patient_medical_memory`, `patient_medical_memory_summaries`.
  - Admin & operational tables: `feedback`, `login_activity`, `admin_audit_logs`, `broadcast_notifications`, `notification_reads`, `user_activity_logs`, `app_updates`.
  - Clinical RAG tables: `medical_knowledge_chunks` (`vector(1536)` with HNSW cosine index), `dataset_ingestion_jobs`, `dataset_audit_records`.
- **Edge Functions (`supabase/functions/`)**:
  - `medical-chat/index.ts`: Verifies user JWT, generates 1536-dim `gemini-embedding-001` query vectors, runs `match_medical_knowledge` RPC with drug-isolation re-ranking, injects consented `patient_medical_memory_summaries`, handles document/image context & educational fallback, and queries Gemini server-side.
  - `prescription-vision/index.ts`: Verifies user JWT and explicit `user_consent_granted === true`, validates image MIME (`image/jpeg`, `image/png`, `image/webp`) and size (`<= 20 MB`), and invokes Gemini Vision server-side.

---

## 4. Knowledge Ingestion Pipeline (`scripts/` & `datasets/`)

- Offline dataset preparation, FDA DailyMed / RxHandBD / MedDialog auditing, embedding generation (`gemini-embedding-001` @ 1536 dims), and RAG evaluation live under `scripts/` and `datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/`.
- All ingestion scripts require server-side credentials (`SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `GEMINI_API_KEY`) via local `.env` or environment variables—never shipped inside the Android application.
