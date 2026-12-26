#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Where to touch a text, or what has it as its description, in what `uiautomator dump` wrote. Usage: place-of.py <file> <text>

Some versions of Android leave the lowest strip of the screen out of it. Then a text there has no
place of its own, but whatever contains it does."""
import re
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except ET.ParseError:
    sys.exit()  # It could not be read while something moved.
parents = {child: parent for parent in root.iter() for child in parent}
# What is written goes first: a button with a picture can have the same as its description.
node = next((n for what in ("text", "content-desc") for n in root.iter("node") if n.get(what) == sys.argv[2]), None)
while node is not None and node.get("bounds") in ("[0,0][0,0]", None):
    node = parents.get(node)
if node is not None:
    left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
    print((left + right) // 2, (top + bottom) // 2)
