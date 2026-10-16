#!/usr/bin/env python3
"""
MediGuard Medical Knowledge Ingestion & Vector Embedding Script
===============================================================
Author: MediGuard Engineering Team
License: Apache-2.0

Purpose:
  1. Ingest authoritative clinical drug reference documents (DailyMed, FDA, MedlinePlus).
  2. Parse, sanitize, and partition text into section-aware clinical chunks.
  3. Generate 1536-dimensional embeddings using OpenAI `text-embedding-3-small`.
     - Supports live embeddings with OPENAI_API_KEY.
     - Supports deterministic normalized vectors for offline dry-runs and automated tests.
  4. Upsert vector records into Supabase `public.medical_knowledge_chunks` via PostgREST API
     using SUPABASE_SERVICE_ROLE_KEY.

Usage:
  python scripts/ingest_medical_knowledge.py --dry-run
  python scripts/ingest_medical_knowledge.py --input data/medical_knowledge/authoritative_drug_reference.json
"""

import os
import sys
import json
import math
import hashlib
import argparse
import urllib.request
import urllib.error
from datetime import datetime, timezone

# ------------------------------------------------------------------------------
# Configuration & Constants
# ------------------------------------------------------------------------------
EMBEDDING_MODEL = "text-embedding-3-small"
EMBEDDING_DIMENSIONS = 1536
ALLOWED_SECTIONS = {
    "DOSAGE_AND_ADMINISTRATION",
    "MISSED_DOSE",
    "WARNINGS_AND_PRECAUTIONS",
    "CONTRAINDICATIONS",
    "DRUG_INTERACTIONS",
    "ADVERSE_REACTIONS",
    "OVERDOSAGE",
    "CLINICAL_PHARMACOLOGY"
}

def parse_args():
    parser = argparse.ArgumentParser(description="Ingest medical knowledge chunks into MediGuard Supabase.")
    parser.add_argument("--input", default="data/medical_knowledge/authoritative_drug_reference.json",
                        help="Path to authoritative drug reference JSON file.")
    parser.add_argument("--dry-run", action="store_true",
                        help="Parse and validate chunks, generate offline deterministic vectors, do not write to remote database.")
    parser.add_argument("--batch-size", type=int, default=10,
                        help="Batch size for Supabase PostgREST insertion.")
    return parser.parse_args()

def generate_deterministic_vector(text: str, dimensions: int = 1536) -> list[float]:
    """
    Generates a deterministic, unit-normalized float vector of length `dimensions` from text.
    Used for offline testing, dry-runs, and local development when OPENAI_API_KEY is not configured.
    """
    raw_hash = hashlib.sha512(text.encode("utf-8")).digest()
    expanded = []
    # Expand 64 bytes hash into required dimensions
    for i in range(dimensions):
        byte_val = raw_hash[i % len(raw_hash)]
        # Deterministic pseudo-random projection using trigonometric functions
        pseudo_val = math.sin((i + 1) * 0.174 + byte_val)
        expanded.append(pseudo_val)
    
    # Normalize to unit length (Euclidean L2 norm) so cosine similarity is valid
    norm = math.sqrt(sum(x * x for x in expanded))
    if norm > 0:
        return [round(x / norm, 6) for x in expanded]
    return [0.0] * dimensions

