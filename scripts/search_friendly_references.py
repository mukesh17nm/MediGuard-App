import os
import re

def search_text():
    workspace = os.path.abspath(".")
    ignore_dirs = {'.git', '.gradle', 'build', '.idea', 'node_modules', '.cxx', '.pytest_cache'}

    matches = []
    for root, dirs, files in os.walk(workspace):
        dirs[:] = [d for d in dirs if d not in ignore_dirs and not d.startswith('.')]
        for f in files:
            if f.endswith(('.md', '.txt', '.json', '.py', '.sql')):
                p = os.path.join(root, f)
                try:
                    with open(p, 'r', encoding='utf-8', errors='ignore') as file:
                        for idx, line in enumerate(file, 1):
                            if re.search(r'\bfriendly\b|\bfriendly.*zip|\bzip.*friendly', line, re.I):
                                rel = os.path.relpath(p, workspace)
                                matches.append((rel, idx, line.strip()))
                except Exception:
                    pass

    print(f"Total matches for 'friendly': {len(matches)}")
    for rel, line_no, text in matches[:40]:
        print(f"  {rel}:{line_no} -> {text[:120]}")

if __name__ == '__main__':
    search_text()
