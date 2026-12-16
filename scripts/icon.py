#!/usr/bin/env python3
"""Draw the N3 Tweaks logo: a round dot matrix with a lightning bolt and one red dot.

usage: scripts/icon.py    writes ic_launcher_foreground.xml and docs/logo.svg
"""
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
N, PITCH, R = 13, 4.9, 1.85  # the disc fits the 66 dp safe zone of a 108 dp canvas
BOLT = [
    ".............",
    ".......##....",
    "......##.....",
    ".....###.....",
    "....###......",
    "...###.......",
    "...#######...",
    ".......###...",
    "......###....",
    ".....###.....",
    ".....##......",
    "....##.......",
    ".............",
]
RED = (10, 2)
LAYERS = (("#FFFFFF", 0.22), ("#FFFFFF", 1.0), ("#E5262B", 1.0))


def layers():
    out = ([], [], [])
    c = (N - 1) / 2
    for y in range(N):
        for x in range(N):
            if (x - c) ** 2 + (y - c) ** 2 > (c + 0.4) ** 2:
                continue
            kind = 2 if (x, y) == RED else 1 if BOLT[y][x] == "#" else 0
            out[kind].append((54 + (x - c) * PITCH, 54 + (y - c) * PITCH))
    return out


def path(dots):
    return "".join(f"M{x - R:.2f},{y:.2f}a{R},{R} 0 1,0 {2 * R},0a{R},{R} 0 1,0 {-2 * R},0z" for x, y in dots)


def main():
    if len(sys.argv) > 1:
        print(__doc__)
        return
    paths = [(color, alpha, path(d)) for (color, alpha), d in zip(LAYERS, layers())]
    xml = "\n".join(
        f'    <path android:fillColor="{c}" android:fillAlpha="{a}" android:pathData="{p}" />' for c, a, p in paths)
    (ROOT / "app/src/main/res/drawable/ic_launcher_foreground.xml").write_text(
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp" android:height="108dp"\n'
        f'    android:viewportWidth="108" android:viewportHeight="108">\n{xml}\n</vector>\n')
    svg = "\n".join(f'<path fill="{c}" fill-opacity="{a}" d="{p}"/>' for c, a, p in paths)
    (ROOT / "docs").mkdir(exist_ok=True)
    (ROOT / "docs/logo.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="18 18 72 72" width="512" height="512">\n'
        f'<rect x="18" y="18" width="72" height="72" rx="20" fill="#101012"/>\n{svg}\n</svg>\n')


if __name__ == "__main__":
    main()
