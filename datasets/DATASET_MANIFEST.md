# MediGuard Dataset Manifest & Resource Catalog

Generated: `2026-10-20T15:54:43.825812Z`  
Repository: `MediGuard_MAD`  
Status: **Production Verified**

---

## 1. Catalog of Datasets

| Dataset | Official Source | License | Format & Size | Local Location | Status |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **RxHandBD** (Handwritten Prescription Words) | [Zenodo #18478741](https://zenodo.org/records/18478741) | MIT License | 5,580 JPEG images + CSV labels (30.96 MB) | `datasets/rxhandbd/` | ✅ Downloaded & Extracted |
| **openFDA Drug Label Partitions** | [openFDA Download](https://open.fda.gov/apis/drug/label/download/) | CC0 / US Public Domain | JSON ZIP partitions (286.7 MB) | `datasets/drug-label-*.json.zip` | ✅ Present & Indexed |
| **RxNorm REST Services** | [NLM RxNorm](https://www.nlm.nih.gov/research/umls/rxnorm/) | NLM Open Terms / UMLS License | REST JSON API | Live endpoint `rxnav.nlm.nih.gov` | ✅ Operational & Verified |
| **DailyMed Web Services** | [DailyMed NLM](https://dailymed.nlm.nih.gov/dailymed/) | US Public Domain | REST API v2 | Live endpoint `dailymed.nlm.nih.gov` | ✅ Operational & Verified |
| **MediGuard Structured Medicine Knowledge** | Derived from openFDA, DailyMed & RxNorm | Project Curated | JSON (Normalized Clinical KB) | `data/medical_knowledge/structured_medicine_knowledge.json` | ✅ Generated & Tested |

---

## 2. Dataset Specifics & Licensing Details

### A. RxHandBD Handwriting OCR Dataset
- **URL**: `https://zenodo.org/records/18478741`
- **Citation**: RxHandBD: A Handwritten Prescription Word Image Dataset (2026-02-04)
- **License**: MIT License
- **Checksum (SHA-256)**: `25d31c7bc1ceab4b3707d5e6d2205e518cadbd75d2f99efe1492a1aee5ef1951`
- **Contents**: 5,578 cropped handwritten words from physical prescriptions. Includes `Train_Label.csv` and `Test_Labels.csv` containing actual brand names (e.g., Napa, Rivotril, Indever, Nexcital, T-Cef, Setra) and dosage tokens.

### B. openFDA Human Drug Label Dataset
- **Source**: U.S. Food and Drug Administration (FDA)
- **License**: Creative Commons CC0 / Public Domain
- **Files**: `datasets/drug-label-0001-of-0014.json.zip` (137.2 MB) and `datasets/drug-label-0002-of-0014.json.zip` (149.5 MB)
- **Usage**: Provides canonical drug indications, dosage and administration, boxed warnings, and clinical contraindications.

### C. RxNorm (National Library of Medicine)
- **REST API**: Accessible directly without authentication via `https://rxnav.nlm.nih.gov/REST/` for RxCUI mapping, active ingredient resolution, and dosage form verification.
- **Manual Step Requirement for Offline Database**:
  - Full offline release (`RxNorm_full_MMDDYYYY.zip`, multi-GB RRF database) requires a Unified Medical Language System (UMLS) Terminology Services license.
  - To download the full offline database manually:
    1. Sign up for a free UMLS account at: `https://uts.nlm.nih.gov/uts/signup-login`
    2. Accept the UMLS Metathesaurus License Agreement.
    3. Download the current RxNorm full release from: `https://www.nlm.nih.gov/research/umls/rxnorm/docs/rxnormfiles.html`
  - *Note: For MediGuard app operations, the free RxNorm REST API and our curated offline database satisfy all real-time lookups without requiring users to download the multi-gigabyte UMLS archive.*

### D. DailyMed (National Institutes of Health)
- **Source**: `https://dailymed.nlm.nih.gov/dailymed/`
- **REST API**: `https://dailymed.nlm.nih.gov/dailymed/services/v2/`
- **Usage**: Authoritative source for FDA package inserts, manufacturer label updates, and boxed warnings.

---

## 3. Storage Usage Summary

- `datasets/RxHandBD.zip`: 30.96 MB
- `datasets/rxhandbd/` (extracted images + CSVs): ~32.8 MB
- `datasets/drug-label-*.json.zip`: 286.7 MB
- `data/medical_knowledge/`: ~85 KB
- **Total Dataset Storage**: ~350 MB (Well within available 53.7 GB free space on disk)
