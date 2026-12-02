#!/usr/bin/env python3
"""
MMA's APK patch ("تکه‌ی به‌روزرسانی"): the new APK described as pieces of the APK already installed on
the phone plus only the bytes that are new.

An installed APK is kept by Android byte for byte (`applicationInfo.sourceDir`), and a release changes a
few entries of it -- the code, the resources, the cores that really changed. Every entry whose
compressed bytes are identical in both APKs is a COPY of a range of the old file; everything else
(headers, changed entries, the signing block, the central directory) is carried in the patch, zlib-
compressed when that helps. The phone rebuilds the new APK, checks its SHA-256 against the one the
release publishes, and only then hands it to the system installer -- the signature inside the rebuilt
file is the release's own, untouched.

Format, all integers little-endian:

    b"MMAPATCH1\\n"
    old_sha256[32]  new_sha256[32]  new_size:u64
    ops…, each a type byte:
      0x01 COPY  offset:u64 length:u64        bytes of the old APK
      0x02 RAW   length:u64 bytes[length]
      0x03 ZRAW  rawlen:u64 zlen:u64 zbytes   zlib (RFC 1950) of rawlen bytes
      0x00 END

Usage:
    apkpatch.py make  OLD.apk NEW.apk OUT.mmapatch
    apkpatch.py apply OLD.apk PATCH.mmapatch OUT.apk      (what the phone does; for testing)
"""
import hashlib
import struct
import sys
import zipfile
import zlib

MAGIC = b"MMAPATCH1\n"
COPY, RAW, ZRAW, END = 1, 2, 3, 0
MIN_COPY = 64            # shorter matches are not worth an op
CHUNK = 1 << 20          # literal runs are compressed in pieces of this size


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.digest()


def data_ranges(path):
    """(name, crc, csize, usize, method, data_start) for every entry, in file order."""
    out = []
    with open(path, "rb") as raw, zipfile.ZipFile(path) as z:
        for i in z.infolist():
            raw.seek(i.header_offset)
            h = raw.read(30)
            if h[:4] != b"PK\x03\x04":
                raise ValueError(f"{path}: bad local header for {i.filename}")
            n, e = struct.unpack("<HH", h[26:30])
            out.append((i.filename, i.CRC, i.compress_size, i.file_size, i.compress_type, i.header_offset + 30 + n + e))
    out.sort(key=lambda r: r[5])
    return out


def make(old_path, new_path, out_path):
    old = open(old_path, "rb").read()
    new = open(new_path, "rb").read()
    index = {}
    for name, crc, cs, us, m, ds in data_ranges(old_path):
        index.setdefault((crc, cs, us, m), []).append(ds)

    ops = []          # ("copy", off, len) | ("lit", start, end)
    pos = 0
    for name, crc, cs, us, m, ds in data_ranges(new_path):
        if cs < MIN_COPY:
            continue
        src = None
        for cand in index.get((crc, cs, us, m), []):
            if old[cand:cand + cs] == new[ds:ds + cs]:
                src = cand
                break
        if src is None:
            continue
        if ds > pos:
            ops.append(("lit", pos, ds))
        if ops and ops[-1][0] == "copy" and ops[-1][1] + ops[-1][2] == src:
            ops[-1] = ("copy", ops[-1][1], ops[-1][2] + cs)
        else:
            ops.append(("copy", src, cs))
        pos = ds + cs
    if pos < len(new):
        ops.append(("lit", pos, len(new)))

    copied = literal = 0
    with open(out_path, "wb") as f:
        f.write(MAGIC + hashlib.sha256(old).digest() + hashlib.sha256(new).digest() + struct.pack("<Q", len(new)))
        for op in ops:
            if op[0] == "copy":
                f.write(struct.pack("<BQQ", COPY, op[1], op[2]))
                copied += op[2]
                continue
            for s in range(op[1], op[2], CHUNK):
                piece = new[s:min(s + CHUNK, op[2])]
                literal += len(piece)
                z = zlib.compress(piece, 9)
                if len(z) < len(piece) * 0.95:
                    f.write(struct.pack("<BQQ", ZRAW, len(piece), len(z)) + z)
                else:
                    f.write(struct.pack("<BQ", RAW, len(piece)) + piece)
        f.write(bytes([END]))
    size = open(out_path, "rb").seek(0, 2)
    print(f"{out_path}: {size} bytes for a {len(new)}-byte APK "
          f"({copied} copied from the old one, {literal} carried)")
    # Never publish a patch that has not been applied once.
    check = out_path + ".check"
    apply(old_path, out_path, check)
    import os
    os.remove(check)
    return size


def apply(old_path, patch_path, out_path):
    with open(patch_path, "rb") as p, open(old_path, "rb") as old, open(out_path, "wb") as out:
        if p.read(len(MAGIC)) != MAGIC:
            raise ValueError("not an MMA patch")
        old_sha, new_sha = p.read(32), p.read(32)
        (new_size,) = struct.unpack("<Q", p.read(8))
        if sha256_file(old_path) != old_sha:
            raise ValueError("the patch is for a different APK")
        h = hashlib.sha256()
        written = 0

        def emit(b):
            nonlocal written
            out.write(b)
            h.update(b)
            written += len(b)

        while True:
            t = p.read(1)[0]
            if t == END:
                break
            if t == COPY:
                off, ln = struct.unpack("<QQ", p.read(16))
                old.seek(off)
                while ln:
                    b = old.read(min(ln, 1 << 20))
                    if not b:
                        raise ValueError("copy past the end of the old APK")
                    emit(b)
                    ln -= len(b)
            elif t == RAW:
                (ln,) = struct.unpack("<Q", p.read(8))
                emit(p.read(ln))
            elif t == ZRAW:
                rl, zl = struct.unpack("<QQ", p.read(16))
                b = zlib.decompress(p.read(zl))
                if len(b) != rl:
                    raise ValueError("bad compressed piece")
                emit(b)
            else:
                raise ValueError(f"unknown op {t}")
        if written != new_size or h.digest() != new_sha:
            raise ValueError("the rebuilt APK does not match")
    print(f"{out_path}: rebuilt, {written} bytes, sha256 {new_sha.hex()}")


if __name__ == "__main__":
    if len(sys.argv) != 5 or sys.argv[1] not in ("make", "apply"):
        sys.exit(__doc__)
    (make if sys.argv[1] == "make" else apply)(*sys.argv[2:])
