import os
import zipfile
import json

def inspect_zip(path):
    print(f"\n--- Inspecting {path} ---")
    if not os.path.exists(path):
        print("Does not exist!")
        return
    with zipfile.ZipFile(path, 'r') as z:
        infolist = z.infolist()
        print(f"Total entries: {len(infolist)}")
        for info in infolist[:10]:
            print(f"  {info.filename} ({info.file_size:,} bytes)")
        # If it's openfda zip, let's see meta
        if any(f.filename.endswith('.json') for f in infolist):
            json_name = [f.filename for f in infolist if f.filename.endswith('.json')][0]
            with z.open(json_name) as jf:
                # read first 1000 bytes
                chunk = jf.read(1000).decode('utf-8', errors='ignore')
                print(f"Sample preview of {json_name}:\n{chunk[:400]}")

inspect_zip('datasets/drug-label-0001-of-0014.json.zip')
inspect_zip('datasets/medical_knowledge_pack/MediGuard_Medical_Knowledge_Pack.zip')
inspect_zip('datasets/RxHandBD.zip')
