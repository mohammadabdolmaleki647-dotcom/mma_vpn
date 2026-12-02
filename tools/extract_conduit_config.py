#!/usr/bin/env python3
"""Extract the public network configuration from the pinned official Conduit CLI.

The official release binaries contain the configuration by design; their README says the
CLI uses its embedded network config. This is an unofficial attempt to use that configuration
with MMA's Android Psiphon core. It is NOT endorsed by Psiphon and may stop working or be
incompatible; do not print the contents. The generated file is bundled in the APK, so it must
not contain any user's private keys or an operator-supplied secret. Only the exact pinned
public binary is accepted. User identities are generated separately on the device.
"""
import argparse
import hashlib
import json
from pathlib import Path

EXPECTED_SHA256 = "41d33d3a7c6288a4ae62c17f01d0667034d8757c26259e338a22544701528227"
MAX_CONFIG_BYTES = 262144


def extract(binary: bytes) -> bytes:
    if hashlib.sha256(binary).hexdigest() != EXPECTED_SHA256:
        raise ValueError("official CLI SHA-256 does not match pinned release")
    decoder = json.JSONDecoder()
    marker = b'"PropagationChannelId"'
    matches = set()
    offset = 0
    while True:
        position = binary.find(marker, offset)
        if position < 0:
            break
        offset = position + len(marker)
        window = binary[max(0, position - MAX_CONFIG_BYTES):position]
        starts = [i for i, b in enumerate(window) if b == ord('{')][-256:]
        base = max(0, position - MAX_CONFIG_BYTES)
        for start in reversed(starts):
            text = binary[base + start:base + start + MAX_CONFIG_BYTES].decode('latin1')
            try:
                config, end = decoder.raw_decode(text)
            except (ValueError, RecursionError):
                continue
            if not isinstance(config, dict):
                continue
            if all(k in config for k in ('SponsorId', 'PropagationChannelId',
                                          'ServerEntrySignaturePublicKey', 'RemoteServerListSignaturePublicKey')):
                if config.get('DisableTunnels') is True and config.get('InproxyEnableProxy') is True:
                    matches.add(text[:end].encode('latin1'))
                break
    if len(matches) != 1:
        raise ValueError("expected exactly one official inproxy configuration")
    config = json.loads(next(iter(matches)).decode('utf-8'))
    # Never bundle a node's identity or a custom user's data. The public CLI configuration
    # should not carry either; fail closed if a future release changes that assumption.
    if config.get('InproxyProxySessionPrivateKey') or config.get('InproxyProxyPersonalCompartmentID'):
        raise ValueError("unexpected node-specific private configuration")
    return json.dumps(config, ensure_ascii=True, separators=(',', ':')).encode('ascii')


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('official_cli', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    data = extract(args.official_cli.read_bytes())
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(data)
    print('Pinned official inproxy configuration extracted; content suppressed.')


if __name__ == '__main__':
    main()
