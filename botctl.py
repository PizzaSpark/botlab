#!/usr/bin/env python3
"""Drive a running BotLab from the command line (development runs only).

    python botctl.py status
    python botctl.py start collect
    python botctl.py reload          # after compiling: .\\build.ps1 reloadable
    python botctl.py screenshot      # prints the picture's path
"""
import json
import sys
import urllib.error
import urllib.request
from pathlib import Path

FOLDER = Path(__file__).resolve().parent / "run" / "botlab"


def call(command, argument=""):
    info = json.loads((FOLDER / "control.json").read_text())
    request = urllib.request.Request(
        f"http://127.0.0.1:{info['port']}/{command}", data=argument.encode(),
        headers={"X-BotLab-Token": info["token"]}, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=25) as reply:
            return reply.read().decode()
    except urllib.error.HTTPError as error:
        return f"Error: {error.read().decode()}"


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    print(call(sys.argv[1], " ".join(sys.argv[2:])))
