import urllib.request
import json
import sys

def check_endpoints():
    endpoints = {
        "Zenodo RxHandBD Record": "https://zenodo.org/api/records/18478741",
        "openFDA Drug Label API": "https://api.fda.gov/drug/label.json?limit=1",
        "RxNorm Version REST API": "https://rxnav.nlm.nih.gov/REST/version.json",
        "DailyMed Services Drug Names": "https://dailymed.nlm.nih.gov/dailymed/services/v2/drugnames.json?page=1&pagesize=5"
    }
    
    results = {}
    for name, url in endpoints.items():
        try:
            req = urllib.request.Request(url, headers={'User-Agent': 'MediGuard-Dataset-Fetcher/1.0'})
            with urllib.request.urlopen(req, timeout=15) as resp:
                data = resp.read()
                results[name] = {
                    "status": resp.status,
                    "content_length": len(data),
                    "sample": data[:300].decode('utf-8', errors='ignore')
                }
                print(f"[SUCCESS] {name}: Status {resp.status}, bytes received: {len(data)}")
        except Exception as e:
            results[name] = {"status": "error", "error": str(e)}
            print(f"[FAIL] {name}: Error {e}")
            
    return results

if __name__ == "__main__":
    check_endpoints()
