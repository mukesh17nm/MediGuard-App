import os
import re

for root, dirs, files in os.walk('.'):
    if any(x in root for x in ['.git', '.gradle', 'build', '.idea']):
        continue
    for f in files:
        if f.endswith(('.kt', '.sql')):
            p = os.path.join(root, f)
            try:
                with open(p, 'r', encoding='utf-8', errors='ignore') as fl:
                    for idx, line in enumerate(fl, 1):
                        if re.search(r'delete.*user|delete_user|auth\.users', line, re.I):
                            print(f"{p}:{idx} -> {line.strip()[:100]}")
            except:
                pass
