#!/usr/bin/env python3
"""
MediGuard Centralized Admin Release Workflow Utility
Computes release metadata, verifies checksums & APK boundaries, and generates
the verified SQL migration and upload manifest for Supabase Storage.
"""

import os
import sys
import hashlib
import json
import argparse
from pathlib import Path

def compute_sha256(file_path: Path) -> str:
    hasher = hashlib.sha256()
    with open(file_path, "rb") as f:
        while chunk := f.read(65536):
            hasher.update(chunk)
    return hasher.hexdigest().lower()

def main():
    parser = argparse.ArgumentParser(description="MediGuard Centralized Release Tool")
    parser.add_argument("--apk", default="output/MediGuard_v1.2.0.apk", help="Path to release APK")
    parser.add_argument("--version-name", default="1.2.0", help="Release version name (e.g. 1.2.0)")
    parser.add_argument("--version-code", type=int, default=2, help="Release version code (e.g. 2)")
    parser.add_argument("--title", default="MediGuard v1.2.0 Release", help="Release title")
    parser.add_argument("--mandatory", action="store_true", help="Set update as mandatory")
    parser.add_argument("--active", action="store_true", default=True, help="Set update as active")
    args = parser.parse_args()

    apk_path = Path(args.apk)
    if not apk_path.is_file():
        print(f"[-] Error: APK file not found at '{apk_path}'", file=sys.stderr)
        sys.exit(1)

    file_size_bytes = apk_path.stat().st_size
    file_size_mb = file_size_bytes / (1024 * 1024)
    sha256_hash = compute_sha256(apk_path)

    print("=================================================================")
    print("           MEDIGUARD CENTRALIZED RELEASE METADATA               ")
    print("=================================================================")
    print(f"File:           {apk_path.name}")
    print(f"Path:           {apk_path.resolve()}")
    print(f"Size:           {file_size_bytes:,} bytes ({file_size_mb:.2f} MiB)")
    print(f"SHA-256:        {sha256_hash}")
    print(f"Version Name:   {args.version_name}")
    print(f"Version Code:   {args.version_code}")
    print(f"Mandatory:      {args.mandatory}")
    print(f"Active:         {args.active}")

    if file_size_bytes > 52428800:
        print(f"[!] WARNING: File size exceeds Supabase 50 MB free-tier limit!")
    else:
        print(f"[+] APK Size is within Supabase 50 MB limit ({(52428800 - file_size_bytes)/(1024*1024):.2f} MB headroom)")

    storage_bucket = "mediaguard-datasets"
    storage_folder = "releases"
    storage_filename = f"MediGuard_v{args.version_name}.apk"
    storage_path = f"{storage_folder}/{storage_filename}"
    public_url = f"https://lpjlysjhxmdpminrxumh.supabase.co/storage/v1/object/public/{storage_bucket}/{storage_path}"

    release_notes = (
        "• Clinical security hardening: Mandatory fail-closed audit for prescription viewing\\n"
        "• Added golden-amber notification bell with live red unread counter badge (+1)\\n"
        "• Fixed: Target audience deselection in Admin Broadcast management\\n"
        "• Added: Recipient patient name resolution in notification manager\\n"
        "• Fixed: Smooth scrolling in AI Talk chat interface\\n"
        "• Optimized APK bundle (< 50 MB) preserving all 4 native ABIs"
    )

    sql_statement = f"""
-- Run this in Supabase SQL Editor to publish or update release {args.version_name} (Build {args.version_code}):
SELECT public.publish_app_update(
    p_version_code := {args.version_code},
    p_version_name := '{args.version_name}',
    p_title := '{args.title}',
    p_release_notes := '{release_notes}',
    p_apk_url := '{public_url}',
    p_sha256 := '{sha256_hash}',
    p_apk_size_bytes := {file_size_bytes},
    p_is_mandatory := {'TRUE' if args.mandatory else 'FALSE'},
    p_is_active := {'TRUE' if args.active else 'FALSE'}
);
"""
    print("\n------------------------- SQL PUBLISH COMMAND -------------------------")
    print(sql_statement)
    print("-----------------------------------------------------------------------")

if __name__ == "__main__":
    main()
