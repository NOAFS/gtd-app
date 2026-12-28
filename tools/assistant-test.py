#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses urdimbre-assistant from the official MCP client, as Claude and others do, with an invented example.

Needs `pip install mcp`. Before it:
  ./gradlew :assistant:installDist :assistant:test --tests '*SessionTest*' -Pexample=<an empty folder>
The example can also be from the tests of an earlier version, which did not encrypt it.
Usage: assistant-test.py <that folder>"""
import asyncio
import sys
from pathlib import Path

from mcp import Client
from mcp.client.stdio import StdioServerParameters, stdio_client

WINDOWS = sys.platform == "win32"
PROGRAM = str(Path(__file__).parent.parent / "assistant/build/install/urdimbre-assistant/bin/urdimbre-assistant") + (".bat" if WINDOWS else "")
# The client does not tell the program about the session of the person, and the keyring has to be found anyway.
server = StdioServerParameters(command=PROGRAM, args=["mcp"], env={"URDIMBRE_ASSISTANT_HOME": sys.argv[1]})


async def use(mode):
    async with Client(stdio_client(server), mode=mode) as client:
        tools = (await client.list_tools()).tools
        assert len(tools) == 14, tools
        found = await client.call_tool("list_actions", {"status": "all"})
        assert not found.is_error and "Pintar" in str(found.structured_content), found
        wrong = await client.call_tool("get_action", {"id": "nothing"})
        assert wrong.is_error, wrong
        for n in range(3):
            made = await client.call_tool("propose_action", {"name": f"Propuesta {mode} {n}"})
            # The example's server does not exist, so it warns, and still works.
            assert not made.is_error and "not reached" in made.structured_content["warning"], made
        print("ok:", mode, client.protocol_version)


async def main():
    # Both at once, as with two assistants open.
    await asyncio.gather(use("auto"), use("legacy"))
    async with Client(stdio_client(server)) as client:
        waiting = (await client.call_tool("list_proposals", {})).structured_content["proposals"]
        assert len(waiting) == 6, waiting
        print("ok: nothing was lost with two at once")
    home = Path(sys.argv[1])
    for file in home.rglob("*"):
        if file.is_file() and file.name != "lock":
            assert not any(word in file.read_bytes() for word in (b"Pintar", b"Propuesta")), file
    assert not (home / "secret.json").exists()
    where = "a file" if (home / "data-system.key").exists() else "the keyring"
    if WINDOWS:
        assert (home / "data-system.key").stat().st_size > 32, "Windows does not protect the key"
        where = "a file that Windows protects"
    print("ok: nothing on the disk can be read. The key is in", where)


asyncio.run(main())