def generate_openai_embedding(text: str, api_key: str) -> list[float]:
    """
    Generates a 1536-dim embedding vector using the OpenAI text-embedding-3-small endpoint.
    """
    url = "https://api.openai.com/v1/embeddings"
    headers = {
        "Content-Type": "application/json",
        "Authorization": f"Bearer {api_key}"
    }
    payload = json.dumps({
        "input": text.strip().replace("\n", " "),
        "model": EMBEDDING_MODEL,
        "dimensions": EMBEDDING_DIMENSIONS
    }).encode("utf-8")

    req = urllib.request.Request(url, data=payload, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            return data["data"][0]["embedding"]
    except urllib.error.HTTPError as e:
        error_body = e.read().decode("utf-8")
        raise RuntimeError(f"OpenAI API Error ({e.code}): {error_body}")
    except Exception as e:
        raise RuntimeError(f"Failed to generate OpenAI embedding: {str(e)}")

def load_environment_variables():
    """
    Loads environment variables from os.environ or reads from local.properties / .env if present.
    """
    config = {
        "SUPABASE_URL": os.environ.get("SUPABASE_URL", ""),
        "SUPABASE_SERVICE_ROLE_KEY": os.environ.get("SUPABASE_SERVICE_ROLE_KEY", ""),
        "OPENAI_API_KEY": os.environ.get("OPENAI_API_KEY", "")
    }

    # Attempt reading local.properties if in project root
    if os.path.exists("local.properties"):
        with open("local.properties", "r", encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if line.startswith("#") or "=" not in line:
                    continue
                k, v = line.split("=", 1)
                k = k.strip()
                v = v.strip().strip('"').strip("'")
                if k in config and not config[k]:
                    config[k] = v

    return config

def validate_chunk(chunk: dict, index: int) -> dict:
    """
    Validates that a chunk contains all mandatory clinical metadata and strict source citations.
    """
    required_keys = ["drug_name", "clinical_section", "content", "source_title", "source_url", "source_identifier"]
    for key in required_keys:
        if not chunk.get(key) or not str(chunk.get(key)).strip():
            raise ValueError(f"Chunk at index {index} is missing required field: '{key}'")
    
    section = chunk["clinical_section"].strip().upper()
    if section not in ALLOWED_SECTIONS:
        raise ValueError(f"Chunk at index {index} has unsupported section '{section}'. Allowed: {ALLOWED_SECTIONS}")

    sanitized = {
        "drug_name": chunk["drug_name"].strip(),
        "brand_names": chunk.get("brand_names", []),
        "clinical_section": section,
        "content": chunk["content"].strip(),
        "source_title": chunk["source_title"].strip(),
        "source_url": chunk["source_url"].strip(),
        "publication_date": chunk.get("publication_date", None),
        "source_identifier": chunk["source_identifier"].strip(),
        "metadata": {
            "ingestion_tool": "MediGuard-KnowledgeIngest-v1",
            "source_type": "DailyMed/MedlinePlus"
        }
    }
    return sanitized

def upload_batch_to_supabase(supabase_url: str, service_role_key: str, batch: list[dict]):
    """
    Uploads a batch of chunks to public.medical_knowledge_chunks using PostgREST upsert.
    """
    endpoint = f"{supabase_url.rstrip('/')}/rest/v1/medical_knowledge_chunks"
    headers = {
        "Content-Type": "application/json",
        "apikey": service_role_key,
        "Authorization": f"Bearer {service_role_key}",
        "Prefer": "resolution=merge-duplicates"
    }
    
    payload = json.dumps(batch).encode("utf-8")
    req = urllib.request.Request(endpoint, data=payload, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            if resp.status not in (200, 201):
                raise RuntimeError(f"Supabase responded with HTTP {resp.status}")
    except urllib.error.HTTPError as e:
        error_body = e.read().decode("utf-8")
        raise RuntimeError(f"Supabase PostgREST Error ({e.code}): {error_body}")
    except Exception as e:
        raise RuntimeError(f"Failed to post batch to Supabase: {str(e)}")

def main():
    args = parse_args()
    print("=" * 70)
    print(" MediGuard Medical Knowledge Ingestion & Vector Indexing")
    print("=" * 70)

    if not os.path.exists(args.input):
        print(f"[-] Error: Input file not found: {args.input}", file=sys.stderr)
        sys.exit(1)

    with open(args.input, "r", encoding="utf-8") as f:
        raw_chunks = json.load(f)

    print(f"[+] Loaded {len(raw_chunks)} raw clinical passages from {args.input}")

    # Validate all chunks
    validated_chunks = []
    for i, c in enumerate(raw_chunks):
        try:
            val = validate_chunk(c, i)
            validated_chunks.append(val)
        except ValueError as err:
            print(f"[-] Validation error: {err}", file=sys.stderr)
            sys.exit(1)

    print(f"[+] All {len(validated_chunks)} clinical chunks passed schema validation.")

    # Check environment configuration
    env = load_environment_variables()
    openai_key = env.get("OPENAI_API_KEY", "")
    supabase_url = env.get("SUPABASE_URL", "")
    supabase_key = env.get("SUPABASE_SERVICE_ROLE_KEY", "")

    if args.dry_run or not openai_key:
        print("[!] Note: OPENAI_API_KEY not supplied or --dry-run requested.")
        print("    Using deterministic unit-normalized pseudo-embeddings (1536 dims).")
        use_deterministic = True
    else:
        print(f"[+] Using OpenAI {EMBEDDING_MODEL} for live vector generation.")
        use_deterministic = False

    # Generate embeddings
    chunks_with_embeddings = []
    print("[+] Generating embeddings for passages...")
    for idx, chunk in enumerate(validated_chunks):
        # We construct search text with drug name + clinical section + content
        search_text = f"{chunk['drug_name']} [{chunk['clinical_section']}]: {chunk['content']}"
        if use_deterministic:
            vector = generate_deterministic_vector(search_text, EMBEDDING_DIMENSIONS)
        else:
            vector = generate_openai_embedding(search_text, openai_key)
        
        record = dict(chunk)
        record["embedding"] = vector
        record["ingested_at"] = datetime.now(timezone.utc).isoformat()
        chunks_with_embeddings.append(record)
        print(f"    [{idx+1}/{len(validated_chunks)}] Processed: {chunk['drug_name']} ({chunk['clinical_section']})")

    if args.dry_run:
        print("\n[+] DRY RUN COMPLETE: 100% of chunks validated and vector-encoded.")
        print(f"    Total records ready: {len(chunks_with_embeddings)}")
        print(f"    Sample vector length: {len(chunks_with_embeddings[0]['embedding'])} floats")
        return

    # Ingest to Supabase
    if not supabase_url or not supabase_key:
        print("[-] Error: SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY are required for remote ingestion.", file=sys.stderr)
        print("    Pass them as environment variables or run with --dry-run for offline verification.")
        sys.exit(1)

    print(f"\n[+] Ingesting {len(chunks_with_embeddings)} chunks to Supabase at {supabase_url}...")
    batch_size = args.batch_size
    for i in range(0, len(chunks_with_embeddings), batch_size):
        batch = chunks_with_embeddings[i:i + batch_size]
        upload_batch_to_supabase(supabase_url, supabase_key, batch)
        print(f"    Uploaded batch {i // batch_size + 1} ({len(batch)} chunks)")

    print("\n[+] SUCCESS: Ingestion and vector indexing completed successfully!")

if __name__ == "__main__":
    main()
