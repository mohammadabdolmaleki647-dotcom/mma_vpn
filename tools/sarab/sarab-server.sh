#!/usr/bin/env bash
# Sarab server setup (MMA) -- docs/SARAB.md.
#
# Two roles:
#
#   exit   a VPS OUTSIDE Iran. Up to three inbounds on one Xray:
#            443/tcp  VLESS + XHTTP + Reality              (main carrier)
#            8443/tcp VLESS + TCP + Reality + Vision       (second carrier, and what relays forward to)
#            8080/tcp VLESS + XHTTP, no TLS, for a CDN     (only with --cdn-host; put the CDN in front)
#          Prints every carrier link, writes profile.json (feed it to sarab-sign.sh) and
#          relay-target.json (copy it to a relay).
#
#   relay  a VPS INSIDE Iran on a datacenter/IP that stays reachable in a shutdown (whitelisted).
#            --mode forward (default): a plain TCP forwarder (dokodemo-door) to the exit's 8443.
#                    The phone speaks Reality to the EXIT through it; the relay sees only bytes.
#            --mode chain: the relay terminates its own VLESS+Reality and dials the exit itself.
#
# Usage:
#   sudo ./sarab-server.sh exit  --host 203.0.113.7 [--sni www.speedtest.net] [--cdn-host cdn.example.com]
#   sudo ./sarab-server.sh relay --target relay-target.json --host 5.6.7.8 [--port 443] [--mode forward|chain] [--sni <domestic site>]
#   add --dry-run to only write the files into ./sarab-out (no install, no systemd).
set -euo pipefail

ROLE="${1:-}"; shift || true
HOST=""; SNI="www.speedtest.net"; CDN=""; TARGET=""; PORT="443"; MODE="forward"; DRY=0
while [ $# -gt 0 ]; do
  case "$1" in
    --host) HOST="$2"; shift 2 ;;
    --sni) SNI="$2"; shift 2 ;;
    --cdn-host) CDN="$2"; shift 2 ;;
    --target) TARGET="$2"; shift 2 ;;
    --port) PORT="$2"; shift 2 ;;
    --mode) MODE="$2"; shift 2 ;;
    --dry-run) DRY=1; shift ;;
    *) echo "unknown option $1" >&2; exit 1 ;;
  esac
done
[ -n "$ROLE" ] && [ -n "$HOST" ] || { sed -n '2,25p' "$0"; exit 1; }

OUT="./sarab-out"; mkdir -p "$OUT"
XRAY="${XRAY_BIN:-}"
if [ -z "$XRAY" ]; then
  if command -v xray >/dev/null; then XRAY="$(command -v xray)"
  elif [ -x /usr/local/bin/xray ]; then XRAY=/usr/local/bin/xray
  elif [ "$DRY" = 0 ]; then
    echo "Installing Xray (official installer)…"
    bash -c "$(curl -fsSL https://github.com/XTLS/Xray-install/raw/main/install-release.sh)" @ install
    XRAY=/usr/local/bin/xray
  else
    echo "xray not found; set XRAY_BIN for --dry-run" >&2; exit 1
  fi
fi

rand_hex() { head -c "$1" /dev/urandom | od -An -tx1 | tr -d ' \n'; }
urlenc() { python3 -c 'import sys,urllib.parse;print(urllib.parse.quote(sys.argv[1],safe=""))' "$1" 2>/dev/null || printf '%s' "$1"; }

install_config() {
  local cfg="$1"
  "$XRAY" run -test -c "$cfg" >/dev/null || { echo "xray rejected $cfg" >&2; "$XRAY" run -test -c "$cfg"; exit 1; }
  [ "$DRY" = 1 ] && { echo "dry run: $cfg is valid"; return; }
  install -m 600 "$cfg" /usr/local/etc/xray/config.json
  systemctl enable xray >/dev/null 2>&1 || true
  systemctl restart xray
  echo "xray restarted with the Sarab config."
}

