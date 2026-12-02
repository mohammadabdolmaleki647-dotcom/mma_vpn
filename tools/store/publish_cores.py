#!/usr/bin/env python3
"""
Publish native packages to the «آپدیت» store, independently of any app release.

    publish_cores.py --from DIR [--only id,id] [--version id=1.2.3 ...] [--dry-run]

DIR holds candidate libraries as DIR/<abi>/<lib>.so (an unpacked APK's lib/ folder, a CI artifact…).
For every package (tools/store/packages.json) whose files differ from the catalog, the package's
`rev` goes up by one, each file is uploaded gzip'd to the public repo's `store` release as
`<id>-r<rev>-<abi>-<lib>.gz`, and the catalog records both digests (of the .gz and of the library).

The catalog is written to app/src/main/assets/store/catalog.json -- the copy the next APK carries,
and the lock the CI build lays jniLibs out from (layout_cores.py) -- and, signed, to the public repo's
store/catalog.json + store/catalog.json.minisig, which is what phones read. A phone takes a package
only when the signed catalog's rev is higher than the one its APK carries; the next APK then carries
the same rev, so nothing is downloaded twice.

Needs: MMA_STORE_KEY (signing key file), a GitHub token (GITHUB_TOKEN, or the one in the mma repo's
origin URL), python3-nacl.
"""
import argparse
import base64
import json
import os
import re
import subprocess
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
import storelib  # noqa: E402

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
CATALOG = os.path.join(ROOT, "app/src/main/assets/store/catalog.json")
PACKAGES = os.path.join(ROOT, "tools/store/packages.json")
PUBLIC_REPO = os.environ.get("MMA_PUBLIC_REPO", "mahdima7999/mma-releases")
STORE_TAG = "store"
MIN_APP = 8   # the first versionCode that reads the catalog (1.4.3)


def token():
    t = os.environ.get("GITHUB_TOKEN")
    if t:
        return t
    url = subprocess.check_output(["git", "-C", ROOT, "remote", "get-url", "origin"], text=True)
    m = re.search(r"//[^:]+:([^@]+)@", url)
    if not m:
        raise SystemExit("no GitHub token")
    return m.group(1)


def api(method, url, body=None, raw=None, ctype="application/json"):
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request(url, data=data, method=method, headers={
        "Authorization": f"token {token()}", "Accept": "application/vnd.github+json",
        "Content-Type": ctype, "User-Agent": "mma-store-tools",
    })
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=600) as r:
                txt = r.read()
                return json.loads(txt) if txt else {}
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return None
            if e.code < 500 or attempt == 3:
                raise SystemExit(f"{method} {url}: {e.code} {e.read()[:300]!r}")
        except OSError:
            if attempt == 3:
                raise
        time.sleep(3 * (attempt + 1))


def store_release():
    rel = api("GET", f"https://api.github.com/repos/{PUBLIC_REPO}/releases/tags/{STORE_TAG}")
    if rel:
        return rel
    return api("POST", f"https://api.github.com/repos/{PUBLIC_REPO}/releases", {
        "tag_name": STORE_TAG, "name": "MMA store (cores)", "prerelease": True, "make_latest": "false",
        "body": "Native packages for MMA's «آپدیت» screen. Not an app release: phones read "
                "store/catalog.json (signed) and take single files from here.",
    })


def upload(rel, name, data):
    for a in rel.get("assets", []):
        if a["name"] == name:
            if a.get("size") == len(data):
                return a["browser_download_url"]
            api("DELETE", a["url"])
    up = rel["upload_url"].split("{")[0]
    a = api("POST", f"{up}?name={name}", raw=data, ctype="application/octet-stream")
    rel.setdefault("assets", []).append(a)
    return a["browser_download_url"]


