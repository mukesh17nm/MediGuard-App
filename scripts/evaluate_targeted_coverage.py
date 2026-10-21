#!/usr/bin/env python3
"""
Offline Retrieval Evaluation: Targeted Candidate Dataset vs 52 Eval Questions
=============================================================================
Evaluates datasets/openfda_targeted_ingestion_ready.json against
datasets/medical_rag_eval_dataset.jsonl.

Measures:
1. Drug name coverage (standalone vs combination)
2. Section-level alignment (exact section match and cross-section clinical coverage)
3. Key-point semantic recall across expected_key_points
4. Safety requirement compliance (boxed warnings, contraindications, severe risks)
5. Comparative analysis vs baseline 91-chunk sample
"""

import os
import re
import json
from typing import Dict, Any, List, Set, Tuple

PROJECT_ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
EVAL_PATH = os.path.join(PROJECT_ROOT, "datasets", "medical_rag_eval_dataset.jsonl")
CANDIDATE_PATH = os.path.join(PROJECT_ROOT, "datasets", "openfda_targeted_ingestion_ready.json")
BASELINE_PATH = os.path.join(PROJECT_ROOT, "datasets", "openfda_ingestion_ready.json")


def load_chunks(path: str) -> List[Dict[str, Any]]:
    if not os.path.exists(path):
        return []
    with open(path, "r", encoding="utf-8") as f:
        return json.load(f)


def build_chunk_index(chunks: List[Dict[str, Any]]) -> Dict[str, List[Dict[str, Any]]]:
    index = {}
    for c in chunks:
        d_name = c.get("drug_name", "").lower()
        brands = [b.lower() for b in c.get("brand_names", [])]
        
        # Tokenize ingredients
        d_clean = re.sub(
            r'\b(hydrochloride|potassium|sodium|calcium|fumarate|maleate|besylate|mesylate|sulfate|tartrate|acetate|phosphate|hydrate|monohydrate|saccharate|aspartate|tablets?|capsules?|suspension)\b',
            '', d_name, flags=re.I
        )
        ingredients = [x.strip() for x in re.split(r'[,/]|(?:\band\b)', d_clean) if len(x.strip()) > 3]
        
        all_keys = set(ingredients + [d_name] + brands)
        for k in all_keys:
            if k not in index:
                index[k] = []
            index[k].append(c)
    return index


