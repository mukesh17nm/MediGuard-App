#!/usr/bin/env python3
"""
MediGuard Medical Knowledge Ingestion & Gemini Vector Embedding Script
======================================================================
Features:
1. Validates medical knowledge passages against clinical schema.
2. Generates Google Gemini embeddings with 1536 dimensions (MRL).
3. Bounded retry client handling transient read timeouts, HTTP 429, and HTTP 5xx.
4. Safe incremental batch ingestion (default batch size 5) preserving partial progress.
5. Persistent local checkpointing allowing seamless resumption after network drops.
6. Offline dry-run with deterministic pseudo-test vectors (zero network calls).
7. Uploads real Gemini embeddings to Supabase with idempotent upserts on source_identifier.
8. Complete secret masking preventing API key and service role leaks.

Required for live ingestion:
    GEMINI_API_KEY (or GOOGLE_API_KEY)
    SUPABASE_URL
    SUPABASE_SERVICE_ROLE_KEY

Usage:
    python scripts/ingest_medical_knowledge.py --dry-run
    python scripts/ingest_medical_knowledge.py --batch-size 5
    python scripts/ingest_medical_knowledge.py --timeout 90 --max-retries 4
"""

import os
import sys
import json
import math
import time
import random
import socket
import ssl
import hashlib
import argparse
import http.client
import urllib.request
import urllib.error
from datetime import datetime, timezone

# ------------------------------------------------------------------------------
# Configuration & Constants
# ------------------------------------------------------------------------------

EMBEDDING_MODEL = "gemini-embedding-001"
EMBEDDING_DIMENSIONS = 1536
TASK_TYPE = "RETRIEVAL_DOCUMENT"

DEFAULT_TIMEOUT = 90.0
DEFAULT_MAX_RETRIES = 4
DEFAULT_RETRY_DELAY = 2.0
DEFAULT_BACKOFF_FACTOR = 2.0
DEFAULT_MAX_DELAY = 60.0
DEFAULT_BATCH_SIZE = 5
DEFAULT_CHECKPOINT_PATH = ".ingest_checkpoint.json"

ALLOWED_SECTIONS = {
    "INDICATIONS_AND_USAGE",
    "DOSAGE_AND_ADMINISTRATION",
    "MISSED_DOSE",
    "WARNINGS_AND_PRECAUTIONS",
    "CONTRAINDICATIONS",
    "DRUG_INTERACTIONS",
    "ADVERSE_REACTIONS",
    "OVERDOSAGE",
    "CLINICAL_PHARMACOLOGY",
}


# ------------------------------------------------------------------------------
# Command-Line Arguments
# ------------------------------------------------------------------------------

def parse_args():
    parser = argparse.ArgumentParser(
        description="MediGuard medical knowledge ingestion using Google Gemini embeddings."
    )

    parser.add_argument(
        "--input",
        default="data/medical_knowledge/authoritative_drug_reference.json",
        help="Path to the medical knowledge JSON file (default: data/medical_knowledge/authoritative_drug_reference.json).",
    )

    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Validate passages and generate offline test vectors without calling Gemini or Supabase.",
    )

    parser.add_argument(
        "--batch-size",
        type=int,
        default=DEFAULT_BATCH_SIZE,
        help=f"Number of records per incremental batch (default: {DEFAULT_BATCH_SIZE}).",
    )

    parser.add_argument(
        "--timeout",
        type=float,
        default=float(os.environ.get("GEMINI_TIMEOUT_SECONDS", DEFAULT_TIMEOUT)),
        help=f"Gemini API request timeout in seconds (default: {DEFAULT_TIMEOUT}s).",
    )

    parser.add_argument(
        "--max-retries",
        type=int,
        default=int(os.environ.get("GEMINI_MAX_RETRIES", DEFAULT_MAX_RETRIES)),
        help=f"Maximum retry attempts for transient Gemini failures (default: {DEFAULT_MAX_RETRIES}).",
    )

    parser.add_argument(
        "--retry-delay",
        type=float,
        default=DEFAULT_RETRY_DELAY,
        help=f"Initial retry backoff delay in seconds (default: {DEFAULT_RETRY_DELAY}s).",
    )

    parser.add_argument(
        "--checkpoint-file",
        default=DEFAULT_CHECKPOINT_PATH,
        help=f"Path to local checkpoint file (default: {DEFAULT_CHECKPOINT_PATH}).",
    )

    parser.add_argument(
        "--no-checkpoint",
        action="store_true",
        help="Disable reading/writing local checkpoint files.",
    )

    parser.add_argument(
        "--force-all",
        action="store_true",
        help="Ignore existing checkpoint and re-process all passages from the start.",
    )

    return parser.parse_args()


