# Security & Patient Privacy Policy

**MediGuard** handles sensitive healthcare information, medication schedules, prescription documents, and clinical conversations. This document describes MediGuard's security architecture, medical-data protection policies, and vulnerability reporting process.

---

## 1. Security Architecture Summary

### Authentication & Role-Based Access Control
- **Supabase Auth (GoTrue)**: Email/Password, Email OTP verification, password recovery, and Google Sign-In (`mediguard://login-callback` deep link).
- **Server-Side Role Enforcement**: Administrator authorization is verified server-side via PostgreSQL `SECURITY DEFINER` function `public.is_mediguard_admin()`, never via client-side UI flags alone.
- **Anti-Privilege-Escalation**: Trigger `trg_prevent_role_escalation` on `public.profiles` blocks authenticated users from inserting or updating elevated roles (`ADMIN`) directly.

### Database & Storage Isolation (Supabase RLS)
- **Row-Level Security (RLS)** is enabled on all 15 Supabase PostgreSQL tables (`profiles`, `medicines`, `medicine_schedules`, `dose_history`, `documents`, `messages`, `feedback`, `login_activity`, `admin_audit_logs`, `broadcast_notifications`, `notification_reads`, `user_activity_logs`, `medical_knowledge_chunks`, `dataset_ingestion_jobs`, `dataset_audit_records`, `app_updates`, `patient_medical_memory`, `patient_medical_memory_summaries`).
- **User Ownership**: Patient data is strictly scoped to `auth.uid() = user_id` (and `auth.uid() = id` on `profiles`).
- **Storage Bucket Isolation**: Patient prescription images and avatars in the `prescriptions` bucket are scoped by top-level folder `auth.uid()::text = (storage.foldername(name))[1]`.

### Gemini AI & Edge Function Security
- **Zero Client-Side Gemini Key**: `GEMINI_API_KEY` is excluded from Android `BuildConfig` and kept strictly server-side inside Supabase Edge Function secrets (`medical-chat` and `prescription-vision`).
- **Authenticated Edge Proxy**: Both `supabase/functions/medical-chat/index.ts` and `supabase/functions/prescription-vision/index.ts` verify an authenticated user JWT (`supabase.auth.getUser(token)`) and reject missing, malformed, or `anon` tokens with HTTP `401`.
- **Prompt Injection Defense & Clinical Guardrails**: Queries are delimited (`<context>`, `<patient_medical_profile>`, `<user_query>`), sanitized, checked against emergency patterns (`112` / `108` / AIIMS Poison Control `1800 116 117`), and post-processed deterministically for personal allergy safety and non-prescriptive educational boundaries.

### Prescription OCR Privacy & Consent
- **Offline-First OCR**: Google ML Kit Text Recognition (`com.google.mlkit:text-recognition`) runs strictly on-device by default.
- **Explicit Cloud Consent**: Cloud Vision fallback (`PrescriptionOcrEngine.processWithCloudVision`) requires explicit user consent in the UI (`userConsentGranted == true`) and enforces `user_consent_granted === true`, MIME allowlisting (`image/jpeg`, `image/png`, `image/webp`), and a 20 MB size limit server-side.

### Android Component & Update Hardening
- **Receiver Isolation**:
  - `BootReminderReceiver` (`android:exported="true"`) strictly accepts system lifecycle broadcasts (`BOOT_COMPLETED`, `MY_PACKAGE_REPLACED`, `TIME_SET`, `TIME_CHANGED`, `TIMEZONE_CHANGED`).
  - `ReminderReceiver` (`android:exported="false"`) handles internal `AlarmManager` and notification dose actions (`ACTION_TAKEN`, `ACTION_SKIP`, `ACTION_MISSED`, `ACTION_SNOOZE`, `ACTION_REMINDER_ALARM`) with active account-session verification.
- **In-App OTA Verification**: `AppUpdateManager` enforces HTTPS downloads, exact byte-size checks, SHA-256 verification, package name matching, anti-downgrade `versionCode` checks, and fail-closed signing certificate fingerprint verification before launching Android's `FileProvider` package installer.

---

## 2. Medical Data Backup & Device Transfer Policy

configured in [backup_rules.xml](app/src/main/res/xml/backup_rules.xml) and [data_extraction_rules.xml](app/src/main/res/xml/data_extraction_rules.xml):

| Data Category | Cloud Backup / Device Transfer | Rationale |
|---|---|---|
| Room database (`mediguard_database`) | **Excluded** | Prevents unencrypted patient prescriptions, medicines, dose logs, chat history, and medical memory from leaving the device via OS backups. |
| Internal / cached prescription files (`files/`, `cache/`) | **Excluded** | Protects sensitive prescription photos and cropped scans; synced copies remain protected in private Supabase Storage under RLS. |
| Auth, session & memory preferences (`auth_prefs`, `mediguard_auth_prefs`, `mediguard_session_prefs`, `medical_memory_prefs`, `mediguard_chat_prefs`, `mediguard_broadcast_prefs`, Supabase GoTrue prefs) | **Excluded** | Prevents session token leakage or cross-device state conflicts. |
| UI & accessibility preferences (`mediguard_theme_prefs`, `mediguard_locale_prefs`, `accessibility_prefs`, `app_prefs`, `mediguard_notif_sound_prefs`) | **Included** | Preserves theme, language (English/Tamil/Hindi), onboarding status, and notification sound settings safely without medical/auth data. |

---

## 3. Never Commit Sensitive Files

Do **not** commit:
- `local.properties` or `.env` files containing real keys
- `keystore.properties`, `signing.properties`, `*.jks`, `*.keystore`, `*.p12`, `*.pem`
- `google-services.json` or Firebase/Google Cloud service account JSONs
- Generated APKs/AABs (`output/*.apk`, `*.aab`) or raw patient data exports

---

## 4. Reporting a Vulnerability

If you discover a security vulnerability, exposed credential, or patient-privacy issue in MediGuard:

1. **Do NOT open a public GitHub Issue** containing exploit payloads, patient data, tokens, or reproduction scripts targeting live endpoints.
2. Contact the repository maintainer privately via GitHub security advisories or private maintainer contact with:
   - Affected component/file path
   - Clear reproduction steps or root-cause analysis
   - Potential clinical or security impact
3. Allow reasonable time for remediation and coordinate disclosure after a verified fix is released.
