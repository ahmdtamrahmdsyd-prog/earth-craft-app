#!/usr/bin/env python3
"""Builds a fake "new version" of the game on the runner.

It is the real page plus a red banner, served with a version.json manifest,
so the emulator test can prove that the app downloads it and switches to it
on the next launch.
"""
import hashlib
import json
import os
import shutil
import time

SRC = "app/src/main/assets"
DST = "update-server"
FILES = ["index.html", "loading-screen.png", "sw.js", "performance.js",
         "earthcraft-worker.js", "lang-en.json"]

shutil.rmtree(DST, ignore_errors=True)
os.makedirs(DST)

html = open(os.path.join(SRC, "index.html"), encoding="utf-8").read()
banner = ('<div style="position:fixed;z-index:2147483647;left:0;right:0;top:0;'
          'padding:12px 8px;background:#d40000;color:#fff;font:bold 20px monospace;'
          'text-align:center;letter-spacing:1px">TEST UPDATE v2 OK</div>')
html = html.replace("<title>EARTH CRAFT</title>", "<title>EARTH CRAFT TESTV2</title>", 1)
html = html.replace("</body>", banner + "\n</body>", 1)
open(os.path.join(DST, "index.html"), "w", encoding="utf-8").write(html)

for name in FILES:
    if name == "index.html":
        continue
    shutil.copy(os.path.join(SRC, name), os.path.join(DST, name))

meta = []
for name in FILES:
    data = open(os.path.join(DST, name), "rb").read()
    meta.append({"name": name, "sha256": hashlib.sha256(data).hexdigest()})

manifest = {
    "version": meta[0]["sha256"],
    "generated": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
    "files": meta,
}
open(os.path.join(DST, "version.json"), "w", encoding="utf-8").write(
    json.dumps(manifest, indent=1))
print("test hosting ready, version", manifest["version"])
