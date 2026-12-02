#!/usr/bin/env python3
"""Extract the pinned i2pd Android 3.0.0 runtime and bootstrap assets for an MMA build.

The official upstream APK includes BSD-licensed i2pd and other dependencies. Upstream
sources: https://github.com/PurpleI2P/i2pd-android/tree/3.0.0 and its i2pd submodule.
The pin comes from the upstream release checksum, not an independently verified signature.
No router is started by this build helper.
"""
import argparse
import hashlib
from pathlib import Path
from zipfile import ZipFile

EXPECTED = "bf49984569cfef974763623d4580c3c87322453fde11db3133c6715d6fbac64d"
ABIS = ("arm64-v8a", "armeabi-v7a")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('apk', type=Path)
    parser.add_argument('project', type=Path)
    args = parser.parse_args()
    if hashlib.sha256(args.apk.read_bytes()).hexdigest() != EXPECTED:
        raise SystemExit('i2pd release SHA-256 mismatch')
    root = args.project.resolve()
    with ZipFile(args.apk) as archive:
        names = set(archive.namelist())
        for abi in ABIS:
            member = f'lib/{abi}/libi2pd.so'
            if member not in names:
                raise SystemExit(f'missing i2pd native library for {abi}')
            out = root / 'app/src/main/jniLibs' / abi / 'libi2pd.so'
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_bytes(archive.read(member))
        prefix = 'assets/'
        allowed = ('assets/certificates/', 'assets/addressbook/', 'assets/licenses/')
        asset_root = root / 'app/src/main/assets/i2pd-bundled'
        selected = [n for n in names if n.startswith(allowed) and not n.endswith('/')]
        if not selected or 'assets/addressbook/addresses.csv' not in selected:
            raise SystemExit('i2pd bootstrap assets missing')
        for name in selected:
            relative = Path(name[len(prefix):])
            if relative.is_absolute() or '..' in relative.parts:
                raise SystemExit('unsafe asset path')
            info = archive.getinfo(name)
            if info.file_size > 1024 * 1024:
                raise SystemExit('oversized i2pd bootstrap asset')
            target = asset_root / relative
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(archive.read(info))
    print('Pinned upstream i2pd runtime, bootstrap assets and notices extracted.')


if __name__ == '__main__':
    main()