if [ "$ROLE" = exit ]; then
  UUID="$("$XRAY" uuid)"
  KEYS="$("$XRAY" x25519)"
  # Xray prints either "Private key: …/Public key: …" (older) or "PrivateKey: …/Password: …" (newer).
  PRIV="$(printf '%s\n' "$KEYS" | awk -F': *' 'tolower($1) ~ /private/ {print $2; exit}')"
  PUB="$(printf '%s\n' "$KEYS" | awk -F': *' 'tolower($1) ~ /public|password/ {print $2; exit}')"
  SID="$(rand_hex 8)"
  XPATH="/$(rand_hex 6)"
  CPATH="/$(rand_hex 6)"

  python3 - "$OUT/exit.json" "$UUID" "$PRIV" "$SID" "$SNI" "$XPATH" "$CDN" "$CPATH" <<'PY'
import json, sys
out, uuid, priv, sid, sni, xpath, cdn, cpath = sys.argv[1:]
reality = lambda: {"show": False, "dest": f"{sni}:443", "serverNames": [sni], "privateKey": priv, "shortIds": [sid]}
sniff = {"enabled": True, "destOverride": ["http", "tls", "quic"]}
inb = [
  {"tag": "xhttp-reality", "listen": "0.0.0.0", "port": 443, "protocol": "vless",
   "settings": {"clients": [{"id": uuid}], "decryption": "none"},
   "streamSettings": {"network": "xhttp", "xhttpSettings": {"path": xpath, "mode": "auto"}, "security": "reality", "realitySettings": reality()},
   "sniffing": sniff},
  {"tag": "vision-reality", "listen": "0.0.0.0", "port": 8443, "protocol": "vless",
   "settings": {"clients": [{"id": uuid, "flow": "xtls-rprx-vision"}], "decryption": "none"},
   "streamSettings": {"network": "tcp", "security": "reality", "realitySettings": reality()},
   "sniffing": sniff},
]
if cdn:
  inb.append({"tag": "cdn-xhttp", "listen": "0.0.0.0", "port": 8080, "protocol": "vless",
   "settings": {"clients": [{"id": uuid}], "decryption": "none"},
   "streamSettings": {"network": "xhttp", "xhttpSettings": {"path": cpath, "mode": "auto"}},
   "sniffing": sniff})
cfg = {"log": {"loglevel": "warning"}, "inbounds": inb,
       "outbounds": [{"tag": "direct", "protocol": "freedom"}, {"tag": "block", "protocol": "blackhole"}],
       "routing": {"rules": [{"type": "field", "ip": ["geoip:private"], "outboundTag": "block"}]}}
json.dump(cfg, open(out, "w"), indent=2)
PY

  E="$(urlenc "$SNI")"
  L1="vless://$UUID@$HOST:443?security=reality&sni=$E&fp=chrome&pbk=$PUB&sid=$SID&type=xhttp&path=$(urlenc "$XPATH")&mode=auto#sarab-xhttp"
  L2="vless://$UUID@$HOST:8443?security=reality&sni=$E&fp=chrome&pbk=$PUB&sid=$SID&type=tcp&flow=xtls-rprx-vision#sarab-vision"
  LINKS=("$L1|reality-xhttp" "$L2|reality-vision")
  [ -n "$CDN" ] && LINKS+=("vless://$UUID@$CDN:443?security=tls&sni=$CDN&host=$CDN&fp=chrome&type=xhttp&path=$(urlenc "$CPATH")&mode=auto#sarab-cdn|cdn")

  # What a relay needs to reach this exit (forward mode uses only host/port).
  python3 - "$OUT/relay-target.json" "$HOST" "$UUID" "$PUB" "$SID" "$SNI" <<'PY'
import json, sys
out, host, uuid, pub, sid, sni = sys.argv[1:]
json.dump({"host": host, "port": 8443, "uuid": uuid, "pbk": pub, "sid": sid, "sni": sni,
           "outbound": {"tag": "to-exit", "protocol": "vless",
             "settings": {"vnext": [{"address": host, "port": 8443, "users": [{"id": uuid, "flow": "xtls-rprx-vision", "encryption": "none"}]}]},
             "streamSettings": {"network": "tcp", "security": "reality",
               "realitySettings": {"serverName": sni, "fingerprint": "chrome", "publicKey": pub, "shortId": sid}}}},
          open(out, "w"), indent=2)
