#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Uses urdimbre-assistant from the official MCP client, as Claude and others do, with an invented example.

Needs `pip install mcp`. Before it:
  ./gradlew :assistant:installDist :assistant:test --tests '*SessionTest*' -Pexample=<an empty folder>
Usage: assistant-test.py <that folder>"""
import asyncio
import sys
from pathlib import Path

from mcp import Client
from mcp.client.stdio import StdioServerParameters, stdio_client

PROGRAM = str(Path(__file__).parent.parent / "assistant/build/install/urdimbre-assistant/bin/urdimbre-assistant")
server = StdioServerParameters(command=PROGRAM, args=["mcp"], env={"URDIMBRE_ASSISTANT_HOME": sys.argv[1]})


async def use(mode):
    async with Client(stdio_client(server), mode=mode) as client:
        tools = (await client.list_tools()).tools
        assert len(tools) == 13, tools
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


asyncio.run(main())
