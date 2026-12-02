#!/usr/bin/env python3
"""
Publish an app release to the public repository: the APKs, a patch from each of the last releases'
APKs (apkpatch.py), and update.json, which the app reads to find the patch for exactly the APK it is
running (UpdateChecker.findPatch).

    publish_release.py --apks DIR --version 1.4.3 --notes notes.md [--previous 3] [--dry-run]

DIR holds mma-<version>-<abi>-release.apk. Patches are made between APKs of the same split
(arm64 -> arm64, …): that is what a phone has installed and what it would download.
"""
import argparse
import glob
import hashlib
import json
import os
import re
import sys
import urllib.request

sys.path.insert(0, os.path.dirname(__file__))
import apkpatch  # noqa: E402
from publish_cores import PUBLIC_REPO, api  # noqa: E402

SPLIT = re.compile(r"^mma-(?P<ver>[0-9][^-]*)-(?P<abi>arm64-v8a|armeabi-v7a|universal)-release\.apk$")


def sha(path):
    return apkpatch.sha256_file(path).hex()


def download(url, dest):
    if os.path.exists(dest):
        return dest
    with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "mma-store-tools"}), timeout=900) as r, open(dest + ".part", "wb") as f:
        while True:
            b = r.read(1 << 20)
            if not b:
                break
            f.write(b)
    os.rename(dest + ".part", dest)
    return dest


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apks", required=True)
    ap.add_argument("--version", required=True)
    ap.add_argument("--notes", required=True)
    ap.add_argument("--previous", type=int, default=3)
    ap.add_argument("--work", default="/var/tmp/mma-release-work")
    ap.add_argument("--dry-run", action="store_true")
    a = ap.parse_args()
    os.makedirs(a.work, exist_ok=True)

    new = {}
    for p in glob.glob(os.path.join(a.apks, "*.apk")):
        m = SPLIT.match(os.path.basename(p))
        if m and m["ver"] == a.version:
            new[m["abi"]] = p
    if not new:
        raise SystemExit("no APKs for this version")

    rels = api("GET", f"https://api.github.com/repos/{PUBLIC_REPO}/releases?per_page=30") or []
    prev = [r for r in rels if r["tag_name"].startswith("v") and r["tag_name"] != f"v{a.version}" and not r["draft"]][: a.previous]

    patches, files = [], []
    for r in prev:
        for asset in r["assets"]:
            m = SPLIT.match(asset["name"])
            if not m or m["abi"] not in new:
                continue
            old = download(asset["browser_download_url"], os.path.join(a.work, asset["name"]))
            name = f"mma-{m['ver']}-to-{a.version}-{m['abi']}.mmapatch"
            out = os.path.join(a.work, name)
            size = apkpatch.make(old, new[m["abi"]], out)
            if size > os.path.getsize(new[m["abi"]]) * 0.8:
                print(f"  {name}: not worth it, skipped")
                os.remove(out)
                continue
            patches.append({
                "abi": m["abi"], "from_version": m["ver"], "from_sha256": sha(old),
                "to_name": os.path.basename(new[m["abi"]]), "to_sha256": sha(new[m["abi"]]),
                "name": name, "size": size, "sha256": sha(out),
            })
            files.append(out)

    manifest = {
        "format": "mma-update-1",
        "version": a.version,
        "apks": [{"abi": abi, "name": os.path.basename(p), "size": os.path.getsize(p), "sha256": sha(p)} for abi, p in sorted(new.items())],
        "patches": patches,
    }
    mpath = os.path.join(a.work, "update.json")
    with open(mpath, "w") as f:
        json.dump(manifest, f, indent=1)
    print(json.dumps(manifest, indent=1))
    if a.dry_run:
        return

    drafts = [r for r in rels if r["draft"] and r["tag_name"] == f"v{a.version}"]
    rel = (drafts[0] if drafts else None) or api("GET", f"https://api.github.com/repos/{PUBLIC_REPO}/releases/tags/v{a.version}") or api(
        "POST", f"https://api.github.com/repos/{PUBLIC_REPO}/releases", {
            "tag_name": f"v{a.version}", "name": f"MMA {a.version}", "body": open(a.notes).read(),
            # A draft until every file is up: a phone never sees a release without its APK.
            "draft": True, "prerelease": False,
            "target_commitish": "main",
        })
    up = rel["upload_url"].split("{")[0]
    have = {x["name"] for x in rel.get("assets", [])}
    # The APKs and patches first, update.json last: a phone that sees update.json finds everything it names.
    for p in list(new.values()) + files + [mpath]:
        n = os.path.basename(p)
        if n in have:
            continue
        data = open(p, "rb").read()
        res = api("POST", f"{up}?name={n}", raw=data, ctype="application/octet-stream")
        d = (res or {}).get("digest", "")
        ok = d == "sha256:" + hashlib.sha256(data).hexdigest()
        print(f"  uploaded {n} ({len(data)} bytes) digest {'ok' if ok else d}")
    if rel.get("draft"):
        rel = api("PATCH", rel["url"], {"draft": False, "make_latest": "true"})
    print(rel["html_url"])


if __name__ == "__main__":
    main()
