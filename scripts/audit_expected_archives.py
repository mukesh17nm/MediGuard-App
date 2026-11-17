import os
import zipfile
import hashlib

def scan_archives():
    print("="*80)
    print("SCANNING FOR ALL ZIP ARCHIVES IN THE PROJECT")
    print("="*80)

    workspace = os.path.abspath(".")
    ignore_dirs = {'.git', '.gradle', 'build', '.idea', 'node_modules', '.cxx', '.pytest_cache'}

    zip_files = []
    for root, dirs, files in os.walk(workspace):
        dirs[:] = [d for d in dirs if d not in ignore_dirs and not d.startswith('.')]
        for f in files:
            if f.lower().endswith('.zip'):
                full_path = os.path.join(root, f)
                rel_path = os.path.relpath(full_path, workspace)
                size = os.path.getsize(full_path)
                zip_files.append((rel_path, full_path, size))

    print(f"Found {len(zip_files)} ZIP files:")
    for rel_path, full_path, size in sorted(zip_files):
        print(f"  {rel_path:<65} | {size:>12,} bytes ({round(size/(1024*1024), 2)} MB)")
        # Test readability and count entries
        try:
            with zipfile.ZipFile(full_path, 'r') as z:
                entries = z.namelist()
                print(f"    -> Integrity: OK, {len(entries)} entries. Sample: {entries[:3]}")
        except Exception as e:
            print(f"    -> Integrity: CORRUPT or READ ERROR ({e})")

    print("\n" + "="*80)
    print("CHECKING FOR FRIENDLY / EMPATHETIC DATASETS")
    print("="*80)
    friendly_dirs = []
    for root, dirs, files in os.walk(workspace):
        dirs[:] = [d for d in dirs if d not in ignore_dirs and not d.startswith('.')]
        for d in dirs:
            if any(term in d.lower() for term in ['friendly', 'empath', 'dialog', 'chit', 'chat']):
                friendly_dirs.append(os.path.relpath(os.path.join(root, d), workspace))
        for f in files:
            if any(term in f.lower() for term in ['friendly', 'empath', 'dialog', 'chit', 'chat']):
                p = os.path.relpath(os.path.join(root, f), workspace)
                print(f"  Friendly/dialog file: {p} ({os.path.getsize(os.path.join(root, f)):,} bytes)")

    print(f"Candidate directories: {friendly_dirs}")

if __name__ == '__main__':
    scan_archives()
