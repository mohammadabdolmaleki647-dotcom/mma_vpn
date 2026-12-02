# Incomplete / half-finished features in MMA

Audit date: 2026-11-25 (against MMA 1.4.0). Everything below is real and verifiable in this
tree — no marketing, no "coming soon" claims. Each entry says what exists today and what is
missing to call it done.

## 1. Fixed-IP finder: persisted; engines now read it back (finished round 10)
- **Exists:** `ui/FixedIpScreen.kt` — pick a country (`assets/ip/*.txt`), the screen probes
  every Cloudflare proxy IP with a real TLS request and shows which ones answer. The chosen
  IP is copied to the clipboard AND persisted (`fixed_ip_prefs`/`last`), and the country list
  now shows a one-tap "Last pick" row on every visit. The Nahan/Edg/MLM proxy-IP fields also
  offer a one-tap «Use the picked fixed IP» suggestion while they are empty (explicit tap only —
  never auto-filled: a Cloudflare edge IP and a panel's own proxy are different kinds of address).
- **Finished (round 10):** the engines read the choice back — Nahan (edit + add-user dialog),
  Edg and MLM settings initialise an EMPTY `proxy_ip` field from `fixed_ip_prefs/last`
  (editable, never forced over a non-empty value; the suggestion row still covers cleared
  fields). WARP-endpoint use was not added: `CfWarpEngine` keeps its own identity/account path
  and a raw edge IP is not a WARP endpoint.

## 2. No true "fixed exit IP" for every engine (combined/hybrid methods)
- A tunnel whose *final* egress is a fixed IP the user owns requires either (a) the tunnel
  server itself sitting on that static IP (already supported: enter your own VPS in any
  server-based engine), or (b) a relay the user runs behind the tunnel (the in-app Sarab
  `relay-IR` carrier is exactly this pattern for a domestic static IP).
- **Missing:** ~~a generic chain builder UI~~ **built round 10, engine layers round 13** —
  `ui/chain/ChainScreen.kt` composes «inner node → second node → outer layer» through
  `MmaXray`/`generateConfig` + `proxySettings`, tile «زنجیره» in CONNECT. Round 13 added the
  OUTER = running local engine option: any of brook/hysteria1/tuic/mieru/juicity/anytls/
  shadowtls/ssh/bale publishes `socksPortNow()` and the chain dials into that live SOCKS —
  «several VPNs stacked». Still out of scope: a binary engine as an INNER/middle layer (they
  are whole-process, not Xray outbounds — inner layers stay vless/vmess/trojan/ss).

## 3. Protocols that are NOT in the bundled Xray core (verified with Xray 26.11.9 `xray run -test`)
- **Supported:** vmess, vless, trojan, shadowsocks, socks, http, wireguard, hysteria2
  (protocol `hysteria` + `version: 2`), gRPC transport (parsed in `VpnConfig`), xhttp.
- **Missing (each needs its own binary + engine + screen, like `libbale`):**
  AnyTLS, SSH (xray's — the feature request XTLS/Xray-core#5682 was closed as *not planned*,
  so this means a small SSH dynamic-forward client of our own or an external core), NaiveProxy,
  NaiveProxy (Chromium-scale — will not be attempted). Juicity, ShadowTLS, AnyTLS and
  SSH: **built round 11** (`libjuicity.so`, `libshadowtls.so`, `libanytls.so`, `libssh.so` —
  SSH is our own client in `third_party/mma-ssh`, since Xray has no SSH outbound).
  QUIC transport for vless/vmess was also removed from the core.
- **Brook, Hysteria 1, TUIC, Mieru, Juicity, ShadowTLS, AnyTLS, SSH and Hysteria 2: built
  (rounds 6–11, 16)** — nine binaries from source in CI (SSH is in-repo), engines + screens
  shipped. Hysteria 2 (`libhysteria2.so`, Go 1.26 step) is the hy2 engine — `hy2://` links in
  freeconfig/hunter now have a real backend.
  sing-box (`libsingbox.so`, round 21, SagerNet tag v1.14.4) is the universal engine: it runs
  the user's pasted JSON config verbatim (local SOCKS injected). No `sing-box://` link or
  subscription-URL parser yet — JSON paste only, by design for the first cut.
  Not attempted: NaiveProxy (Chromium-scale build, infeasible on CI).

## 4. Engine packages without their own board tile — by design (corrected round 5)
Every package below HAS a working screen; none is dead. The original "orphan" claim came from
grepping home-tile ids only and was wrong:
- `subgenerator` → the «Sub Link» tile in the tools folder (`ui/sublink/*`).
- `gozargah`, `netra`, `nova`, `arena`, `spider`, Edg/Nahan/MLM settings → installed and opened
  from the Cloud account tab (`CloudTab` third-party panel sections).
- `rstaspoof` → the «اورژانس ۳» (SNI) screen (`EmergencyLevel3Screen`).
- `gateway` → cloud-account gateway settings plus the VPN Gate info pages.
They are absent from the home board on purpose: cloud panels live under their account.

## 5. State-file TODOs (from the files themselves)
- `FLUX_IMPLEMENTATION_STATE.md`: mux benchmark numbers not collected; no real-device
  measurement session yet.
- `MAE_IMPLEMENTATION_STATE.md`: session-4 phone scenarios (the "verify on a phone" list)
  still unverified.
- **Device checklist (run on a real phone — CI cannot do these):**
  1. FLUX: open Lab → bench a FLUX node 3×, note avg mux throughput in
     `FLUX_IMPLEMENTATION_STATE.md`.
  2. MAE: walk the session-4 scenarios (Wi-Fi↔data handoff, battery saver, captive portal)
     and tick each in `MAE_IMPLEMENTATION_STATE.md`.
  3. Chain: save two nodes, connect «زنجیره» with layer1+layer2, verify the exit IP changes to
     layer-2's server; repeat with only the fixed hop.

## 6. Dead resources
- `emergency_in_development`, `emergency_available_soon`: 0 references in code.
- ~~Launcher icon was not redesigned~~ — replaced in the 1.4.0 round-4 pass (original shield-M art, all densities).

## 7. Requested-but-not-built roadmap (agreed list, honest status)
| Item | Status |
|---|---|
| Through-tunnel speed test | **built** — Lab pulls a 25 MB payload from Cloudflare's speed endpoint over the current path (inside the tunnel when up) |
| Scheduled connect | **built** — daily HH:MM alarm (exact, inexact fallback) plus an independent on-charger trigger; boot/update re-arm; runs the widget Quick connect |
| Subconverter URL support | **built** — optional base URL in the subscriptions section; every update fetches `<base>?target=v2ray&url=…` when set |
| DNS adblock mode | **built** — opt-in bundled list poisoned as `domain:` dns.hosts entries in the configs the app builds (per-app scoping not included) |
| Import from v2rayNG / NekoBox (other-app intents) | **built** — VIEW intent-filter for vless/vmess/trojan/ss/hy2/hysteria2; MainActivity saves the link as a node and lands on the list |
| Generic engine-chain builder | not built (see §2) |
| Cloud backup of settings | **built** — Settings › Backup & restore writes one encrypted file through the system picker (Google Drive included) or the share sheet; nothing is uploaded by the app itself |
| Hotspot one-tap wizard | **built** — the LAN state card walks the four blockers with the fix under each, one-tap local hotspot (`LanHotspot` + permission flow), system-tethering deep link, and a doctor with per-row fixes (verified round 5) |
| Quality history graph | **built** — every bench run appends avg/best/count (capped 60) and Lab draws a 30-bar sparkline with the last run’s figures |
| GST auto-fastest relay | **built** — per-relay latency history, «Fastest first» sort row, engine orders fastest-first |

## 8. Environment notes
- The JVM/kotlinc bench (`~/.cache/kt`) is wiped by sandbox restores — unit tests
  (e.g. `HunterEngineTest`) run in CI's `test` job, not locally.
- Android is never compiled locally (no SDK here); CI produces the APKs.
- A sandbox restore once again dropped the previous commit from `git log`; the content was
  recovered byte-for-byte from `mma-1.4.0-source.zip` (git archive of that commit) and
  recommitted. Verify `git log` at the start of every session.