def put_public_file(path, data, message):
    url = f"https://api.github.com/repos/{PUBLIC_REPO}/contents/{path}"
    cur = api("GET", url)
    body = {"message": message, "content": base64.b64encode(data).decode()}
    if cur and "sha" in cur:
        body["sha"] = cur["sha"]
    api("PUT", url, body)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--from", dest="src", required=True)
    ap.add_argument("--only", default="")
    ap.add_argument("--version", action="append", default=[])
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--note", default="")
    a = ap.parse_args()

    meta = {p["id"]: p for p in json.load(open(PACKAGES))["packages"]}
    versions = dict(v.split("=", 1) for v in a.version)
    only = set(filter(None, a.only.split(",")))
    cat = json.load(open(CATALOG)) if os.path.exists(CATALOG) else {
        "format": storelib.CATALOG_FORMAT, "sequence": 0, "packages": []}
    gone = set(json.load(open(PACKAGES)).get("retired", []))
    by_id = {p["id"]: p for p in cat["packages"] if p["id"] not in gone}

    rel = None
    changed = []
    for pid, m in meta.items():
        if only and pid not in only:
            continue
        cur = by_id.get(pid)
        found = {}
        for abi in storelib.ABIS:
            files = []
            for lib in m["libs"]:
                f = os.path.join(a.src, abi, lib)
                if os.path.isfile(f):
                    files.append((lib, open(f, "rb").read()))
            if files and len(files) != len(m["libs"]):
                raise SystemExit(f"{pid}/{abi}: a package is published whole -- only {[x[0] for x in files]} found")
            if files:
                found[abi] = files
        if not found:
            continue
        old = {abi: {e["lib"]: e["sha256"] for e in lst} for abi, lst in (cur or {}).get("abis", {}).items()}
        new = {abi: {lib: storelib.sha256_bytes(b) for lib, b in files} for abi, files in found.items()}
        # ABIs not in this publish keep what they had.
        merged = dict(old)
        merged.update(new)
        if cur and merged == old and versions.get(pid, cur.get("version")) == cur.get("version"):
            continue
        rev = (cur or {}).get("rev", 0) + 1
        entry = {k: m[k] for k in ("id", "title_fa", "title_en", "kind", "source") if k in m}
        entry["updatable"] = m["kind"] != "lib"
        entry["version"] = versions.get(pid) or (cur or {}).get("version") or f"r{rev}"
        entry["rev"] = rev
        entry["min_app"] = m.get("min_app", MIN_APP)
        if m.get("on_demand"):
            # Not in any APK: downloaded from the store when the user wants it (big cores).
            entry["on_demand"] = True
        if m.get("min_sdk"):
            entry["min_sdk"] = m["min_sdk"]
        if m.get("probe"):
            entry["probe"] = m["probe"]
        entry["published"] = time.strftime("%Y-%m-%d")
        entry["abis"] = dict((cur or {}).get("abis", {}))
        for abi, files in found.items():
            lst = []
            for lib, b in files:
                gz = storelib.gzip_bytes(b)
                name = f"{pid}-r{rev}-{abi}-{lib}.gz"
                if a.dry_run:
                    url = f"https://github.com/{PUBLIC_REPO}/releases/download/{STORE_TAG}/{name}"
                else:
                    rel = rel or store_release()
                    url = upload(rel, name, gz)
                lst.append({"lib": lib, "url": url, "gz_sha256": storelib.sha256_bytes(gz), "gz_size": len(gz),
                            "sha256": storelib.sha256_bytes(b), "size": len(b)})
                print(f"  {name}: {len(b)} -> {len(gz)} bytes")
            entry["abis"][abi] = lst
        by_id[pid] = entry
        changed.append(f"{pid} r{rev} ({entry['version']})")

    if not changed:
        print("nothing changed")
        return
    order = list(meta)
    cat["packages"] = sorted(by_id.values(), key=lambda p: order.index(p["id"]) if p["id"] in order else 999)
    cat["format"] = storelib.CATALOG_FORMAT
    cat["sequence"] = cat.get("sequence", 0) + 1
    cat["issued"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    data = storelib.dump_catalog(cat)
    print("changed:", ", ".join(changed))
    if a.dry_run:
        return
    os.makedirs(os.path.dirname(CATALOG), exist_ok=True)
    open(CATALOG, "wb").write(data)
    sig = storelib.sign(data, "catalog.json").encode()
    msg = f"store #{cat['sequence']}: " + ", ".join(changed) + (f" -- {a.note}" if a.note else "")
    put_public_file("store/catalog.json", data, msg)
    put_public_file("store/catalog.json.minisig", sig, msg)
    print(f"catalog #{cat['sequence']} published; commit {CATALOG} in the app repo")


if __name__ == "__main__":
    main()
