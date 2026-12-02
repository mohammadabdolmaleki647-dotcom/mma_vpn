#!/usr/bin/env python3
"""Fail a future release build if staged mandatory native inputs are missing or altered.

This is a build-time integrity gate, not a device/functional test and not proof of
source/license compliance. It must run AFTER the catalog and i2pd staging steps.
"""
import hashlib
import json
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ABIS = {"arm64-v8a": 183, "armeabi-v7a": 40}


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def elf(path: Path, machine: int) -> None:
    if not path.is_file() or path.stat().st_size < 20:
        raise SystemExit(f"missing or truncated native input: {path.relative_to(ROOT)}")
    with path.open("rb") as f:
        head = f.read(20)
    if head[:4] != b"\x7fELF" or head[5] != 1 or struct.unpack_from("<H", head, 18)[0] != machine:
        raise SystemExit(f"invalid ELF or wrong ABI: {path.relative_to(ROOT)}")


def main() -> None:
    catalog = json.loads((ROOT / "app/src/main/assets/store/catalog.json").read_text())
    retired = set(json.loads((ROOT / "tools/store/packages.json").read_text())["retired"])
    native = ROOT / "app/src/main/jniLibs"
    count = 0
    for package in catalog["packages"]:
        if package["id"] in retired or package.get("on_demand"):
            continue
        for abi, machine in ABIS.items():
            for item in package.get("abis", {}).get(abi, []):
                name = item["lib"]
                if Path(name).name != name or not name.startswith("lib") or not name.endswith(".so"):
                    raise SystemExit("invalid catalog library name")
                file = native / abi / name
                elf(file, machine)
                if file.stat().st_size != item["size"] or digest(file) != item["sha256"]:
                    raise SystemExit(f"catalog library differs after staging: {package['id']}/{abi}/{name}")
                count += 1
    if not count:
        raise SystemExit("catalog contains no staged native inputs")
    for abi, machine in ABIS.items():
        for name in ("libtun2proxy.so", "libtun2socks.so", "libi2pd.so"):
            elf(native / abi / name, machine)
        if (native / abi / "libmlmdirect.so").exists():
            raise SystemExit(f"retired Direct library unexpectedly present for {abi}")
    for rel in (
        "app/libs/libv2ray.aar", "app/libs/psiphontunnel-2.0.39-ns.aar", "app/libs/wsnet.aar",
        "app/libs/ouinet.aar", "app/src/main/assets/geoip.dat", "app/src/main/assets/geosite.dat",
        "app/src/main/assets/conduit/official_network.json", "app/src/main/assets/ouinet-public/settings.json",
        "app/src/main/assets/ouinet-public/injector.pem", "app/src/main/assets/i2pd-bundled/addressbook/addresses.csv",
    ):
        file = ROOT / rel
        if not file.is_file() or file.stat().st_size == 0:
            raise SystemExit(f"required release input missing or empty: {rel}")
    print(f"Release staging integrity gate passed: {count} catalog ABI files checked.")


if __name__ == "__main__":
    main()
