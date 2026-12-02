#!/usr/bin/env bash
# Driven by .github/workflows/device-test.yml inside a booted emulator.
set -u
PKG=com.mma.vpn
HOOK=$PKG/com.mlmvpn.scanner.utils.TestHook
OUT=device-test
mkdir -p "$OUT"
SUMMARY=${GITHUB_STEP_SUMMARY:-$OUT/summary.md}

APK=$(ls apk/*universal*.apk 2>/dev/null | head -1)
[ -n "$APK" ] || APK=$(ls apk/*.apk | head -1)
echo "installing $APK"
adb install -r -g "$APK" || { echo "install failed"; exit 1; }
# What a user grants on first use: the VPN consent dialog and notifications.
adb shell appops set $PKG ACTIVATE_VPN allow
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
adb shell cmd deviceidle whitelist +$PKG >/dev/null 2>&1 || true
# Opened once, as a user would, so first-run work (cores unpacked, lists seeded) happens.
adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 25
HOST_IP=$(curl -s --max-time 10 https://api.ipify.org || echo "?")
echo "runner ip: $HOST_IP"

hook() { adb shell am broadcast -n $HOOK -a "com.mlmvpn.scanner.$1" "${@:2}" >/dev/null; }
status() {
  adb logcat -c
  hook TEST_STATUS
  sleep 10
  adb logcat -d -s MMATEST:I | grep "status " | tail -1
}

{
  echo "## MMA device test"
  echo
  echo "runner IP (no tunnel): \`$HOST_IP\`"
  echo
} >> "$SUMMARY"

adb logcat -c
adb logcat -v time > "$OUT/logcat-all.txt" 2>&1 &
LOGPID=$!

# «کانفیگز» first: every default source fetched and a round tested, so its report lands in the
# summary and Quick Connect races its finds too.
echo "=== configs"
cstart=$(date +%s)
cline="skipped"
[ "${CONFIGS:-yes}" = "yes" ] && { hook TEST_CONFIGS; cline=""; }
while [ -z "$cline" ] && [ $(( $(date +%s) - cstart )) -lt 420 ]; do
  sleep 15
  cline=$(grep "configs total=" "$OUT/logcat-all.txt" | tail -1)
  [ -n "$cline" ] && break
done
echo "  $cline"
{
  echo
  echo "configs ($(( $(date +%s) - cstart )) s): \`$(echo "$cline" | sed 's/.*configs total=/total=/' | cut -c1-900)\`"
  echo
  echo "| method | result | seconds | exit IP | last status |"
  echo "|---|---|---|---|---|"
} >> "$SUMMARY"

for m in $METHODS; do
  echo "=== $m"
  start=$(date +%s)
  hook TEST_CONNECT --es method "$m"
  result="no"
  line=""
  ip="-"
  while [ $(( $(date +%s) - start )) -lt 170 ]; do
    sleep 10
    line=$(status)
    echo "  $line"
    if echo "$line" | grep -q "phase=CONNECTED"; then
      ip=$(echo "$line" | sed -n 's/.* ip=\([^ ]*\).*/\1/p')
      if echo "$line" | grep -q "vpn=true"; then
        if [ -n "$ip" ] && [ "$ip" != "-" ] && [ "$ip" != "$HOST_IP" ]; then result="yes"; break; fi
        # Direct is anti-DPI on the phone's own line: the exit IP is the phone's, by design.
        if [ "$m" = "direct" ] && [ "$ip" = "$HOST_IP" ]; then result="yes (own IP, by design)"; break; fi
        result="tunnel up, no exit IP"
      else
        result="connected, but no system VPN"
      fi
    fi
  done
  secs=$(( $(date +%s) - start ))
  # The in-app log for this method, then down before the next one.
  adb logcat -c
  hook TEST_LOG
  sleep 4
  adb logcat -d -s MMATEST-LOG:I > "$OUT/$m-applog.txt"
  hook TEST_DISCONNECT
  sleep 12
  clean=$(echo "$line" | sed 's/|/\//g' | cut -c1-220)
  echo "| $m | $result | $secs | $ip | \`$clean\` |" >> "$SUMMARY"
done

kill $LOGPID 2>/dev/null || true
[ "$SUMMARY" = "$OUT/summary.md" ] || cp "$SUMMARY" "$OUT/summary.md" 2>/dev/null || true
exit 0
