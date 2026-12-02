#!/usr/bin/env python3
"""Fetch pinned *Linux* Conduit CLI release assets for integration research.

This script does not install the binaries in an APK and does not start a relay.
Android compatibility is unknown. It verifies locally pinned SHA-256 values before
moving each downloaded file into the requested directory. The pins were recorded
from the release's public checksums, not a verified signature.
"""
import argparse
import hashlib
import os
from pathlib import Path
import tempfile
import urllib.request

RELEASE = "release-cli-2.1.0"
ASSETS = {
    "conduit-linux-arm64": (544803692, 26476706, "41d33d3a7c6288a4ae62c17f01d0667034d8757c26259e338a22544701528227"),
    "conduit-linux-armv7": (544803696, 26804386, "910f2c5dcf24c0597464683355a3bb23e38a85c5d6c802cb3faa2884a0d8f9b3"),
}


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def fetch(output: Path, name: str, asset_id: int, expected_size: int, expected_hash: str) -> None:
    target = output / name
    if target.is_file() and target.stat().st_size == expected_size and digest(target) == expected_hash:
        print(f"{name}: already present and verified")
        return
    url = f"https://api.github.com/repos/Psiphon-Inc/conduit/releases/assets/{asset_id}"
    request = urllib.request.Request(url, headers={
        "User-Agent": "MMA-Conduit-Integration",
        "Accept": "application/octet-stream",
        "X-GitHub-Api-Version": "2022-11-28",
    })
    fd, tmp_name = tempfile.mkstemp(prefix=f".{name}-", dir=output)
    tmp = Path(tmp_name)
    try:
        h = hashlib.sha256()
        count = 0
        with os.fdopen(fd, "wb") as dest, urllib.request.urlopen(request, timeout=90) as response:
            while True:
                block = response.read(1024 * 1024)
                if not block:
                    break
                count += len(block)
                if count > expected_size:
                    raise ValueError(f"{name}: unexpected size")
                h.update(block)
                dest.write(block)
        if count != expected_size or h.hexdigest() != expected_hash:
            raise ValueError(f"{name}: digest or size mismatch")
        os.replace(tmp, target)
        print(f"{name}: downloaded and SHA-256 verified")
    finally:
        tmp.unlink(missing_ok=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output_dir", type=Path)
    args = parser.parse_args()
    args.output_dir.mkdir(parents=True, exist_ok=True)
    for name, (asset_id, size, sha256) in ASSETS.items():
        fetch(args.output_dir, name, asset_id, size, sha256)


if __name__ == "__main__":
    main()
