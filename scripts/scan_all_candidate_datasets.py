import os
import sys
import json
import zipfile
import csv

def scan_datasets():
    workspace = os.path.abspath(".")
    print(f"Scanning workspace: {workspace}")

    ignore_dirs = {'.git', '.gradle', 'build', '.venv', '.idea', 'appDataDir', 'node_modules', '.cxx'}

    files_found = []

    for root, dirs, files in os.walk(workspace):
        # Filter directories in-place
        dirs[:] = [d for d in dirs if d not in ignore_dirs and not d.startswith('.')]

        for f in files:
            ext = os.path.splitext(f)[1].lower()
            if ext in ['.json', '.jsonl', '.csv', '.zip', '.txt', '.tsv']:
                # Skip build or gradle files
                full_path = os.path.join(root, f)
                rel_path = os.path.relpath(full_path, workspace)

                # Filter out standard code/project configs
                if any(x in rel_path for x in ['gradle', 'app\\src\\test', 'app\\src\\main\\res', 'app\\build']):
                    continue
                if f in ['package.json', 'package-lock.json', 'tsconfig.json']:
                    continue

                files_found.append((rel_path, full_path, ext, os.path.getsize(full_path)))

    print(f"\nDiscovered {len(files_found)} candidate dataset files:")
    for rel_path, full_path, ext, size in sorted(files_found, key=lambda x: x[0]):
        print(f"  {rel_path:<70} ({ext}) - {size:,} bytes")

    return files_found

if __name__ == '__main__':
    scan_datasets()
