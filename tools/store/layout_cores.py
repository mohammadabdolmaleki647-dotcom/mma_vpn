#!/usr/bin/env python3
"""
Lay jniLibs out from the store catalog (app/src/main/assets/store/catalog.json): every package's
files, downloaded from the public repo's `store` release and checked against both digests.

The catalog is the lock. A core reaches an APK only by being published to the store first
(publish_cores.py), so two builds of the same catalog carry byte-identical cores -- which is what keeps
the app's patches small: a release that changes the code changes only the code's entries.

    layout_cores.py CATALOG JNILIBS_DIR
"""
import gzip
import hashlib
import json
import os
import sys
import time
import urllib.request


def fetch(url):
    last = None
    for attempt in range(5):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "mma-ci"}), timeout=300) as r:
                return r.read()
        except Exception as e:  # noqa: BLE001
            last = e
            time.sleep(5 * (attempt + 1))
    raise SystemExit(f"{url}: {last}")


def retired():
    """Packages whose engine left the app (packages.json "retired"); older catalogs still list them."""
    f = os.path.join(os.path.dirname(os.path.abspath(__file__)), "packages.json")
    return set(json.load(open(f)).get("retired", [])) if os.path.exists(f) else set()


def main(catalog, out):
    cat = json.load(open(catalog))
    gone = retired()
    n = 0
    for p in cat["packages"]:
        if p["id"] in gone:
            # Remove any copy another source (the official APK, an old build) left behind.
            for abi, files in p.get("abis", {}).items():
                for f in files:
                    path = os.path.join(out, abi, f["lib"])
                    if os.path.exists(path):
                        os.remove(path)
            print(f"{p['id']}: retired, not in the APK")
            continue
        if p.get("on_demand"):
            print(f"{p['id']}: on demand, not in the APK")
            continue
        for abi, files in p.get("abis", {}).items():
            os.makedirs(os.path.join(out, abi), exist_ok=True)
            for f in files:
                gz = fetch(f["url"])
                if hashlib.sha256(gz).hexdigest() != f["gz_sha256"]:
                    raise SystemExit(f"{f['url']}: digest of the download does not match the catalog")
                lib = gzip.decompress(gz)
                if hashlib.sha256(lib).hexdigest() != f["sha256"] or len(lib) != f["size"]:
                    raise SystemExit(f"{p['id']}/{abi}/{f['lib']}: digest does not match the catalog")
                with open(os.path.join(out, abi, f["lib"]), "wb") as w:
                    w.write(lib)
                n += 1
                print(f"{p['id']} r{p['rev']} {abi}/{f['lib']} ({len(lib)} bytes)")
    print(f"{n} libraries laid out from catalog #{cat['sequence']}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
