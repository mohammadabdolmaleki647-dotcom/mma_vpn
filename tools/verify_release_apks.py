#!/usr/bin/env python3
"""Build-time APK version and signature gate, not a functional or device test.

Arguments: ANDROID_BUILD_TOOLS_DIRECTORY OUTPUT_DIRECTORY. The certificate
fingerprint is the public certificate extracted from the published 1.5.4 APK;
that APK's v2 signing-block cert and the locally held release keystore's public
certificate were compared without exposing the keystore credentials. This gate
also verifies signatures using the Android SDK apksigner.
"""
import re
import subprocess
import sys
import zipfile
from pathlib import Path

EXPECTED_CERT_SHA256 = "cdd0285f884f521e363b910351837a215a92d8532e3caca83bbef4bd796ada85"
ROOT = Path(__file__).resolve().parent.parent


def run(*args: str) -> str:
    try:
        return subprocess.run(args, check=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True).stdout
    except subprocess.CalledProcessError as exc:
        # Signing verifier output contains no keystore credentials.
        raise SystemExit(f"APK inspection failed: {args[0]}\n{exc.stdout}") from exc


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit("usage: verify_release_apks.py BUILD_TOOLS_DIR APK_DIR")
    tools, apk_dir = map(Path, sys.argv[1:])
    gradle = (ROOT / "app/build.gradle").read_text()
    code = re.search(r"(?m)^\s*versionCode\s+(\d+)\s*$", gradle)
    name = re.search(r'(?m)^\s*versionName\s+"([^"\n]+)"\s*$', gradle)
    if not code or not name:
        raise SystemExit("cannot determine base release version from app/build.gradle")
    base, version = int(code.group(1)), name.group(1)
    expected = {
        f"mma-{version}-universal-release.apk": base,
        f"mma-{version}-armeabi-v7a-release.apk": base + 1_000_000,
        f"mma-{version}-arm64-v8a-release.apk": base + 2_000_000,
    }
    present = {p.name for p in apk_dir.glob("*.apk")}
    if present != set(expected):
        raise SystemExit(f"unexpected APK output names: {sorted(present)}")
    for filename, expected_code in expected.items():
        apk = apk_dir / filename
        badging = run(str(tools / "aapt"), "dump", "badging", str(apk))
        package = badging.splitlines()[0]
        actual_code = re.search(r"\bversionCode='(\d+)'", package)
        actual_name = re.search(r"\bversionName='([^']*)'", package)
        application = re.search(r"\bname='([^']*)'", package)
        if (not actual_code or int(actual_code.group(1)) != expected_code or not actual_name or
                actual_name.group(1) != version or not application or application.group(1) != "com.mma.vpn"):
            raise SystemExit(f"APK application ID or version mismatch: {filename}")
        expected_abis = ({"arm64-v8a", "armeabi-v7a"} if "-universal-" in filename else
                         {"arm64-v8a"} if "-arm64-v8a-" in filename else {"armeabi-v7a"})
        with zipfile.ZipFile(apk) as archive:
            members = set(archive.namelist())
            actual_abis = {part.split("/")[1] for part in members if part.startswith("lib/") and part.count("/") == 2 and part.endswith(".so")}
            if actual_abis != expected_abis:
                raise SystemExit(f"unexpected native ABI set in {filename}: {sorted(actual_abis)}")
            for abi in expected_abis:
                for lib in ("libgojni.so", "libpgjni.so", "libi2pd.so", "libtun2proxy.so", "libtun2socks.so", "libouinet_asio.so", "libouinet_asio_ssl.so"):
                    if f"lib/{abi}/{lib}" not in members:
                        raise SystemExit(f"missing native library in {filename}: {abi}/{lib}")
                if f"lib/{abi}/libmlmdirect.so" in members:
                    raise SystemExit(f"retired Direct binary present in {filename}: {abi}")
            for asset in ("assets/geoip.dat", "assets/geosite.dat", "assets/conduit/official_network.json", "assets/ouinet-public/settings.json", "assets/ouinet-public/injector.pem", "assets/i2pd-bundled/addressbook/addresses.csv"):
                if asset not in members:
                    raise SystemExit(f"missing required asset in {filename}: {asset}")
        result = run(str(tools / "apksigner"), "verify", "--verbose", "--print-certs", str(apk))
        certs = re.findall(r"(?im)^Signer #\d+ certificate SHA-256 digest:\s*([0-9a-f:]+)\s*$", result)
        if len(certs) != 1 or certs[0].replace(":", "").lower() != EXPECTED_CERT_SHA256:
            raise SystemExit(f"APK signer differs from the previous release or signer count is unexpected: {filename}")
        print(f"Verified APK version and signature: {filename}, versionCode={expected_code}")


if __name__ == "__main__":
    main()