# ------------------------------------------------------------------------------
# Deterministic Test Vectors (Offline Dry-Run Only)
# ------------------------------------------------------------------------------

def generate_deterministic_vector(text, dimensions=EMBEDDING_DIMENSIONS):
    """
    Generates normalized pseudo-vectors for offline testing.

    IMPORTANT:
    These are NOT real Gemini embeddings.
    Never upload them as medical knowledge embeddings.
    """
    if dimensions <= 0:
        raise ValueError("Dimensions must be greater than zero.")

    raw_hash = hashlib.sha512(text.encode("utf-8")).digest()
    values = []

    for i in range(dimensions):
        byte_value = raw_hash[i % len(raw_hash)]
        value = math.sin((i + 1) * 0.174 + byte_value)
        values.append(value)

    norm = math.sqrt(sum(value * value for value in values))
    if norm == 0:
        return [0.0] * dimensions

    return [round(value / norm, 6) for value in values]


# ------------------------------------------------------------------------------
# Secret Masking
# ------------------------------------------------------------------------------

def mask_secret(text, secrets):
    """
    Sanitizes strings to ensure sensitive API keys or service role secrets
    are never leaked in stdout, stderr, logs, or exception tracebacks.
    """
    if not text:
        return ""
    result = str(text)
    for s in secrets:
        if s and isinstance(s, str) and len(s) > 4:
            result = result.replace(s, "[REDACTED]")
    return result


# ------------------------------------------------------------------------------
# Transient Error Classifiers & Backoff Calculation
# ------------------------------------------------------------------------------

def is_transient_http_error(code: int) -> bool:
    """Returns True if the HTTP status indicates a temporary rate-limit or server error."""
    return code in (429, 500, 502, 503, 504)


def is_transient_network_error(exc: Exception) -> bool:
    """Returns True if an exception represents a transient socket or transport timeout."""
    if isinstance(exc, (TimeoutError, socket.timeout, ConnectionResetError, ssl.SSLError)):
        return True
    if isinstance(exc, (http.client.RemoteDisconnected, http.client.IncompleteRead)):
        return True
    if isinstance(exc, urllib.error.URLError):
        reason = exc.reason
        if isinstance(reason, (TimeoutError, socket.timeout, ConnectionResetError, ssl.SSLError)):
            return True
        reason_str = str(reason).lower()
        if any(term in reason_str for term in ("timed out", "timeout", "connection reset", "broken pipe", "temporary failure")):
            return True
    return False


def parse_retry_after(header_value, max_delay=DEFAULT_MAX_DELAY) -> float | None:
    """Parses a Retry-After response header in seconds."""
    if not header_value:
        return None
    header_str = str(header_value).strip()
    try:
        val = float(header_str)
        if val > 0:
            return min(val, max_delay)
    except (ValueError, TypeError):
        pass
    return None


def calculate_retry_delay(
    attempt: int,
    initial_delay: float = DEFAULT_RETRY_DELAY,
    backoff_factor: float = DEFAULT_BACKOFF_FACTOR,
    max_delay: float = DEFAULT_MAX_DELAY,
    retry_after: float | None = None
) -> float:
    """Calculates exponential backoff delay with jitter, respecting Retry-After."""
    if retry_after is not None and retry_after > 0:
        return min(float(retry_after), max_delay)
    raw_delay = initial_delay * (backoff_factor ** attempt)
    jitter = random.uniform(0.8, 1.2)
    return min(raw_delay * jitter, max_delay)


# ------------------------------------------------------------------------------
# Gemini Embedding Generation with Bounded Retries
# ------------------------------------------------------------------------------

