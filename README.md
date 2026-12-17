<div align="center">
  <img src="app/src/main/res/drawable/mediguard_logo.webp" alt="MediGuard Logo" width="96" />
  <h1>MediGuard</h1>
  <p><strong>Safety-First Clinical Medication Companion, Prescription Intelligence &amp; Grounded Healthcare Assistant for Android</strong></p>

  <p>
    <img src="https://img.shields.io/badge/Platform-Android%20(API%2026%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android API 26+" />
    <img src="https://img.shields.io/badge/Kotlin-1.9.22-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin 1.9.22" />
    <img src="https://img.shields.io/badge/Backend-Supabase%20%2B%20pgvector-3ECF8E?style=for-the-badge&logo=supabase&logoColor=white" alt="Supabase" />
    <img src="https://img.shields.io/badge/AI-Google%20Gemini%20%2B%20ML%20Kit-4285F4?style=for-the-badge&logo=google&logoColor=white" alt="Gemini AI + ML Kit" />
    <img src="https://img.shields.io/badge/Architecture-MVVM%20%2B%20Offline--First%20Room-0D9488?style=for-the-badge" alt="MVVM + Room" />
  </p>

  <p>
    <a href="#key-features">Features</a> •
    <a href="#system-architecture">Architecture</a> •
    <a href="#core-workflows">Workflows</a> •
    <a href="#security--privacy">Security</a> •
    <a href="#getting-started">Setup</a> •
    <a href="PROJECT_STRUCTURE.md">Project Structure</a>
  </p>
</div>

---

## Table of Contents