PY

  python3 - "$OUT/profile.json" "${LINKS[@]}" <<'PY'
import json, sys
out, *links = sys.argv[1:]
carriers = [{"l": l.split("|")[0], "tag": l.split("|")[1]} for l in links]
json.dump({"sarab": 1, "id": "my-sarab", "name": "Sarab", "ver": 1, "pk": "__PK__",
           "carriers": carriers, "upd": ["https://REPLACE-with-a-mirror/sarab.txt"]},
          open(out, "w"), indent=2, ensure_ascii=False)
PY

  install_config "$OUT/exit.json"
  echo; echo "Carriers:"; for l in "${LINKS[@]}"; do echo "  ${l%%|*}"; done
  echo; echo "Files: $OUT/profile.json (edit, then: sarab-sign.sh sign), $OUT/relay-target.json (for relays)"
  [ -n "$CDN" ] && echo "CDN: proxy $CDN to this server's port 8080 (HTTP origin), TLS at the CDN edge."
  exit 0
fi

if [ "$ROLE" = relay ]; then
  [ -f "$TARGET" ] || { echo "--target relay-target.json (from the exit) is required" >&2; exit 1; }
  if [ "$MODE" = forward ]; then
    python3 - "$OUT/relay.json" "$TARGET" "$PORT" <<'PY'
import json, sys
out, target, port = sys.argv[1:]
t = json.load(open(target))
json.dump({"log": {"loglevel": "warning"},
  "inbounds": [{"tag": "fwd", "listen": "0.0.0.0", "port": int(port), "protocol": "dokodemo-door",
                "settings": {"address": t["host"], "port": t["port"], "network": "tcp"}}],
  "outbounds": [{"tag": "direct", "protocol": "freedom"}]}, open(out, "w"), indent=2)
PY
    L="vless://$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["uuid"])' "$TARGET")@$HOST:$PORT?security=reality&sni=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["sni"])' "$TARGET")&fp=chrome&pbk=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["pbk"])' "$TARGET")&sid=$(python3 -c 'import json,sys;print(json.load(open(sys.argv[1]))["sid"])' "$TARGET")&type=tcp&flow=xtls-rprx-vision#sarab-relay"
  else
    UUID="$("$XRAY" uuid)"; KEYS="$("$XRAY" x25519)"
    PRIV="$(printf '%s\n' "$KEYS" | awk -F': *' 'tolower($1) ~ /private/ {print $2; exit}')"
    PUB="$(printf '%s\n' "$KEYS" | awk -F': *' 'tolower($1) ~ /public|password/ {print $2; exit}')"
    SID="$(rand_hex 8)"
    python3 - "$OUT/relay.json" "$TARGET" "$PORT" "$UUID" "$PRIV" "$SID" "$SNI" <<'PY'
import json, sys
out, target, port, uuid, priv, sid, sni = sys.argv[1:]
t = json.load(open(target))
json.dump({"log": {"loglevel": "warning"},
  "inbounds": [{"tag": "relay-in", "listen": "0.0.0.0", "port": int(port), "protocol": "vless",
    "settings": {"clients": [{"id": uuid, "flow": "xtls-rprx-vision"}], "decryption": "none"},
    "streamSettings": {"network": "tcp", "security": "reality",
      "realitySettings": {"dest": f"{sni}:443", "serverNames": [sni], "privateKey": priv, "shortIds": [sid]}},
    "sniffing": {"enabled": True, "destOverride": ["http", "tls"]}}],
  "outbounds": [t["outbound"], {"tag": "direct", "protocol": "freedom"}],
  "routing": {"rules": [{"type": "field", "inboundTag": ["relay-in"], "outboundTag": "to-exit"}]}}, open(out, "w"), indent=2)
PY
    L="vless://$UUID@$HOST:$PORT?security=reality&sni=$(urlenc "$SNI")&fp=chrome&pbk=$PUB&sid=$SID&type=tcp&flow=xtls-rprx-vision#sarab-relay-chain"
  fi
  install_config "$OUT/relay.json"
  echo; echo "Relay carrier (add it FIRST in profile.json, tag \"relay-IR\"):"; echo "  $L"
  exit 0
fi

echo "role must be exit or relay" >&2; exit 1
