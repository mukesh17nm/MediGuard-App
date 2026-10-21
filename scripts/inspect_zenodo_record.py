import urllib.request
import json

url = "https://zenodo.org/api/records/18478741"
req = urllib.request.Request(url, headers={'User-Agent': 'MediGuard-Dataset-Fetcher/1.0'})
with urllib.request.urlopen(req, timeout=15) as resp:
    data = json.loads(resp.read().decode('utf-8'))

print("=== ZENODO RECORD DETAILS ===")
metadata = data.get("metadata", {})
print("Title:", metadata.get("title"))
print("Publication Date:", metadata.get("publication_date"))
print("License:", metadata.get("license"))
print("Description:", metadata.get("description", "")[:200])

files = data.get("files", [])
print(f"\nFiles count: {len(files)}")
for f in files:
    key = f.get("key")
    size = f.get("size")
    links = f.get("links", {})
    download_url = links.get("self")
    print(f"- File: {key}, Size: {size / (1024*1024):.2f} MB, URL: {download_url}")
