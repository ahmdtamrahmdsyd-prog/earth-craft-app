#!/usr/bin/env python3
"""Find a node in a uiautomator dump and print the centre of it as "x y".

  ui_find.py dump.xml text "تغيير الصورة"   node whose text or content-desc contains it
  ui_find.py dump.xml tile                   the first big clickable picture tile

Exit status 1 when nothing matches, so a shell caller can fall back.
"""
import re
import sys
import xml.etree.ElementTree as ET

BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def box(node):
    m = BOUNDS.match(node.get("bounds") or "")
    if not m:
        return None
    x1, y1, x2, y2 = (int(v) for v in m.groups())
    return x1, y1, x2, y2


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    path, mode = sys.argv[1], sys.argv[2]
    needle = sys.argv[3] if len(sys.argv) > 3 else ""
    root = ET.parse(path).getroot()
    for node in root.iter("node"):
        b = box(node)
        if not b:
            continue
        cx, cy = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
        if mode == "text":
            label = (node.get("text") or "") + " " + (node.get("content-desc") or "")
            if needle and needle in label:
                print(cx, cy)
                return 0
        elif mode == "tile":
            w, h = abs(b[2] - b[0]), abs(b[3] - b[1])
            cls = node.get("class") or ""
            if node.get("clickable") == "true" and "Image" in cls and w >= 80 and h >= 80:
                print(cx, cy)
                return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
