#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Leaves the result of a test, and its pictures, in the notices of GitHub.

Usage: notice.py <text or picture>... A picture is a PNG in base 64, in as many notices as it needs."""
import base64
import io
import sys
from pathlib import Path

from PIL import Image

for name in map(Path, sys.argv[1:]):
    if not name.exists():
        continue
    if name.suffix == ".png":
        small = Image.open(name).convert("RGB")
        small.thumbnail((640, 640))
        out = io.BytesIO()
        small.quantize(16).save(out, "PNG", optimize=True)
        text = base64.b64encode(out.getvalue()).decode()
        # GitHub keeps ten notices of each step, and 4 KB of each.
        for i in range(0, min(len(text), 40_000), 4_000):
            print(f"::notice title={name.name} {i // 4_000}::{text[i:i + 4_000]}")
    else:
        text = name.read_text(encoding="utf-8", errors="replace")[-3_500:]
        print(f"::notice title={name.name}::" + text.replace("%", "%25").replace("\r", "").replace("\n", "%0A"))