def generate_gemini_embedding(
    text,
    api_key,
    task_type=TASK_TYPE,
    title=None,
    timeout=DEFAULT_TIMEOUT,
    max_retries=DEFAULT_MAX_RETRIES,
    initial_delay=DEFAULT_RETRY_DELAY,
    backoff_factor=DEFAULT_BACKOFF_FACTOR,
    max_delay=DEFAULT_MAX_DELAY,
    sleep_fn=time.sleep
):
    """
    Generates a 1536-dimensional Google Gemini embedding with bounded retries,
    exponential backoff, jitter, and timeout handling.
    """
    if not api_key:
        raise ValueError("Gemini API key is missing.")

    url = f"https://generativelanguage.googleapis.com/v1beta/models/{EMBEDDING_MODEL}:embedContent"
    headers = {
        "Content-Type": "application/json",
        "x-goog-api-key": api_key,
    }

    payload = {
        "model": f"models/{EMBEDDING_MODEL}",
        "content": {
            "parts": [{"text": text.strip()}]
        },
        "taskType": task_type,
        "outputDimensionality": EMBEDDING_DIMENSIONS,
    }

    if title:
        payload["title"] = title[:200]

    request = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers=headers,
        method="POST",
    )

    last_error_message = None

    for attempt in range(max_retries + 1):
        try:
            with urllib.request.urlopen(request, timeout=timeout) as response:
                response_body = response.read().decode("utf-8", errors="replace")
                data = json.loads(response_body)

            values = data.get("embedding", {}).get("values", [])

            if not isinstance(values, list) or len(values) != EMBEDDING_DIMENSIONS:
                actual_len = len(values) if isinstance(values, list) else 0
                raise ValueError(f"Expected {EMBEDDING_DIMENSIONS} dimensions, received {actual_len}.")

            if not all(isinstance(v, (int, float)) and math.isfinite(v) for v in values):
                raise ValueError("Gemini returned invalid (non-finite or non-numeric) embedding values.")

            return [float(v) for v in values]

        except ValueError as val_err:
            # Permanent data/validation error - do not retry malformed response
            raise ValueError(f"Invalid Gemini response: {mask_secret(str(val_err), [api_key])}") from None

        except urllib.error.HTTPError as error:
            error_body = mask_secret(error.read().decode("utf-8", errors="replace"), [api_key])
            last_error_message = f"Gemini API error ({error.code}): {error_body}"

            # Non-transient client/auth errors (400, 401, 403, 404): fail immediately
            if not is_transient_http_error(error.code):
                raise RuntimeError(last_error_message) from None

            if attempt < max_retries:
                retry_after = parse_retry_after(error.headers.get("Retry-After"), max_delay=max_delay)
                delay = calculate_retry_delay(
                    attempt,
                    initial_delay=initial_delay,
                    backoff_factor=backoff_factor,
                    max_delay=max_delay,
                    retry_after=retry_after
                )
                print(f"    [!] Gemini transient HTTP {error.code}. Retrying ({attempt + 1}/{max_retries}) in {delay:.1f}s...")
                sleep_fn(delay)
                continue

            raise RuntimeError(f"Failed to generate Gemini embedding after {max_retries + 1} attempts: {last_error_message}") from None

        except Exception as exc:
            safe_msg = mask_secret(str(exc), [api_key])
            last_error_message = safe_msg

            if is_transient_network_error(exc) and attempt < max_retries:
                delay = calculate_retry_delay(
                    attempt,
                    initial_delay=initial_delay,
                    backoff_factor=backoff_factor,
                    max_delay=max_delay
                )
                print(f"    [!] Gemini network/timeout failure ({safe_msg}). Retrying ({attempt + 1}/{max_retries}) in {delay:.1f}s...")
                sleep_fn(delay)
                continue

            raise RuntimeError(f"Failed to generate Gemini embedding after {attempt + 1} attempts: {safe_msg}") from None

    raise RuntimeError(f"Failed to generate Gemini embedding after {max_retries + 1} attempts: {last_error_message}")


# ------------------------------------------------------------------------------
# Environment Configuration
# ------------------------------------------------------------------------------

