import os
import sys
import urllib.request
import zipfile
import json
import hashlib

DATASETS_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "datasets"))
RXHANDBD_DIR = os.path.join(DATASETS_DIR, "rxhandbd")
ZIP_PATH = os.path.join(DATASETS_DIR, "RxHandBD.zip")

URL = "https://zenodo.org/api/records/18478741/files/RxHandBD.zip/content"

def download_file(url, target_path):
    print(f"Downloading from {url} to {target_path}...")
    req = urllib.request.Request(url, headers={'User-Agent': 'MediGuard-Dataset-Fetcher/1.0'})
    with urllib.request.urlopen(req, timeout=120) as resp:
        total_size = int(resp.headers.get('Content-Length', 0))
        downloaded = 0
        chunk_size = 1024 * 1024  # 1MB chunks
        with open(target_path, 'wb') as f:
            while True:
                chunk = resp.read(chunk_size)
                if not chunk:
                    break
                f.write(chunk)
                downloaded += len(chunk)
                if total_size > 0:
                    percent = (downloaded / total_size) * 100
                    print(f"Progress: {downloaded / (1024*1024):.1f}/{total_size / (1024*1024):.1f} MB ({percent:.1f}%)", end='\r')
        print(f"\nDownload finished. Total size: {downloaded / (1024*1024):.2f} MB")

def compute_sha256(file_path):
    h = hashlib.sha256()
    with open(file_path, 'rb') as f:
        while chunk := f.read(8192):
            h.update(chunk)
    return h.hexdigest()

def extract_dataset():
    if not os.path.exists(RXHANDBD_DIR):
        os.makedirs(RXHANDBD_DIR, exist_ok=True)
        
    if not os.path.exists(ZIP_PATH):
        download_file(URL, ZIP_PATH)
    else:
        print(f"ZIP already exists at {ZIP_PATH}")

    sha256 = compute_sha256(ZIP_PATH)
    print(f"SHA-256 of {ZIP_PATH}: {sha256}")

    print("Extracting dataset...")
    with zipfile.ZipFile(ZIP_PATH, 'r') as zip_ref:
        names = zip_ref.namelist()
        print(f"Archive contains {len(names)} items.")
        # Extract files into RXHANDBD_DIR
        zip_ref.extractall(RXHANDBD_DIR)
        print("Extraction complete.")

    # Inspect contents
    extracted_files = []
    for root, dirs, files in os.walk(RXHANDBD_DIR):
        for f in files:
            extracted_files.append(os.path.relpath(os.path.join(root, f), RXHANDBD_DIR))
            
    print(f"Total extracted files in {RXHANDBD_DIR}: {len(extracted_files)}")
    print("Sample extracted files:", extracted_files[:10])

if __name__ == "__main__":
    extract_dataset()
