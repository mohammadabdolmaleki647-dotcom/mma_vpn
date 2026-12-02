#!/usr/bin/env python3
"""Stage public Ceno client settings and pinned Ouinet AAR; never copy telemetry settings."""
import hashlib
import json
import sys
from pathlib import Path

if len(sys.argv) != 4:
    raise SystemExit('usage: prepare_ouinet.py AAR PUBLIC-CONFIG INJECTOR-CERT')
inputs = [Path(x) for x in sys.argv[1:]]
expected = [
    '2b76694e1aeeff8555a96911148c1ab69b6d5531cf93424b82f9cdf9d37e53c0',
    'c23bd5949ccec895776e48f24c39b4b8207f5afbdc27940acf82a1f6b5cdd665',
    '6cf59b6f1c786364b3b73a376fa420c847acc540a6316e4fce97c58ca5aff417',
]
for p, digest in zip(inputs, expected):
    if hashlib.sha256(p.read_bytes()).hexdigest() != digest:
        raise SystemExit('Ouinet upstream input SHA-256 mismatch')
settings = {}
for line in inputs[1].read_text().splitlines():
    if '=' not in line or line.lstrip().startswith('#'):
        continue
    name, value = (x.strip() for x in line.split('=', 1))
    if name in ('cache-type', 'cache-http-public-key', 'injector-credentials'):
        if name in settings:
            raise SystemExit('duplicate public client setting')
        settings[name] = value
if set(settings) != {'cache-type', 'cache-http-public-key', 'injector-credentials'}:
    raise SystemExit('public client settings missing')
assets = Path('app/src/main/assets/ouinet-public')
assets.mkdir(parents=True, exist_ok=True)
(assets / 'settings.json').write_text(json.dumps(settings) + '\n')
(assets / 'injector.pem').write_bytes(inputs[2].read_bytes())
out = Path('app/libs/ouinet.aar')
out.parent.mkdir(parents=True, exist_ok=True)
out.write_bytes(inputs[0].read_bytes())
print('Pinned public Ouinet artifacts staged (telemetry excluded).')
