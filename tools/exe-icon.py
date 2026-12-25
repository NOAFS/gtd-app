#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Gives a Windows program its icon and its name, which only the Windows version of jpackage does.

Usage: exe-icon.py <program.exe> <icon folder, with 16.png, 32.png...> <name> <version>

It writes the resources of the program again, with ours added, in a new section at the end."""
import struct
import sys
from pathlib import Path

ICON, GROUP, VERSION = 3, 14, 16
ENGLISH = 0x409
program, folder, name, version = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3], sys.argv[4]
exe = bytearray(program.read_bytes())


def number(form, at):
    return struct.unpack_from("<" + form, exe, at)[0]


def up_to(size, value):
    return (value + size - 1) // size * size


header = number("I", 0x3C) + 4
optional = header + 20
assert number("H", optional) == 0x20B, "It is not a 64-bit program"
count, sections = number("H", header + 2), optional + number("H", header + 16)
section_step, file_step = number("I", optional + 32), number("I", optional + 36)
directory = optional + 112 + 8 * 2  # The third one is that of the resources.


def place(address):
    """Where something that the program sees at an address is in the file."""
    for at in range(sections, sections + 40 * count, 40):
        first = number("I", at + 12)
        if first <= address < first + number("I", at + 16):
            return address - first + number("I", at + 20)
    raise ValueError(address)


# What it already has: kind, name and language of each thing.
resources = {}
if number("I", directory):
    start = place(number("I", directory))

    def entries(table):
        for at in range(table + 16, table + 16 + 8 * (number("H", table + 12) + number("H", table + 14)), 8):
            assert not number("I", at) >> 31, "Resources with a text for a name are not expected"
            yield number("I", at), start + (number("I", at + 4) & 0x7FFFFFFF)

    for kind, names in entries(start):
        for one, languages in entries(names):
            for language, data in entries(languages):
                at = place(number("I", data))
                resources[kind, one, language] = bytes(exe[at:at + number("I", data + 4)])

pictures = sorted(folder.glob("*.png"), key=lambda p: int(p.stem))
group = struct.pack("<HHH", 0, 1, len(pictures))
for i, picture in enumerate(pictures, 1):
    size, data = int(picture.stem) % 256, picture.read_bytes()
    resources[ICON, i, ENGLISH] = data
    group += struct.pack("<BBBBHHIH", size, size, 0, 0, 1, 32, len(data), i)
resources[GROUP, 1, ENGLISH] = group


def block(key, value=b"", children=(), is_text=False):
    head = (key + "\0").encode("utf-16-le")
    head += b"\0" * (-(6 + len(head)) % 4)
    body = head + value
    for child in children:
        body += b"\0" * (-(6 + len(body)) % 4) + child
    return struct.pack("<HHH", 6 + len(body), len(value) // 2 if is_text else len(value), is_text) + body


def text(key, value):
    return block(key, (value + "\0").encode("utf-16-le"), is_text=True)


parts = ([int(p) for p in version.split(".")] + [0] * 4)[:4]
numbers = (parts[0] << 16 | parts[1], parts[2] << 16 | parts[3])
fixed = struct.pack("<13I", 0xFEEF04BD, 0x10000, *numbers, *numbers, 0x3F, 0, 0x40004, 1, 0, 0, 0)
words = [text("FileDescription", name), text("ProductName", name), text("FileVersion", version), text("ProductVersion", version)]
for key in [k for k in resources if k[0] == VERSION]:
    del resources[key]
resources[VERSION, 1, ENGLISH] = block("VS_VERSION_INFO", fixed, [
    block("StringFileInfo", children=[block("040904b0", children=words, is_text=True)], is_text=True),
    block("VarFileInfo", children=[block("Translation", struct.pack("<HH", ENGLISH, 1200))], is_text=True),
])

# A tree of three floors, then the descriptions of the data, and then the data.
tree = {}
for (kind, one, language), data in resources.items():
    tree.setdefault(kind, {}).setdefault(one, {})[language] = data


def table_size(table):
    return 16 + 8 * len(table)


tables = table_size(tree) + sum(table_size(names) + sum(map(table_size, names.values())) for names in tree.values())
last = max(range(sections, sections + 40 * count, 40), key=lambda at: number("I", at + 12))
address = up_to(section_step, number("I", last + 12) + max(number("I", last + 8), number("I", last + 16)))
out = bytearray(tables + 16 * len(resources))
free, description = 0, tables


def write(table):
    global free, description
    at = free
    free += table_size(table)
    struct.pack_into("<IIHHHH", out, at, 0, 0, 0, 0, 0, len(table))
    for i, (key, value) in enumerate(sorted(table.items())):
        if isinstance(value, dict):
            offset = write(value) | 1 << 31
        else:
            out.extend(b"\0" * (-len(out) % 8))
            struct.pack_into("<IIII", out, description, address + len(out), len(value), 0, 0)
            out.extend(value)
            offset, description = description, description + 16
        struct.pack_into("<II", out, at + 16 + 8 * i, key, offset)
    return at


write(tree)
size = len(out)
out.extend(b"\0" * (-size % file_step))
free_entry = sections + 40 * count
assert free_entry + 40 <= min(number("I", at + 20) for at in range(sections, free_entry, 40) if number("I", at + 20)), "No room for another section"
exe.extend(b"\0" * (-len(exe) % file_step))
struct.pack_into("<8sIIIIIIHHI", exe, free_entry, b".gtdrsrc", size, address, len(out), len(exe), 0, 0, 0, 0, 0x40000040)
exe.extend(out)
struct.pack_into("<H", exe, header + 2, count + 1)
struct.pack_into("<II", exe, directory, address, size)
struct.pack_into("<I", exe, optional + 56, up_to(section_step, address + size))
program.write_bytes(exe)
print(f"{program.name}: {len(pictures)} pictures and the name")