1. [Introduction](#introduction)
2. [Problem Statement & Solution](#problem-statement--solution)
3. [Key Features](#key-features)
4. [Technology Stack](#technology-stack)
5. [System Architecture](#system-architecture)
6. [Core Workflows](#core-workflows)
   - [Application Startup & Role-Based Flow](#application-startup--role-based-flow)
   - [Prescription Scanning & Verification Workflow](#prescription-scanning--verification-workflow)
   - [MediGuard Talk (AI Assistant & Clinical RAG)](#mediguard-talk-ai-assistant--clinical-rag)
   - [Medicine Reminder & Adherence Workflow](#medicine-reminder--adherence-workflow)
7. [Database & Backend Overview](#database--backend-overview)
8. [Security & Privacy](#security--privacy)
9. [Visual Assets & Screenshots](#visual-assets--screenshots)
10. [Getting Started](#getting-started)
11. [Running Tests & Static Checks](#running-tests--static-checks)
12. [Project Structure Overview](#project-structure-overview)
13. [Future Improvements](#future-improvements)
14. [Contributing](#contributing)
15. [License](#license)
16. [Medical Disclaimer](#medical-disclaimer)
17. [Maintainer & Repository](#maintainer--repository)

---

## Introduction

**MediGuard** is a native Kotlin Android healthcare companion designed to help patients accurately understand prescriptions, adhere to medication schedules, access verified drug reference literature, and discover nearby medical care — while giving administrators auditable tools for user support, broadcast announcements, and centralized over-the-air (OTA) releases.

Built with an **offline-first Room persistence layer** synchronized with **Supabase (PostgreSQL + Auth + Storage + pgvector + Deno Edge Functions)**, MediGuard prioritizes **clinical safety, explicit patient consent, strict account isolation, and server-side AI credential protection**.

---

## Problem Statement & Solution

| Healthcare Challenge | MediGuard Engineering Solution |
|---|---|
| Handwritten or dense prescriptions are easy to misread and hard to turn into reliable daily schedules. | **On-device ML Kit OCR + PDF rendering** with explicit-consent Cloud Vision fallback (`prescription-vision`), field-level confidence scoring (`FieldConfidence`), and mandatory human review before saving reminders. |
| Generic AI chatbots hallucinate dosages, repeat disclaimers, or ignore patient allergies. | **Evidence-grounded Clinical RAG** (`medical-chat` Edge Function + `pgvector` HNSW over FDA DailyMed / MedlinePlus chunks), emergency red-flag interception (`112` / `108` / AIIMS NPIC), and deterministic allergy post-filtering backed by consented `patient_medical_memory`. |
| Missed doses and unreliable alarms across reboots or timezone shifts degrade treatment adherence. | Exact `AlarmManager` scheduling, +15m/+30m/+45m smart follow-ups, isolated `BootReminderReceiver`, and bidirectional **WorkManager** synchronization. |
| Multi-user devices and shared storage risk exposing sensitive patient medical data. | Account-scoped Room queries (`userId`), Supabase **Row-Level Security (RLS)** on all tables and storage buckets, excluded Room/auth backups, and non-exported `ReminderReceiver`. |

---

## Key Features

<table>
  <tr>
    <td width="50%" valign="top">
      <h3>🩺 Patient Medication &amp; Adherence</h3>
      <ul>
        <li><strong>Indian Medicine Catalogue (975 entries / 701 tablets)</strong> with real-time search &amp; 35 persistent <code>DosageForm</code> visual icons</li>
        <li><strong>Exact Medicine Reminders</strong> with notification tray actions (<em>Taken</em>, <em>Snooze 15m</em>, <em>Skip</em>) &amp; interactive confirmation dialog</li>
        <li><strong>Calendar &amp; Dose History</strong> tracking <em>Taken</em>, <em>Missed</em>, <em>Skipped</em>, and <em>Pending</em> records</li>
        <li><strong>Dynamic Lifecycle Status</strong> automatically computing <em>Active</em>, <em>Paused</em>, <em>Completed</em>, and <em>Expired</em> states</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>🤖 MediGuard Talk &amp; Clinical Intelligence</h3>
      <ul>
        <li><strong>Clinical RAG Chatbot</strong> grounded in 1536-dim <code>gemini-embedding-001</code> vectors over authoritative drug literature</li>
        <li><strong>Continuous Multi-Turn Dialogue</strong> with pronoun resolution, rolling topic summaries, and family-history segregation</li>
        <li><strong>Personalized Medical Memory</strong> storing consented allergies, conditions, dietary &amp; communication notes with per-note deletion and cloud erasure</li>
        <li><strong>Emergency Triage Engine</strong> detecting acute symptoms (English &amp; Tanglish) with Indian helplines (<code>112</code>, <code>108</code>, AIIMS <code>1800 116 117</code>)</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>📄 Smart Prescription Scanner &amp; Care</h3>
      <ul>
        <li><strong>Offline-First OCR</strong> via Google ML Kit Text Recognition + contrast enhancement &amp; multi-page PDF support</li>
        <li><strong>Clinical Safety Engine</strong> flagging ambiguous drug names and missing strength/frequency/duration without inventing schedules</li>
        <li><strong>Nearby Healthcare Finder</strong> launching Google Maps / web fallback for nearby hospitals, clinics, and pharmacies</li>
        <li><strong>Multilingual UI</strong> supporting English (<code>values</code>), Hindi (<code>values-hi</code>), and Tamil (<code>values-ta</code>), plus Light/Dark themes</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>🛡️ Authentication, Sync &amp; Admin Suite</h3>
      <ul>
        <li><strong>Supabase Auth</strong> supporting Email/Password, Email OTP verification, Forgot Password recovery, and Google Sign-In</li>
        <li><strong>Offline-First Sync</strong> via <code>SyncWorker</code> with guest-to-user claim migration and permanent chat deletion tombstones</li>
        <li><strong>Admin Console</strong> for user management, suspension/role RPCs, feedback triage, prescription/chat audit, and expiring broadcasts</li>
        <li><strong>Centralized OTA Updater</strong> with size validation, SHA-256 checksum, anti-downgrade, and signing certificate verification</li>
      </ul>
    </td>
  </tr>
</table>

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Android App** | Kotlin `1.9.22`, XML Layouts, Material 3 (`1.11.0`), Jetpack Navigation (`2.7.7` + SafeArgs), ViewBinding, Coroutines (`1.7.3`) |
| **Local Persistence & Jobs** | Room (`2.6.1` + KSP, Schema v9), WorkManager (`2.9.0`), AlarmManager, DataStore (`1.0.0`) / SharedPreferences |
| **On-Device ML & Location** | Google ML Kit Text Recognition (`16.0.0`), Android `PdfRenderer`, Google Play Services Location (`21.2.0`) |
| **Networking & Serialization** | `supabase-kt` `2.2.3` (`postgrest-kt`, `gotrue-kt`, `storage-kt`, `realtime-kt`), Ktor (`2.3.9`), Kotlinx Serialization (`1.6.3`) |
| **Backend & AI** | Supabase PostgreSQL, `pgvector` (1536-dim HNSW), Supabase Auth & Storage, Deno Edge Functions, Google Gemini (`gemini-2.5-flash`, `gemini-embedding-001`) |
| **Tooling & Verification** | Gradle `8.7` (AGP `8.3.2`, JDK 17), JUnit 4, AndroidX Room Testing, Python 3 ingestion & RAG evaluation scripts |

---

## System Architecture

```mermaid
flowchart LR
    User["Patient / Admin\nAndroid App (Kotlin/XML)"] --> Room[("Room DB v9\nOffline Cache")]
    User <-->|SyncWorker| SupabasePG[("Supabase PostgreSQL\n15 RLS Tables + pgvector")]
    User <-->|GoTrue Auth| Auth["Supabase Auth\nEmail / OTP / Google"]
    User <-->|JWT Bearer| EdgeChat["Edge Function:\nmedical-chat"]
    User <-->|Consent + JWT| EdgeVision["Edge Function:\nprescription-vision"]
    EdgeChat -->|1536d Vector RPC| SupabasePG
    EdgeChat -->|Server-Side Key| Gemini["Google Gemini API"]
    EdgeVision -->|Server-Side Key| Gemini
```

> See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for full component details, package responsibilities, and sync guarantees.

---

## Core Workflows

### Application Startup & Role-Based Flow

1. `MediGuardApplication` initializes theme, localization (`en` / `hi` / `ta`), notification channels, alarm rescheduling, and periodic `SyncWorker`.
2. `MainActivity` collects `SupabaseService.client.auth.sessionStatus`, handles deep links (`mediguard://...`), triggers broadcast notification delivery, and runs `AppUpdateManager.promptUpdateIfAvailable()`.
3. Unauthenticated users start at the 4-slide `WelcomeFragment` onboarding carousel (`Login` / `Register` / `OTP`).
4. Authenticated users are verified against `public.profiles` via `RoleNavigationResolver` into `PATIENT_HOME`, `PATIENT_COMPLETE_PROFILE`, `ADMIN_DASHBOARD`, or `ACCOUNT_SUSPENDED`.

### Prescription Scanning & Verification Workflow

```text
Camera / Gallery / PDF
        │
        ▼
PrescriptionOcrEngine (Offline ML Kit + EXIF Correction + Contrast Pass)
        │
        ├──[Text Detected]──────────────────────────────────────┐
        └──[Sparse / Cursive]──► Explicit Privacy Consent Dialog│
                                        │ (consent == true)     │
                                        ▼                       │
                           Edge Function: prescription-vision   │
                                        │                       │
                                        ▼                       ▼
                      PrescriptionParser + ClinicalSafetyEngine
                                        │
                                        ▼
               PrescriptionReviewFragment (Mandatory User Review)
          [Missing Strength / Frequency / Duration Never Auto-Invented]
```

### MediGuard Talk (AI Assistant & Clinical RAG)

1. **Emergency Triage**: `MedicalRagService.isEmergencyQuery()` intercepts acute red flags (e.g., chest pain, anaphylaxis, overdose, Tanglish emergency expressions) before any network call and shows verified Indian emergency contacts (`112`, `108`, AIIMS `1800 116 117`).
2. **Context Assembly**: `ChatViewModel` resolves multi-turn pronouns, appends recent conversation turns, pulls consented `MedicalMemoryRetrievalService` notes, and sends an authenticated request to `/functions/v1/medical-chat`.
3. **Server-Side Grounding**: `medical-chat` embeds the query with `gemini-embedding-001` (1536 dims), searches `match_medical_knowledge`, isolates matching drugs, and calls Gemini server-side (supporting RAG citations, document/image Q&A, and educational fallback).
4. **Safety Post-Filter**: `enforceSafetyPostFilter()` enforces personal allergy alerts, brand-substitution cautions, and non-prescriptive medical disclaimers.

### Medicine Reminder & Adherence Workflow

- `ReminderManager` computes account-isolated request codes (`userId + medicineId + normalizedTime`) and schedules exact alarms + follow-ups (+15m, +30m, +45m).
- `BootReminderReceiver` (`exported=true`) restores active schedules after `BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIME_CHANGED`, and `TIMEZONE_CHANGED`.
- `ReminderReceiver` (`exported=false`) processes internal `ACTION_TAKEN`, `ACTION_SNOOZE`, `ACTION_SKIP`, `ACTION_MISSED`, and `ACTION_REMINDER_ALARM` intents, updating `DoseHistoryEntity` and queuing `SyncManager.triggerImmediateSync()`.

---

## Database & Backend Overview

| Component | Location | Summary |
|---|---|---|
| **Room Database** | `app/src/main/java/com/mediguard/app/data/local/` | 8 entities (`users`, `medicines`, `schedules`, `messages`, `dose_history`, `documents`, `patient_medical_memory`, `patient_memory_summaries`), schema v9, migrations `3→4` through `8→9`. |
| **Room Schema Exports** | `app/schemas/...AppDatabase/` | Versioned JSON snapshots `4.json` through `9.json` for migration testing. |
| **Supabase Migrations** | `supabase/migrations/` | 24 numbered migrations (`00`–`23`) + rollbacks covering RLS hardening, anti-privilege-escalation triggers, pgvector HNSW RAG, admin audit logs, OTA release registry, medical memory erasure, and broadcast expiry. |
| **Edge Functions** | `supabase/functions/` | `medical-chat/index.ts` and `prescription-vision/index.ts` (Deno TypeScript). |

---

## Security & Privacy

MediGuard enforces defense-in-depth for patient healthcare data (see [SECURITY.md](SECURITY.md) for complete details):

- **Server-Side AI Keys**: `GEMINI_API_KEY` is excluded from Android `BuildConfig` and kept strictly in Supabase Edge Function secrets.
- **Row-Level Security**: Enabled on all 15 Supabase PostgreSQL tables; storage objects in `prescriptions` are isolated by `auth.uid()` folder prefix; admin operations verify `public.is_mediguard_admin()` server-side.
- **Hardened Android Receivers**: System broadcasts are isolated in `BootReminderReceiver` while dose actions stay inside non-exported `ReminderReceiver`.
- **Medical Backup Exclusion**: [backup_rules.xml](app/src/main/res/xml/backup_rules.xml) and [data_extraction_rules.xml](app/src/main/res/xml/data_extraction_rules.xml) exclude the Room database, scanned prescription files, and auth/memory/chat `SharedPreferences` from cloud backups and device transfers.
- **Secret Hygiene**: `local.properties`, `.env`, `keystore.properties`, and signing keystores are git-ignored and excluded from source control.

---

## Visual Assets & Screenshots

### Existing Onboarding & Brand Artwork

| AI Health Assistant | Prescription Scanner | Medicine Reminders | Find Nearby Care |
| :---: | :---: | :---: | :---: |
| <img src="app/src/main/res/drawable/onboarding_hero_ai.webp" alt="AI Health Assistant" width="160" /> | <img src="app/src/main/res/drawable/onboarding_hero_prescription.webp" alt="Prescription Scanner" width="160" /> | <img src="app/src/main/res/drawable/onboarding_hero_reminder.webp" alt="Medicine Reminders" width="160" /> | <img src="app/src/main/res/drawable/onboarding_hero_nearby.webp" alt="Nearby Care" width="160" /> |

### Device Screenshots (Placeholder — To Be Added)

> Real device screenshots are not currently stored in the repository. Add verified emulator or physical-device captures under `docs/screenshots/` for:
> - `home_dashboard.png` — Home dashboard & Next Dose card
> - `prescription_review.png` — OCR extraction & safety verification screen
> - `mediguard_talk.png` — Multi-turn AI chat with DailyMed/MedlinePlus citations
> - `medicine_reminders.png` — Medicine catalogue autocomplete & dosage-form icons
> - `admin_dashboard.png` — Admin broadcast & audit overview

---

## Getting Started

1. **Clone the repository**:
   ```bash
   git clone https://github.com/mukesh17nm/MediGuard-App.git
   cd MediGuard-App
   ```
2. **Configure `local.properties`** from [local.properties.example](local.properties.example):
   ```properties
   sdk.dir=C:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
   SUPABASE_URL=https://<your-project-id>.supabase.co
   SUPABASE_KEY=<your-supabase-anon-key>
   ```
3. **Open in Android Studio** (JDK 17) and sync Gradle, or build from the command line:
   ```bash
   ./gradlew assembleDebug
   ```
4. **Configure Backend & Secrets**: Follow [docs/SETUP.md](docs/SETUP.md) to apply `supabase/migrations/` and set `GEMINI_API_KEY` in Supabase Edge Function secrets.

---

## Running Tests & Static Checks

```bash
# Run JVM unit tests (35 test suites)
./gradlew testDebugUnitTest

# Run Android Lint checks
./gradlew lintDebug

# Syntax-check Python utilities
python -m py_compile generate_documentation_pdf.py generate_email_template.py
```

---

## Project Structure Overview

```text
MediGuard_MAD/
├── app/                     # Native Android app (Kotlin, XML, Room schemas, unit & androidTests)
├── supabase/                # PostgreSQL RLS migrations (00–23), Edge Functions & email template
├── scripts/                 # 80 Python/SQL utilities for ingestion, auditing, eval & release
├── datasets/                # RAG evaluation datasets, manifests & MediGuard Medical Knowledge Pack
├── data/                    # Authoritative drug reference & structured medicine JSON baselines
├── manifests/               # Storage dataset manifest v3 & OTA release manifest
├── Medcine catatalog/       # Preserved Indian medicine Excel catalogues & source dosage PNGs
├── docs/                    # Architecture & developer setup documentation
└── output/pdf/              # Project documentation & visual study guide PDFs
```

> For a complete folder-by-folder breakdown, see [PROJECT_STRUCTURE.md](PROJECT_STRUCTURE.md).

---

## Future Improvements

- Deploy the updated `medical-chat` and new `prescription-vision` Edge Functions to Supabase production and rotate any previously client-bundled Gemini keys.
- Expand Android instrumentation (`androidTest`) UI coverage across prescription review and reminder dialog workflows.
- Add device screenshots under `docs/screenshots/` and configure GitHub Actions CI for automated `testDebugUnitTest` and `lintDebug` checks on pull requests.
- Transition release builds from fallback debug signing to a dedicated Play App Signing / production keystore stored outside version control.

---

## Contributing

Contributions are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a branch or pull request.

---

## License

No repository license file (`LICENSE`) is currently configured. All rights remain reserved by the repository author until an explicit open-source or proprietary license is selected.

---

## Medical Disclaimer

> [!WARNING]
> **MediGuard is an educational medication companion and organizational tool — NOT a medical device or substitute for professional clinical care.**
>
> - MediGuard **does not diagnose** medical conditions, **does not prescribe** treatments, and **never authorizes changing or stopping** prescribed dosages.
> - OCR extraction may misread handwriting; always verify extracted medicine names, strengths, and schedules against the original paper prescription before confirming reminders.
> - **In a medical emergency in India**, call **112** (National Emergency), **108** (Ambulance), or **1800 116 117** (AIIMS National Poison Information Centre), or go immediately to the nearest Emergency Department.

---

## Maintainer & Repository

- **Maintainer**: Mukesh (`mukesh17nm@gmail.com`)
- **Repository**: [https://github.com/mukesh17nm/MediGuard-App](https://github.com/mukesh17nm/MediGuard-App)
