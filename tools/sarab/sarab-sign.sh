#!/usr/bin/env bash
# Sarab profile signer (MMA). Needs only openssl, base64, tr, sed.
#
#   ./sarab-sign.sh keygen                 -> sarab.key (keep secret) + sarab.pub.b64 (goes into the profile)
#   ./sarab-sign.sh sign profile.json      -> prints the signed  sarab://BODY.SIG  link
#   ./sarab-sign.sh plain profile.json     -> prints an unsigned sarab://BODY link (no auto-update)
#
# profile.json may contain "pk": "__PK__"; it is replaced with sarab.pub.b64 before signing.
# Raise "ver" every time you publish: phones accept only a NEWER version signed by the SAME key.
# See docs/SARAB.md.
set -euo pipefail
KEY="${SARAB_KEY:-sarab.key}"
PUB="${SARAB_PUB:-sarab.pub.b64}"

b64url() { base64 | tr -d '\n=' | tr '+/' '-_'; }

case "${1:-}" in
  keygen)
    [ -e "$KEY" ] && { echo "$KEY already exists; refusing to overwrite (it would orphan every phone's pin)." >&2; exit 1; }
    umask 077
    openssl ecparam -name prime256v1 -genkey -noout -out "$KEY"
    openssl ec -in "$KEY" -pubout -outform DER 2>/dev/null | base64 | tr -d '\n' > "$PUB"
    echo "private key: $KEY  (back it up offline; never upload it)"
    echo "public key : $(cat "$PUB")"
    ;;
  sign|plain)
    f="${2:?usage: $0 sign profile.json}"
    body="$(mktemp)"; trap 'rm -f "$body" "$body.sig"' EXIT
    if [ -f "$PUB" ]; then sed "s#__PK__#$(cat "$PUB")#g" "$f" > "$body"; else cp "$f" "$body"; fi
    # Compact the JSON when python3 is there (shorter links); the bytes signed are the bytes sent.
    if command -v python3 >/dev/null; then
      python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); open(sys.argv[1],"w").write(json.dumps(d,ensure_ascii=False,separators=(",",":")))' "$body"
    fi
    if [ "$1" = plain ]; then
      printf 'sarab://%s\n' "$(b64url < "$body")"
    else
      [ -f "$KEY" ] || { echo "no $KEY; run: $0 keygen" >&2; exit 1; }
      grep -q '__PK__' "$body" && { echo "pk placeholder left; run keygen first" >&2; exit 1; }
      openssl dgst -sha256 -sign "$KEY" -out "$body.sig" "$body"
      printf 'sarab://%s.%s\n' "$(b64url < "$body")" "$(b64url < "$body.sig")"
    fi
    ;;
  *)
    sed -n '2,12p' "$0"; exit 1 ;;
esac
