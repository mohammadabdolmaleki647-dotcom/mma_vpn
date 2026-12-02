"""
Shared by the store tools: the catalog's signature (minisign, prehashed "ED" form -- the same scheme
the app already verifies for Geph, scanner/local/Minisign.kt) and small file helpers.

The secret key never enters the repository: it is read from $MMA_STORE_KEY (a file path) or from
$MMA_STORE_KEY_B64 (its contents, for CI). Its file format is ours: one line, base64 of
keyid[8] + ed25519 seed[32].
"""
import base64
import gzip
import hashlib
import io
import json
import os
import time

CATALOG_FORMAT = "mma-store-1"
ABIS = ("arm64-v8a", "armeabi-v7a")


def sha256_bytes(b):
    return hashlib.sha256(b).hexdigest()


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def gzip_bytes(b):
    """Deterministic gzip: no file name, no timestamp -- the same input always gives the same file."""
    out = io.BytesIO()
    with gzip.GzipFile(fileobj=out, mode="wb", compresslevel=9, mtime=0, filename="") as g:
        g.write(b)
    return out.getvalue()


def _secret():
    raw = os.environ.get("MMA_STORE_KEY_B64")
    if not raw and os.environ.get("MMA_STORE_KEY"):
        raw = open(os.environ["MMA_STORE_KEY"]).read()
    if not raw:
        raise SystemExit("no signing key: set MMA_STORE_KEY (path) or MMA_STORE_KEY_B64")
    b = base64.b64decode(raw.strip())
    return b[:8], b[8:40]


def public_key():
    import nacl.signing
    keyid, seed = _secret()
    pk = nacl.signing.SigningKey(seed).verify_key.encode()
    return base64.b64encode(b"Ed" + keyid + pk).decode()


def sign(data: bytes, file_name: str) -> str:
    """A minisign signature file for [data]."""
    import nacl.signing
    keyid, seed = _secret()
    sk = nacl.signing.SigningKey(seed)
    sig = sk.sign(hashlib.blake2b(data, digest_size=64).digest()).signature
    trusted = f"timestamp:{int(time.time())}\tfile:{file_name}\thashed"
    glob = sk.sign(sig + trusted.encode()).signature
    return (
        "untrusted comment: signature from the MMA store key\n"
        + base64.b64encode(b"ED" + keyid + sig).decode() + "\n"
        + "trusted comment: " + trusted + "\n"
        + base64.b64encode(glob).decode() + "\n"
    )


def new_key():
    """Print a fresh secret key line (keep it out of the repository)."""
    import nacl.signing
    keyid = os.urandom(8)
    seed = bytes(nacl.signing.SigningKey.generate())
    return base64.b64encode(keyid + seed).decode()


def dump_catalog(cat) -> bytes:
    return (json.dumps(cat, ensure_ascii=False, indent=1, sort_keys=False) + "\n").encode()