def load_environment_variables():
    """
    Reads environment variables first.
    Missing values can be loaded from local.properties.
    """
    config = {
        "SUPABASE_URL": os.environ.get("SUPABASE_URL", ""),
        "SUPABASE_SERVICE_ROLE_KEY": os.environ.get("SUPABASE_SERVICE_ROLE_KEY", ""),
        "GEMINI_API_KEY": os.environ.get("GEMINI_API_KEY", os.environ.get("GOOGLE_API_KEY", "")),
    }

    if os.path.exists("local.properties"):
        with open("local.properties", "r", encoding="utf-8") as file:
            for line in file:
                line = line.strip()
                if not line or line.startswith("#") or "=" not in line:
                    continue
                key, value = line.split("=", 1)
                key = key.strip()
                value = (
                    value.strip()
                    .strip('"')
                    .strip("'")
                    .replace(r"\:", ":")
                )
                if key in ("GEMINI_API_KEY", "GOOGLE_API_KEY") and not config["GEMINI_API_KEY"]:
                    config["GEMINI_API_KEY"] = value
                elif key in config and not config[key]:
                    config[key] = value

    return config


# ------------------------------------------------------------------------------
# Chunk Validation
# ------------------------------------------------------------------------------

def validate_chunk(chunk, index):
    """Validates and sanitizes one input clinical record."""
    required_keys = [
        "drug_name",
        "clinical_section",
        "content",
        "source_title",
        "source_url",
        "source_identifier",
    ]

    for key in required_keys:
        if not chunk.get(key) or not str(chunk[key]).strip():
            raise ValueError(f"Chunk {index} is missing required field: {key}")

    section = str(chunk["clinical_section"]).strip().upper()
    if section not in ALLOWED_SECTIONS:
        raise ValueError(f"Chunk {index} has unsupported section: {section}")

    brand_names = chunk.get("brand_names", [])
    if brand_names is None:
        brand_names = []
    if not isinstance(brand_names, list):
        raise ValueError(f"Chunk {index}: brand_names must be a list.")
    if not all(isinstance(name, str) for name in brand_names):
        raise ValueError(f"Chunk {index}: every brand name must be a string.")

    source_url = str(chunk["source_url"]).strip()
    if not source_url.startswith(("https://", "http://")):
        raise ValueError(f"Chunk {index}: source_url must be an HTTP(S) URL.")

    return {
        "drug_name": str(chunk["drug_name"]).strip(),
        "brand_names": [name.strip() for name in brand_names if name.strip()],
        "clinical_section": section,
        "content": str(chunk["content"]).strip(),
        "source_title": str(chunk["source_title"]).strip(),
        "source_url": source_url,
        "publication_date": chunk.get("publication_date"),
        "source_identifier": str(chunk["source_identifier"]).strip(),
    }


# ------------------------------------------------------------------------------
# Supabase Request Construction & Resilient Upload
# ------------------------------------------------------------------------------

def build_upsert_request(supabase_url, service_role_key, batch):
    """Builds the Supabase REST upsert request targeting ?on_conflict=source_identifier."""
    endpoint = (
        f"{supabase_url.rstrip('/')}"
        "/rest/v1/medical_knowledge_chunks"
        "?on_conflict=source_identifier"
    )

    headers = {
        "Content-Type": "application/json",
        "apikey": service_role_key,
        "Authorization": f"Bearer {service_role_key}",
        "Prefer": "resolution=merge-duplicates",
    }

    payload = json.dumps(batch).encode("utf-8")
    return urllib.request.Request(endpoint, data=payload, headers=headers, method="POST")