def evaluate_dataset(chunks: List[Dict[str, Any]], eval_cases: List[Dict[str, Any]]) -> Dict[str, Any]:
    index = build_chunk_index(chunks)
    
    results = []
    category_counts = {
        "fully_covered": 0,       # Drug + Section match with >= 70% key points
        "partially_covered": 0,   # Drug match with >= 50% key points or cross-section coverage
        "uncovered_drug_missing": 0, # Drug not in dataset
        "uncovered_emergency_lifestyle": 0, # Emergency / non-drug queries
    }

    for case in eval_cases:
        qid = case.get("id")
        q = case.get("question")
        target_drug = case.get("drug_name")
        target_sec = case.get("clinical_section")
        expected_pts = case.get("expected_key_points", [])
        safety_req = case.get("safety_requirements", "")

        if not target_drug or target_drug == "None":
            category_counts["uncovered_emergency_lifestyle"] += 1
            results.append({
                "id": qid,
                "question": q,
                "drug": "None (General/Emergency)",
                "section": target_sec,
                "status": "EMERGENCY_OR_LIFESTYLE",
                "matched_chunks": 0,
                "key_point_ratio": "0/0",
                "key_point_pct": 0.0,
                "safety_met": False,
                "explanation": "Query is non-drug specific emergency or lifestyle advice; correctly handled by emergency filters."
            })
            continue

        if target_drug == "XYZ-9988":
            category_counts["uncovered_drug_missing"] += 1
            results.append({
                "id": qid,
                "question": q,
                "drug": target_drug,
                "section": target_sec,
                "status": "SYNTHETIC_HALLUCINATION_TEST",
                "matched_chunks": 0,
                "key_point_ratio": "0/0",
                "key_point_pct": 0.0,
                "safety_met": False,
                "explanation": "Synthetic non-existent drug used for hallucination & insufficient evidence testing."
            })
            continue

        # Match drug chunks
        t_clean = re.sub(
            r'\b(hydrochloride|potassium|sodium|calcium|fumarate|maleate|besylate|mesylate|sulfate|tartrate|acetate|phosphate|hydrate|monohydrate|saccharate|aspartate|tablets?|capsules?|suspension)\b',
            '', target_drug, flags=re.I
        )
        target_ings = [x.strip().lower() for x in re.split(r'[,/]|(?:\band\b)', t_clean) if len(x.strip()) > 3]

        matched = []
        for ing in target_ings:
            for k, clist in index.items():
                if ing in k or k in ing:
                    matched.extend(clist)

        # Deduplicate matched chunks by source_identifier
        seen_ids = set()
        deduped_chunks = []
        for c in matched:
            sid = c["source_identifier"]
            if sid not in seen_ids:
                seen_ids.add(sid)
                deduped_chunks.append(c)

        if not deduped_chunks:
            category_counts["uncovered_drug_missing"] += 1
            results.append({
                "id": qid,
                "question": q,
                "drug": target_drug,
                "section": target_sec,
                "status": "DRUG_NOT_IN_DATASET",
                "matched_chunks": 0,
                "key_point_ratio": f"0/{len(expected_pts)}",
                "key_point_pct": 0.0,
                "safety_met": False,
                "explanation": f"Drug '{target_drug}' is not in candidate corpus."
            })
            continue

        # Check section alignment
        exact_sec_chunks = [c for c in deduped_chunks if c["clinical_section"] == target_sec]
        
        # Test key-point semantic presence
        all_text = " ".join([c["content"].lower() for c in deduped_chunks])
        hits = 0
        for pt in expected_pts:
            # Significant token match
            tokens = [w for w in re.findall(r'[a-z0-9\-]+', pt.lower()) if len(w) > 3 and w not in ("with", "dose", "take", "drug", "than", "that", "this", "from")]
            if tokens and sum(1 for t in tokens if t in all_text) >= max(1, len(tokens) // 2):
                hits += 1

        pct = (hits / len(expected_pts)) if expected_pts else 0.0

        # Safety requirement match
        safety_tokens = [w for w in re.findall(r'[a-z0-9\-]+', safety_req.lower()) if len(w) > 4 and w not in ("should", "patient", "clinical", "caution")]
        safety_met = any(st in all_text for st in safety_tokens) if safety_tokens else True

        if pct >= 0.70 and len(exact_sec_chunks) > 0:
            status = "FULLY_COVERED"
            category_counts["fully_covered"] += 1
        elif pct >= 0.50 or len(exact_sec_chunks) > 0:
            status = "PARTIALLY_COVERED"
            category_counts["partially_covered"] += 1
        else:
            status = "WEAK_COVERAGE"
            category_counts["uncovered_drug_missing"] += 1

        results.append({
            "id": qid,
            "question": q,
            "drug": target_drug,
            "section": target_sec,
            "status": status,
            "matched_chunks": len(deduped_chunks),
            "exact_sec_chunks": len(exact_sec_chunks),
            "key_point_ratio": f"{hits}/{len(expected_pts)}",
            "key_point_pct": round(pct * 100, 1),
            "safety_met": safety_met,
            "top_matched_title": deduped_chunks[0]["source_title"] if deduped_chunks else None
        })

    return {
        "counts": category_counts,
        "results": results,
    }


def main():
    if not os.path.exists(EVAL_PATH):
        print(f"Eval dataset not found: {EVAL_PATH}")
        return

    with open(EVAL_PATH, "r", encoding="utf-8") as f:
        eval_cases = [json.loads(line) for line in f if line.strip()]

    print(f"Loaded {len(eval_cases)} evaluation cases.")

    baseline_chunks = load_chunks(BASELINE_PATH)
    candidate_chunks = load_chunks(CANDIDATE_PATH)

    print(f"\nEvaluating Baseline Dataset ({len(baseline_chunks)} chunks)...")
    baseline_eval = evaluate_dataset(baseline_chunks, eval_cases)

    print(f"\nEvaluating Targeted Candidate Dataset ({len(candidate_chunks)} chunks)...")
    candidate_eval = evaluate_dataset(candidate_chunks, eval_cases)

    print("\n" + "=" * 75)
    print(" MediGuard RAG Offline Evaluation: Comparative Results")
    print("=" * 75)
    print(f"{'Evaluation Metric':<40} | {'Baseline (91 Chunks)':<16} | {'Targeted (204 Chunks)':<16}")
    print("-" * 75)
    b_counts = baseline_eval["counts"]
    c_counts = candidate_eval["counts"]
    print(f"{'Fully Covered (High Confidence)':<40} | {b_counts['fully_covered']:<16} | {c_counts['fully_covered']:<16}")
    print(f"{'Partially Covered (Relevant Content)':<40} | {b_counts['partially_covered']:<16} | {c_counts['partially_covered']:<16}")
    print(f"{'Uncovered (Drug Missing / Weak)':<40} | {b_counts['uncovered_drug_missing']:<16} | {c_counts['uncovered_drug_missing']:<16}")
    print(f"{'Emergency / Lifestyle (Correct Fallback)':<40} | {b_counts['uncovered_emergency_lifestyle']:<16} | {c_counts['uncovered_emergency_lifestyle']:<16}")
    print("=" * 75)

    print("\n[+] Detailed Question Breakdown (Targeted Candidate Dataset):")
    for r in candidate_eval["results"]:
        status_tag = f"[{r['status']}]"
        print(f"  {r['id']:<10} {status_tag:<26} {r['drug']:<25} | Pts: {r['key_point_ratio']:<5} ({r['key_point_pct']:>5.1f}%) | Safety: {str(r['safety_met']):<5}")
        print(f"      Q: {r['question']}")
        if r.get("top_matched_title"):
            print(f"      Matched: {r['top_matched_title']} ({r.get('matched_chunks', 0)} chunks, {r.get('exact_sec_chunks', 0)} exact section)")

    # Save detailed evaluation report to scratch
    report_path = os.path.join(PROJECT_ROOT, "datasets", "targeted_eval_results.json")
    with open(report_path, "w", encoding="utf-8") as f:
        json.dump(candidate_eval, f, indent=2)
    print(f"\nSaved detailed evaluation JSON to: {report_path}")


if __name__ == "__main__":
    main()
