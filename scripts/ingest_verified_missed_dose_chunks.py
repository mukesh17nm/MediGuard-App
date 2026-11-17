#!/usr/bin/env python3
"""
Ingestion of verified clinical missed-dose counseling chunks.
Grounded in FDA DailyMed and MedlinePlus.
Generates gemini-embedding-001 1536-dim embeddings and performs idempotent upsert.
"""

import os
import sys
import json
import requests
import dotenv

dotenv.load_dotenv('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack/.env')

SUPABASE_URL = os.environ.get('SUPABASE_URL', '').rstrip('/')
SERVICE_ROLE_KEY = os.environ.get('SUPABASE_SERVICE_ROLE_KEY', '')
GEMINI_API_KEY = os.environ.get('GEMINI_API_KEY', '')
EMBEDDING_MODEL = 'gemini-embedding-001'

def get_gemini_embedding(text):
    endpoint = f"https://generativelanguage.googleapis.com/v1beta/models/{EMBEDDING_MODEL}:embedContent?key={GEMINI_API_KEY}"
    payload = {
        "model": f"models/{EMBEDDING_MODEL}",
        "content": {"parts": [{"text": text}]},
        "taskType": "RETRIEVAL_DOCUMENT",
        "outputDimensionality": 1536
    }
    resp = requests.post(endpoint, json=payload, timeout=30)
    if resp.status_code != 200:
        raise RuntimeError(f"Gemini embedding error HTTP {resp.status_code}: {resp.text}")
    values = resp.json().get('embedding', {}).get('values', [])
    if len(values) != 1536:
        raise ValueError(f"Expected 1536 dimensions, got {len(values)}")
    return values

def main():
    if not SUPABASE_URL or not SERVICE_ROLE_KEY or not GEMINI_API_KEY:
        print("[-] Missing environment variables.")
        sys.exit(1)

    with open('datasets/proposed_missed_dose_chunks_for_review.json', 'r', encoding='utf-8') as f:
        chunks = json.load(f)

    headers = {
        'apikey': SERVICE_ROLE_KEY,
        'Authorization': f"Bearer {SERVICE_ROLE_KEY}",
        'Content-Type': 'application/json',
        'Prefer': 'resolution=merge-duplicates'
    }

    print(f"[*] Processing {len(chunks)} verified missed-dose chunks...")
    for idx, chunk in enumerate(chunks):
        sid = chunk['source_identifier']
        print(f"[*] Generating embedding for {sid} ({chunk['drug_name']})...")
        embedding = get_gemini_embedding(f"{chunk['drug_name']} {chunk['clinical_section']}: {chunk['content']}")
        print(f"    [+] Embedding generated: {len(embedding)} dims.")

        record = {
            "drug_name": chunk['drug_name'],
            "brand_names": chunk.get('brand_names', []),
            "clinical_section": chunk['clinical_section'],
            "content": chunk['content'],
            "source_title": chunk['source_title'],
            "source_url": chunk['source_url'],
            "publication_date": chunk.get('publication_date', '2026-02-01'),
            "source_identifier": sid,
            "embedding_model": EMBEDDING_MODEL,
            "metadata": chunk.get('metadata', {}),
            "embedding": f"[{','.join(f'{x:.8g}' for x in embedding)}]"
        }

        url = f"{SUPABASE_URL}/rest/v1/medical_knowledge_chunks?on_conflict=source_identifier"
        resp = requests.post(url, headers=headers, json=[record], timeout=30)
        if resp.status_code in (200, 201):
            print(f"    [+] Successfully ingested {sid} into medical_knowledge_chunks (HTTP {resp.status_code})")
        else:
            print(f"    [-] Failed to ingest {sid}: HTTP {resp.status_code} - {resp.text}")

    # Verify total rows now
    count_resp = requests.get(
        f"{SUPABASE_URL}/rest/v1/medical_knowledge_chunks?select=id",
        headers={**headers, "Range": "0-0", "Prefer": "count=exact"}
    )
    content_range = count_resp.headers.get("content-range", "")
    total_rows = content_range.split("/")[-1] if "/" in content_range else "unknown"
    print(f"\n[+] Total rows in medical_knowledge_chunks now: {total_rows}")

if __name__ == '__main__':
    main()