def upload_batch_to_supabase(
    supabase_url,
    service_role_key,
    batch,
    timeout=30.0,
    max_retries=3,
    initial_delay=DEFAULT_RETRY_DELAY,
    sleep_fn=time.sleep
):
    """
    Uploads one batch to Supabase with retries for transient errors.
    Fails immediately on permanent 4xx client/authorization errors.
    """
    request = build_upsert_request(supabase_url, service_role_key, batch)
    last_error = None

    for attempt in range(max_retries + 1):
        try:
            with urllib.request.urlopen(request, timeout=timeout) as response:
                if response.status in (200, 201, 204):
                    return response.status
                raise RuntimeError(f"Supabase returned unexpected HTTP {response.status}.")

        except urllib.error.HTTPError as error:
            error_body = mask_secret(error.read().decode("utf-8", errors="replace"), [service_role_key])
            last_error = f"Supabase HTTP {error.code}: {error_body}"

            if not is_transient_http_error(error.code):
                raise RuntimeError(f"Supabase REST error ({error.code}): {error_body}") from None

            if attempt < max_retries:
                retry_after = parse_retry_after(error.headers.get("Retry-After"))
                delay = calculate_retry_delay(attempt, initial_delay=initial_delay, retry_after=retry_after)
                print(f"    [!] Supabase transient error ({error.code}). Retrying ({attempt + 1}/{max_retries}) in {delay:.1f}s...")
                sleep_fn(delay)
                continue

            raise RuntimeError(f"Supabase upload failed after {max_retries + 1} attempts: {last_error}") from None

        except Exception as error:
            safe_msg = mask_secret(str(error), [service_role_key])
            last_error = safe_msg

            if is_transient_network_error(error) and attempt < max_retries:
                delay = calculate_retry_delay(attempt, initial_delay=initial_delay)
                print(f"    [!] Supabase connection error ({safe_msg}). Retrying ({attempt + 1}/{max_retries}) in {delay:.1f}s...")
                sleep_fn(delay)
                continue

            raise RuntimeError(f"Failed to upload batch to Supabase: {safe_msg}") from None

    raise RuntimeError(f"Failed to upload batch to Supabase after {max_retries + 1} attempts: {last_error}")


# ------------------------------------------------------------------------------
# Checkpointing
# ------------------------------------------------------------------------------

def load_checkpoint(checkpoint_path, expected_dataset_path, expected_model, expected_dimensions, all_source_identifiers):
    """
    Loads and validates a local ingestion checkpoint.
    Returns set of already verified source_identifiers.
    """
    if not checkpoint_path or not os.path.isfile(checkpoint_path):
        return set()

    try:
        with open(checkpoint_path, "r", encoding="utf-8") as f:
            data = json.load(f)
    except Exception:
        return set()

    if not isinstance(data, dict):
        return set()

    norm_expected = os.path.normpath(expected_dataset_path)
    norm_actual = os.path.normpath(data.get("dataset_path", ""))
    if norm_actual != norm_expected:
        return set()

    if data.get("embedding_model") != expected_model:
        return set()

    if data.get("dimensions") != expected_dimensions:
        return set()

    completed = data.get("completed_identifiers", [])
    if not isinstance(completed, list):
        return set()

    return {ident for ident in completed if isinstance(ident, str) and ident in all_source_identifiers}


def save_checkpoint(checkpoint_path, dataset_path, embedding_model, dimensions, completed_identifiers):
    """Atomically writes verified progress metadata to local checkpoint file."""
    if not checkpoint_path:
        return

    payload = {
        "version": 1,
        "dataset_path": dataset_path,
        "embedding_model": embedding_model,
        "dimensions": dimensions,
        "completed_identifiers": sorted(list(set(completed_identifiers))),
        "last_updated": datetime.now(timezone.utc).isoformat(),
    }

    temp_path = f"{checkpoint_path}.tmp"
    try:
        with open(temp_path, "w", encoding="utf-8") as f:
            json.dump(payload, f, indent=2)
        os.replace(temp_path, checkpoint_path)
    except Exception:
        pass


# ------------------------------------------------------------------------------
# Incremental Batch Processing Workflow
# ------------------------------------------------------------------------------

