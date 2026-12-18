#!/usr/bin/env python3
"""Writes version.json next to index.html on the hosting.

The app reads it on every launch: "version" is the hash of index.html, and every
file in "files" is downloaded and hash-checked before it is used. Run this in the
folder that holds the game files after changing any of them.
"""
import hashlib
import json
import os
import sys
import time

FILES = ["index.html", "loading-screen.png", "sw.js", "performance.js",
         "earthcraft-worker.js", "lang-en.json"]

root = sys.argv[1] if len(sys.argv) > 1 else "."
meta = []
for name in FILES:
    path = os.path.join(root, name)
    if not os.path.isfile(path):
        continue
    data = open(path, "rb").read()
    meta.append({"name": name, "sha256": hashlib.sha256(data).hexdigest()})

index = [m for m in meta if m["name"] == "index.html"]
if not index:
    raise SystemExit("index.html is missing")
manifest = {
    "version": index[0]["sha256"],
    "generated": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
    "files": meta,
}
open(os.path.join(root, "version.json"), "w", encoding="utf-8").write(
    json.dumps(manifest, indent=1))
print("version.json written, version", manifest["version"])
