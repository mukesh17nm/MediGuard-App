# MediGuard Dataset Quality, Provenance & Verification Report

Generated: `2026-10-31T11:32:29.990778+00:00`
Status: **Production Audited & Verified**
Security Standard: **Healthcare AI Safety & HIPAA Data Boundary Separation**

---

## 1. Catalog Summary & Provenance

| Dataset | Official Source | License | Medical Safety Classification | Ingestion Eligibility | Total Items |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **openFDA & DailyMed SPL** | FDA / NLM | CC0 / Public Domain | **Authoritative Clinical Ground Truth** | ✅ Ingested into `medical_knowledge_chunks` | 291 Active Chunks in DB |
| **EmpatheticDialogues** | FAIR (ACL 2019) | CC BY-NC 4.0 | **Conversational Quality Only** | ❌ **PROHIBITED** from Knowledge Vector Store | 99,646 Utterances (23,149 Dialogues) |
| **MedDialog** | Online Consultation Forums | Research Use Only | **Unverified Consultation QA** | ❌ **PROHIBITED** from Knowledge Vector Store | 251,731 Consultation Dialogues |
| **RxHandBD** | Zenodo #18478741 | MIT License | **Handwriting OCR Benchmark** | ❌ **PROHIBITED** from Knowledge Vector Store | 5,578 Prescription Image-Label Pairs |

---

## 2. Integrity & Quality Gate Findings

### A. EmpatheticDialogues
- **Validation**: 0 malformed rows across 99,646 utterances.
- **Emotion Coverage**: 32 distinct emotion labels.
- **Licensing Compliance**: CC BY-NC 4.0 non-commercial boundary strictly respected. No raw dialogues copied directly into responses. Used strictly for prompt engineering and tone evaluation.

### B. MedDialog
- **Validation**: 251,731 dialogues checked across train and validation splits. 0 empty patient messages or doctor responses.
- **Safety Assessment**: Online forum consultation answers are unreviewed and cannot replace FDA product labeling. Preserved purely for safety benchmark testing and query vocabulary modeling.

### C. RxHandBD
- **Validation**: 100% of images (`4,463` train, `1,115` test) match their label entries in `Train_Label.csv` and `Test_Labels.csv` with zero missing files.
- **Vocabulary Extraction**: 1,440 distinct prescription tokens extracted for prescription OCR dictionary enhancement.

### D. openFDA Drug Labels
- **Validation**: Curated, deduplicated dataset with strict unique constraints (`uq_medical_chunks_source_id`).
- **Embedding Format**: 100% 1536-dimensional vectors using Google Gemini `gemini-embedding-001`.