def process_incremental_batches(
    validated_chunks,
    gemini_key,
    supabase_url,
    supabase_key,
    batch_size=DEFAULT_BATCH_SIZE,
    timeout=DEFAULT_TIMEOUT,
    max_retries=DEFAULT_MAX_RETRIES,
    initial_delay=DEFAULT_RETRY_DELAY,
    use_deterministic=False,
    checkpoint_file=None,
    force_all=False,
    dataset_path="data/medical_knowledge/authoritative_drug_reference.json",
    sleep_fn=time.sleep
):
    """
    Processes chunks incrementally in small batches:
    1. Embeds a batch using Gemini (with bounded retries).
    2. Immediately uploads that batch to Supabase.
    3. Confirms upload before updating checkpoint and proceeding.
    """
    total_chunks = len(validated_chunks)
    all_identifiers = {c["source_identifier"] for c in validated_chunks}

    completed_identifiers = set()
    if checkpoint_file and not force_all and not use_deterministic:
        completed_identifiers = load_checkpoint(
            checkpoint_file,
            dataset_path,
            EMBEDDING_MODEL,
            EMBEDDING_DIMENSIONS,
            all_identifiers
        )
        if completed_identifiers:
            print(f"[+] Resuming from checkpoint: {len(completed_identifiers)}/{total_chunks} passages already verified in Supabase.")

    initial_completed_count = len(completed_identifiers)
    pending_chunks = [c for c in validated_chunks if c["source_identifier"] not in completed_identifiers]

    if not pending_chunks:
        print("[+] All clinical passages are already uploaded and confirmed in Supabase.")
        return {
            "total_chunks": total_chunks,
            "uploaded_chunks": 0,
            "previously_completed": initial_completed_count,
            "success": True,
        }

    total_uploaded = initial_completed_count
    batches = [pending_chunks[i:i + batch_size] for i in range(0, len(pending_chunks), batch_size)]

    for batch_idx, batch in enumerate(batches, start=1):
        print(f"\n[+] Batch {batch_idx}/{len(batches)} ({len(batch)} passages): generating embeddings...")
        batch_records = []

        for chunk_idx, chunk in enumerate(batch, start=1):
            search_text = f"{chunk['drug_name']} [{chunk['clinical_section']}]: {chunk['content']}"
            title = f"{chunk['drug_name']} - {chunk['clinical_section']}"

            if use_deterministic:
                vector = generate_deterministic_vector(search_text, EMBEDDING_DIMENSIONS)
                embedding_model = "pseudo-test-vector"
            else:
                vector = generate_gemini_embedding(
                    search_text,
                    gemini_key,
                    task_type=TASK_TYPE,
                    title=title,
                    timeout=timeout,
                    max_retries=max_retries,
                    initial_delay=initial_delay,
                    sleep_fn=sleep_fn
                )
                embedding_model = EMBEDDING_MODEL

            record = dict(chunk)
            record["embedding"] = vector
            record["embedding_model"] = embedding_model
            record["metadata"] = {
                "ingestion_tool": "MediGuard-KnowledgeIngest-v2-Gemini",
                "source_type": "DailyMed/MedlinePlus",
                "dimensions": EMBEDDING_DIMENSIONS,
                "task_type": TASK_TYPE,
                "embedding_model": embedding_model,
            }
            record["ingested_at"] = datetime.now(timezone.utc).isoformat()
            batch_records.append(record)

            print(f"    [{chunk_idx}/{len(batch)}] Embedded: {chunk['drug_name']} ({chunk['clinical_section']})")

        # In live mode: Upload immediately to Supabase
        if not use_deterministic:
            print(f"    Uploading batch {batch_idx} ({len(batch_records)} records) to Supabase...")
            upload_batch_to_supabase(
                supabase_url,
                supabase_key,
                batch_records,
                timeout=30.0,
                max_retries=3,
                initial_delay=initial_delay,
                sleep_fn=sleep_fn
            )

            # Update checkpoint only AFTER Supabase confirms
            for r in batch_records:
                completed_identifiers.add(r["source_identifier"])

            if checkpoint_file:
                save_checkpoint(
                    checkpoint_file,
                    dataset_path,
                    EMBEDDING_MODEL,
                    EMBEDDING_DIMENSIONS,
                    list(completed_identifiers)
                )

        total_uploaded += len(batch_records)
        remaining = total_chunks - total_uploaded
        status_label = "Encoded" if use_deterministic else "Uploaded"
        print(f"[+] Confirmed batch {batch_idx}: {len(batch_records)} passages {status_label.lower()}. Total progress: {total_uploaded}/{total_chunks} ({remaining} remaining).")

    newly_uploaded = total_uploaded - initial_completed_count
    return {
        "total_chunks": total_chunks,
        "uploaded_chunks": newly_uploaded,
        "previously_completed": initial_completed_count,
        "success": True,
    }



# ------------------------------------------------------------------------------
# Main Execution Entrypoint
# ------------------------------------------------------------------------------

def main():
    args = parse_args()

    print("=" * 70)
    print(" MediGuard Medical Knowledge Ingestion & Vector Indexing")
    print("=" * 70)

    if args.batch_size <= 0:
        print("ERROR: batch size must be greater than zero.", file=sys.stderr)
        return 1

    if not os.path.isfile(args.input):
        print(f"ERROR: Input file not found: {args.input}", file=sys.stderr)
        return 1

    try:
        with open(args.input, "r", encoding="utf-8") as file:
            raw_chunks = json.load(file)
    except (OSError, json.JSONDecodeError) as error:
        print(f"ERROR: Cannot read input JSON: {error}", file=sys.stderr)
        return 1

    if not isinstance(raw_chunks, list) or not raw_chunks:
        print("ERROR: The input JSON must be a non-empty list of clinical chunks.", file=sys.stderr)
        return 1

    print(f"[+] Loaded {len(raw_chunks)} clinical passages from {args.input}")

    # Validate all chunks upfront before initiating any network requests
    validated_chunks = []
    try:
        for index, chunk in enumerate(raw_chunks):
            if not isinstance(chunk, dict):
                raise ValueError(f"Chunk {index} must be a JSON object.")
            validated_chunks.append(validate_chunk(chunk, index))
    except ValueError as error:
        print(f"ERROR: Validation failed: {error}", file=sys.stderr)
        return 1

    print(f"[+] All {len(validated_chunks)} chunks passed schema validation.")

    # Check configuration
    env = load_environment_variables()
    gemini_key = env["GEMINI_API_KEY"]
    supabase_url = env["SUPABASE_URL"]
    supabase_key = env["SUPABASE_SERVICE_ROLE_KEY"]

    if args.dry_run:
        print("[!] DRY RUN MODE ACTIVATED:")
        print("    - Using deterministic pseudo-vectors (offline test math only).")
        print("    - ZERO calls to Gemini API.")
        print("    - ZERO uploads to Supabase.")
        use_deterministic = True
        checkpoint_path = None
    else:
        missing = []
        if not gemini_key:
            missing.append("GEMINI_API_KEY")
        if not supabase_url:
            missing.append("SUPABASE_URL")
        if not supabase_key:
            missing.append("SUPABASE_SERVICE_ROLE_KEY")

        if missing:
            print(f"ERROR: Missing configuration: {', '.join(missing)}", file=sys.stderr)
            print("Configure these as environment variables or in local.properties.", file=sys.stderr)
            return 1

        if not supabase_url.startswith(("https://", "http://")):
            print("ERROR: SUPABASE_URL must be an HTTP(S) URL.", file=sys.stderr)
            return 1

        print(f"[+] Model: {EMBEDDING_MODEL} (1536 dims, {TASK_TYPE})")
        print(f"[+] Batch size: {args.batch_size} | Timeout: {args.timeout}s | Max retries: {args.max_retries}")
        use_deterministic = False
        checkpoint_path = None if args.no_checkpoint else args.checkpoint_file

    try:
        result = process_incremental_batches(
            validated_chunks=validated_chunks,
            gemini_key=gemini_key,
            supabase_url=supabase_url,
            supabase_key=supabase_key,
            batch_size=args.batch_size,
            timeout=args.timeout,
            max_retries=args.max_retries,
            initial_delay=args.retry_delay,
            use_deterministic=use_deterministic,
            checkpoint_file=checkpoint_path,
            force_all=args.force_all,
            dataset_path=args.input
        )
    except Exception as exc:
        safe_msg = mask_secret(str(exc), [gemini_key, supabase_key])
        print(f"\n[-] ERROR: Ingestion stopped due to failure: {safe_msg}", file=sys.stderr)
        print("    Earlier successfully confirmed batches remain safe in Supabase.", file=sys.stderr)
        print("    Rerun the command to resume remaining passages.", file=sys.stderr)
        return 1

    if use_deterministic:
        print("\n[+] DRY RUN COMPLETE: 100% of chunks validated and vector-encoded.")
        print(f"    Total records: {len(validated_chunks)}")
        print("    Vector type: pseudo-test-vector (test only)")
        print(f"    Dimensions: {EMBEDDING_DIMENSIONS}")
        print("    Supabase uploads: 0")
        return 0

    print("\n[+] SUCCESS: Ingestion and vector indexing completed successfully!")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
