## Experimental Adaptive Pulse (serverless Direct mode)

- Added an optional per-destination selection policy in Direct: tests the five existing fragmentation techniques against Instagram, Telegram and X, chooses a fastest working pattern for each recognized domain, and uses the broadest pattern as fallback. The final configuration is checked again; only at least one successful target is reported, not all-app success.
- Uses non-Google/non-Cloudflare DoH choices plus system DNS fallback; adaptive verification and watchdog do not require Google or Cloudflare. The target services, Android system DNS, and unrelated app features may still use those providers. No exit server, no IP change, no claim of new protocol or guaranteed circumvention. QUIC is refused; destination-domain detection and live compatibility remain unverified.
- Added `AdaptivePlannerTest` for selection logic and `docs/ADAPTIVE_PULSE.md`. Static checks: DNS wire query, resolver list, rule order, `git diff --check`. No build, unit-test execution, device or network test of this mode.


## Retire the legacy Xray DNS tunnel

- Removed the unused `mmadns`/`xdns` client, tests, assets, translations, old setup guide and Sarab DNS server option; the independent Lab DNS guard keeps its physical resolver selection.
- Kept only the retired engine identifier for migration: old remembered sessions cannot replay stale Xray configs, and old home-layout entries stay retired. Historical release notes remain historical.
- External research only: four public DNSTT candidates shared in a GitHub issue were tried with the released VayDNS client in DNSTT compatibility mode, limited UDP DNS rate, a SOCKS5 HTTPS request and 22-second timeout. None completed the Noise handshake or fetched the page from this environment; this does not prove the services are unavailable from every network. Five public resolvers answered a normal example.com query, which does not establish tunnel functionality.
- No Android build, unit test, or device test was run. XML parsing, shell syntax, and `git diff --check` were checked separately.

# MMA — what changed from MLM VPN

Base: `mlmvpn/mlmvpn_android` commit `c56b89f` (app source 1.2.45, the last commit with the whole
tree; tags v1.2.46–v1.2.49 point to it). Baseline commit in this repo: `5881b77`.

## Identity
| | MLM VPN | MMA |
|---|---|---|
| App name (launcher, tiles, widgets, About) | Mlm Vpn / MLMVPN | **MMA** |
| applicationId | `com.mlmvpn.scanner` | **`com.mma.vpn`** (installs next to the original) |
| Version | 1.2.45 (81) | **1.0.0 (1)** |
| APK name | `mlmvpn-<ver>-<abi>-release.apk` | `mma-<ver>-<abi>-release.apk` |
| Gradle root project | — | `MMA` |

The Kotlin package stays `com.mlmvpn.scanner` (renaming 840 files gains nothing and breaks
every manifest/class reference). Feature names that are *protocols* — the "MLM panel" (the
Cloudflare worker `mlm_worker.js`) and similar — keep their names, because they describe what is
deployed on your Cloudflare account. "MLM Scout", "MLM Gateway", "MLM Adaptive Engine" and
"MLM FLUX" became "MMA …".

## Removed: the Gereh messenger (MLM CHAT)
- `chat/` (Telegram fork, `:TMessagesProj`) and `mlm-chat/` (Rust core) are not in the tree;
  `settings.gradle` no longer includes them, `app/build.gradle` no longer applies their plugin.
- Deleted: `scanner/chat/*`, `GerehAppLinks`, `GerehCloudLink`, `GerehConfigLink`,
  `GerehImportActivity`, `GerehTileMenu`, `GerehWidget`, `widget_gereh.xml`, `gereh_logo.xml`,
  their manifest entries and 33 strings (in all four languages).
- `MlmApp` is a plain `Application` (no `:chat` process branch).
- Home: the tile, its long-press menu, search entry and default position are gone; saved layouts
  that still list `mlmchat` are cleaned on load (`HomeLayoutStore.REMOVED_TILES`).

## Removed: the store
- Deleted `scanner/store/*`, `ui/store/*`, `store/channel.spec.json`, `scripts/store-channel.js`,
  the store tile and its tests.
- Replacements:
  - `net/GithubNet.kt` — the plain HTTPS/GitHub helpers (panels that fetch their upstream
    worker code, the optional self-update).
  - `local/LocalFiles.kt` — assets shipped in the APK (no downloaded overrides).
  - `local/LocalEngines.kt` — engines shipped in `jniLibs` only; a missing one fails with a
    clear sentence instead of a download. See **BINARIES.md**.
  - `utils/Tr.kt` — the `tr(fa, en)` helper that used to live in the store package.
- Arena: the "update panel via store" step became install-or-nothing.
- OpenVPN screen: the "Update core" row is gone.

## Self-update
`UpdateChecker` is **off** unless you set `UPDATE_REPO` in `app/build.gradle`
(e.g. `"yourname/mma"`) and publish `mma-<ver>-<abi>-release.apk` assets there.

## Other
- About: donation/Telegram/YouTube rows removed; replaced by the original-developer + GPLv3
  notice (required by the licence's §7 attribution term — keep it).
- Home: the "Support" donation chip next to the shield shows "MMA".
- Changelog screen: a single MMA 1.0.0 entry (the full MLM history is `CHANGELOG.md`).
- `gradle.properties`: Windows-only `java.home` paths removed; a commented SOCKS proxy block
  for building from a filtered network.
- `README.md` rewritten; the original is `docs/ORIGINAL_README.md`.

## Added in MMA 1.1 (engines)

All four were checked against the real network / Xray 26.11 in the build sandbox (see
"Verification" below). Nothing Android-side has been compiled yet.

### Argo (rebuilt from MLM VPN 1.2.49)
The 1.2.49 APK had an Argo engine that was never published in the source. MMA rewrites it in
Kotlin from the decompiled app (with the original author's permission):
`engines/argo/` -- `ArgoProtocol` (handshake: HKDF + RSA-OAEP sealed request, AES-GCM answer;
signed `snowcfg` list; bridge blocks; falcon origin list), `ArgoNet` (auth over okhttp with
clock-skew retry, clean-IP pin), `ArgoPool` (public servers, bridges, falcons, Telegram/URL
sources, test, ranking, Cloudflare clean-IP scan), `ArgoEngine` (connect through Xray as
VMess-ws/grpc-TLS, re-auth once if the session drops). UI: `ui/argo/ArgoScreen.kt`.

### Direct connection (rebuilt, on Xray instead of the native "Shroudly" library)
No server: traffic goes straight to the sites and only the TLS ClientHello is split
(Xray `finalmask` `fragment`). Five techniques; «Auto» tries them in order, checks 4 blocked
sites, and remembers the winner **per network**. DoH through the fragmenting path, block-page
range 10.10.34.0/24 black-holed, QUIC refused. `engines/direct/`, `ui/direct/`.

### DNS tunnel (new)
Xray `xdns` over mKCP with VMess inside; the user's own server and domain. Own link format
`mmadns://`, tries the operator's resolvers first, generates the server config.
`engines/dnstunnel/`, `ui/dnstunnel/`, guide in **docs/DNS_TUNNEL.md**.

### Hysteria2 (stronger)
`hy2://` / `hysteria2://` links fully parsed (`utils/Hy2.kt`): port hopping (`mport`, multi-port
authority, `hop-interval`), Salamander obfs, `pinSHA256`, up/down Mbps (Brutal), raw `fm`
finalmask; emitted as Xray 26 `hysteria` v2 outbounds in XrayJsonGenerator and FLUX.
`insecure=1` is dropped (the core refuses it) -- use `pinSHA256`. Tests: `Hy2Test`.

### Smart connect with per-network memory (new)
`data/NetMemory.kt`: every successful connection is remembered for the network it happened on
(Wi-Fi by its gateway, mobile data by operator MCC-MNC, labelled MCI/Irancell/RighTel...; only
a hash is stored, max 24 networks). `LastEngine.readSmart` prefers what worked on the current
network, so the Quick Settings tile, the home widget and the «اتصال هوشمند» tile reconnect the
right method when you move between home Wi-Fi and mobile data. UI: `ui/smart/`.

### Mami -- deferred
1.2.49's «Mami» talks to YamYam's private backend (signed + encrypted catalogue, a domain hidden
in a dead-drop document). It depends entirely on servers that are not ours, so it was **not**
ported. The decompiled sources are kept outside the repo for reference.

### Home
Four new tiles (Argo, Direct, DNS tunnel, Smart connect) in the Connect category, search
aliases, active-engine lamps, strings in fa/en/ru/zh. Scout lists them as exclusions for now.

### CI: `.github/workflows/build.yml`
Builds libv2ray.aar (pinned AndroidLibXrayLite), the repackaged Psiphon aar, liburnetwork and
lyrebird (Go), tun2proxy (Rust/cargo-ndk), badvpn tun2socks (NDK); takes the rest from the
official 1.2.49 APK; runs unit tests; assembles and uploads the APK (signed with your keystore
secrets, else a test key); attaches it to a release on `v*` tags.

### Verification done in the sandbox (no Android SDK there)
- `ArgoProtocol` + `ArgoNet` compiled with kotlinc 2.1 and run on the JVM: the live snowcfg
  decoded with a valid signature (117 servers), the falcon list decoded (46 origins), a live
  server accepted the handshake, and **a real Xray 26.11 tunnel built from `xrayOutbound`
  carried traffic** (exit in DE).
- DNS tunnel: client + server configs run in Xray 26.11 and carried HTTPS end to end. This
  found that Xray 26 refuses plain VLESS to a public IP, hence VMess.
- Direct: all techniques opened youtube.com through Xray with DoH routed correctly.
- Hysteria2: generated outbounds pass `xray run -test`; `Hy2Test` 5/5.

## Added in MMA 1.4

### The eight wartime proposals
1. **Bale-Meet WebRTC tunnel** (`engines/bale/BaleEngine.kt`, screen, `libbale.so` in CI):
   joins a whitelisted domestic video call through the open-source `whitelist-bypass-iran`
   headless joiner and rides Xray over its local SOCKS5 — the transport that survives a full
   whitelist. See `docs/BALE.md`.
2. **Whitelist-window scanner** (`utils/WhiteWindow.kt`, Lab): TLS-probes `ip + one SNI` pairs
   (the documented `104.19.229.21` only-for-`hcaptcha.com` window) to find the addresses the
   filter still opens.
3. **Domestic-CDN relay for Sarab** — already shipped as Sarab carriers (`kind` from the link
   scheme; setup in `docs/SARAB.md` §4–5); no code change was needed.
4. **Cross-method session watchdog** (`engines/session/SessionWatchdog.kt`): a probe through
   whichever engine is up every 60 s; two misses in a row = failover (replay rebuilds the
   config); started from `MlmApp.onCreate`.
5. **DNS guard** (`utils/DnsGuard.kt`, Lab): asks the same name of the network's own resolver
   and a public one; a difference or the documented blackhole `10.10.34.34` = HIJACK.
6. **Benchmark + prune** (`utils/NodeBench.kt`, Lab): TCP-connect latency per `host:port`,
   ranked, dead and >800 ms pruned.
7. **Quiet mode** (`utils/ShapeMode.kt`, Lab toggle → `DirectEngine.config`): the TLS
   fragmentation pattern rotates per day (pool of verified shapes) instead of one fixed
   fingerprint. Note: the toggle lives in the `mma_direct` prefs file (`ShapeMode.PREFS_FILE`)
   — the Lab writes it, Direct reads it.
8. **Encrypted config backup** — already shipped (`backup/BackupEngine.kt` + `BackupScreen`,
   password-based KDF); reported as existing, not rebuilt.

### Connection guides for every app
The tutorial tile now opens `ui/tutorial/ConnectGuideScreen` — a searchable hub with one
step-by-step connection guide per board app (`ConnectGuides.kt`, ~50 entries, Persian), each
with "when to use", numbered steps and a tip; the general FAQ (`HelpCenterScreen`) is one tap
from its bottom.

### UI redesign (no look copied from the fork)
- Primary accent moved off the iOS blue to MMA mint-teal (`Ios.Blue` = `#00C2A8`/`#00A88F`,
  `PrimaryLight` follows).
- Corner scale retuned (`IosRadius`: 6/14/18/24).
- `MmaUi` restyled: circular back chip + heavy title + mint hairline header, bordered cards,
  pill gradient primary button, status shown as a tinted pill.

### Tests
Five new JVM suites — `DnsGuardTest`, `NodeBenchTest`, `WhiteWindowTest`, `ShapeModeTest`,
`SessionWatchdogTest` — **35/35 green** on the kotlinc bench (the watchdog's first draft had a
`State(failovers)` positional-argument bug the tests caught).

### Kill switch
- One switch, both VPN stacks: the tunnel stack already honoured `settings/kill_switch`
  (the Behaviour toggle under transport advanced); Settings > VPN now carries a **kill switch**
  row of its own plus a shortcut into the system's always-on VPN settings, and
  `NetworkSettings.killSwitch` feeds the same preference to `MyVpnService.stopOrHold`. With it
  on, a failed engine or a dead Xray core keeps the TUN and its routes -- traffic blackholes
  instead of falling back to the clear network; only an explicit disconnect tears it down.
  (QR import and per-app routing were already shipped: the scan in `AddNodeScreen`, the modes
  in `VpnSettingsScreen`.)

### Config hunter (1.4.0)
- New tools screen «Config Hunter»: point it at public Telegram channels/groups, raw pages or
  subscription URLs; it fetches them, extracts every node link (vless/vmess/trojan/ss/hy2) and
  tests each one through IranProfileTester (a real core per config, YouTube as the verdict)
  before a Save button stores the survivors. Dead sources are listed per line; private
  channels are reported as unread instead of silently returning nothing.

### Completing the backlog (1.4.0, round 2)
- IPv6 leak switch (VPN settings): one row forces the TUN to carry no v6 address or route,
  so Android blocks the family for every app instead of letting it ride the carrier link.
- Lab gains a through-path speed test: pulls a 25 MB payload from Cloudflare's speed endpoint
  over the path the connection already takes (inside the tunnel when the VPN is up).
- Fixed-IP finder keeps the last picked IP (`fixed_ip_prefs`) and shows it as a one-tap
  copy row at the top of the country list; `docs/INCOMPLETE.md` tracks what is still open.

### Round 3: GST latency history + scheduled connect (1.4.0)
- GST relays record every probe's wall-clock on the relay itself (survives restarts), each
  panel row shows `· Xms`, a «Fastest first» row sorts the list by it, and the engine sends
  the fastest measured relay ahead of the rest (stable: unmeasured keep their place).
- Scheduled connect: a daily alarm at a chosen clock time (exact; inexact fallback when the
  permission is denied) runs the same Quick connect the widget tile runs. It re-arms after
  every fire, on boot and after an update; an already-up tunnel is left alone; if Android
  refuses the background service start, a notification carries the same toggle instead.

### Round 4: the rest of the backlog (1.4.0)
- Import from other apps: a VIEW intent-filter on the launcher activity for
  vless/vmess/trojan/ss/hy2/hysteria2 share-links (v2rayNG, NekoBox, browsers); the link is
  saved as a node under «از برنامهٔ دیگر» and the nodes list opens on it.
- Subconverter: an optional base URL (subscriptions section); with it set, every subscription
  update is fetched as `<base>?target=v2ray&url=<encoded>` — the standard converter API.
- Ad blocking (VPN settings): an opt-in bundled list of ad/tracker/malware names becomes
  `domain:` dns.hosts entries in the configs this app builds, answering 0.0.0.0 locally —
  no filtering server needs to be reachable, and nothing leaves the phone.
- Scheduled connect gains an independent on-charger trigger (ACTION_POWER_CONNECTED).
- Lab keeps a connection-quality history: every benchmark run appends avg/best/count and the
  card draws a 30-bar sparkline of the last runs.
- Launcher icon replaced with original art across all densities.
- Cloud backup row corrected in docs/INCOMPLETE.md: Settings › Backup & restore already
  writes an encrypted file through the system picker (Drive included) or the share sheet.

### Round 21 — فاز ۷: موتور sing-box (پیشنهاد اول کاربر)

- **`SingBoxEngine`** (کلاس جدید): کانفیگ JSON خود کاربر را می‌گیرد — کانفیگ کامل، آرایهٔ outbounds، یا یک outbound تنها — و همان را عیناً اجرا می‌کند؛ موتور فقط ورودی SOCKS محلی (پورت آزاد 127.0.0.1) را تزریق می‌کند، به outbounds/route دست نمی‌زند، و اگر route نداشت final را به اولین outbound می‌برد. الگوی exec مثل بقیه: `LocalEngines.command` + `ProcessBuilder` + `sing-box run -c <file>`، زهکشی خروجی، انتظار پورت، `MmaXray.wrap("MMA · Sing-box")` → launch/probe، تماشای پروسه، حذف فایل (حاوی کلیدها) موقع قطع. `socksPortNow` برای زنجیرهٔ چندلایه.
- **`SingBoxScreen`**: یک کادر مونواسپیس برای چسباندن کانفیگ + چسباندن/پاک‌کردن + اتصال؛ راهنمای `guideId="singbox"`؛ بدون فرم پرکردن پروتکل — خودِ کانفیگ رابط کاربری است.
- **ثبت‌ها:** HomeDestinations (تایل + آیکن اختصاصی مکعبی `ic_app_singbox` + دو فهرست دسته‌بندی)، AppScreen (بلوک میزبان تب)، ChainEngine (لایهٔ بیرونی)، ConnectGuides (راهنما +۱)، ItemKit (`singbox_prefs` در امنِ بکاپ)، strings ×4 (`mma_singbox_title`).
- **CI:** `SINGBOX_REF: v1.14.4` + مرحلهٔ `libsingbox.so` (clone SagerNet/sing-box، `go build ./cmd/sing-box` با Go 1.26 — **قبل** از مرحلهٔ Go 1.20 هیستریا ۱ که باید آخر بماند) + سطر header.
- **اسناد:** BINARIES سطر libsingbox؛ FEATURES (کارت تونل + جدول فنی + شمارنده‌ها ۴۱/۶۲/۵۷/۱۹/۵۰) + اصلاح سطر کهنهٔ «TUIC ✗» (فقط NaiveProxy ماند)؛ INCOMPLETE (یادداشت JSON-paste بدون پارسر لینک)؛ این راوند.
- **دامنهٔ آگاهانه:** پارسر لینک `sing-box://` و اشتراک URL هنوز نیست (فقط چسباندن JSON)؛ NaiveProxy همچنان عمداً رد است.

### Round 20 — خودکار: اطلاعیهٔ آپدیت + حفظ داده‌ها (فاز ۶)

- `UpdateNotifier` (کلاس جدید): هر بار بررسی نسخه (باز شدن برنامه، وصل شدن تونل، صفحهٔ آپدیت) نسخهٔ جدید پیدا کرد → **یک اطلاعیه در سینی اعلان‌ها** — نه دیالوگ وسط کار (دیالوگِ قبلی عمداً حذف شده بود؛ اطلاعیه اعلام می‌کند بدون اینکه وسط کار وسط بیفتد). ضربه روی اطلاعیه برنامه را باز می‌کند؛ نصب همچنان دستی در تنظیمات › به‌روزرسانی (همان تصمیم قبلی: نصب خودکار نداریم).
- کانال اعلان `mma_updates` (سازندهٔ Notification.Builder خام — NotificationCompat در این پروژه نیست و برای API26+ لازم نیست). Android 13+ فقط وقتی اجازه می‌خواهد که **واقعاً آپدیتی برای اعلام دارد** (یک‌بار، بعد از grant همان اطلاعیه می‌آید). از همان نسخه دوباره اطلاعیه تکرار نمی‌شود (برچسب نسخه).
- **حفظ داده‌ها («خیلی مهمه»):** (۱) `versionCode` کامنت‌دار شد — بالا بردن در هر انتشار + applicationId و کلید امضا ثابت = نصب روی همان برنامه و همه‌چیز سر جایش؛ (۲) یادداشت صریح در صفحهٔ آپدیت: نصب روی همان برنامه داده‌ها را نگه می‌دارد، امضای فرق‌دار را خود سیستم رد می‌کند — **هرگز حذف و نصب تازه نکنید**؛ (۳) فایل‌های SecurePrefs (۱۷ فایل رمزنگاری‌شده) از پشتیبان خودکار اندروید مستثنی شدند — کلید Keystore با حذف برنامه از بین می‌رود و نسخهٔ بازگشت‌خورده فقط زبالهٔ ناخوانا می‌ساخت؛ مسیر رسمی بازیابی = بکاپ داخلی خود برنامه (ItemKit همان‌ها را با مقدار واقعی خروجی می‌دهد)؛ (۴) `isNewer` جلوی downgrade را می‌گرفت — سر جایش.
- پشتیبان خودکار (`backup_rules.xml` + `data_extraction_rules.xml`): ۱۷ استثنا + دلیل.
- مسیر اعلان: `MlmApp` → `UpdateNotifier.attach` (فقط پروسهٔ اصلی) + درخواست اجازه از `AppScreen` موقع Available.

### Round 19: split tunnelling unified — one policy, one store (1.4.0)
- New `core/tunnel/SplitTunnel.applyAppLayer(ctx, builder, selfInside)` — THE app-layer
  policy (mode → allowed/disallowed calls, Smart Iran in the same spot, the empty/uninstalled
  INCLUDE-list fallback everywhere). One store already existed (`vpn_routing_prefs` via
  `SplitTunnelSettings`); this removes the four hand-rolled copies of the *decision*.
- Wired: **MyVpnService** (raw `vpn_routing_prefs` read + inline logic replaced;
  `selfInside=false` — the core's sockets stay out of their own tun), **OpenVpnService**
  (`selfInside=true`, gains the fallback guard: an INCLUDE list with nothing installed no
  longer tunnels every app including Iranian ones), **IPTerminal** (same, keeps its layer-2
  `excludeIranRoutes` call). `TunnelVpnService` keeps its own copy — it carries ConnectionLog
  lines and path-specific self rules that need device testing to move; it already shares the
  store and the same policy shape (documented, not dead).

### Round 18: «آی‌پی من چیست؟» button (1.4.0)
- `utils/IpEcho` — asks an echo service (ipify, icanhazip fallback) for the exit IP **through
  the live tunnel's own mixed inbound** (`LocalPort.get`, every MmaXray session): the answer
  belongs to the layer traffic actually left through; never a direct-path answer, so a down
  tunnel shows an error instead of a lie.
- Shared `MmaExitIpRow` in MmaUi (button + green exit-IP readout), wired into ChainScreen
  while connected — the screen where «which layer is my exit?» is the question. Reusable on
  any other MmaScreen page on request.

### Round 17: the guide button, completed (1.4.0)
- `MmaScreen` gained `guideId`: a MenuBook button in the header opens that method's guide as
  a full-screen overlay — the SAME body the hub renders, extracted into
  `tutorial/GuideDetailBody` (LazyListScope) so the two surfaces cannot drift apart.
- Wired into all 18 MmaScreen-based protocol/tool screens (anytls, argo, bale, brook, chain,
  direct, dnstunnel, hunter, hysteria1, hysteria2, juicity, lab, mieru, sarab, shadowtls,
  smart, ssh, tuic); the guide hub itself is the one MmaScreen call left without `guideId`
  on purpose (it IS the guides screen). Screens on other scaffolds keep their hub entry.

### Round 16: Hysteria 2 protocol (1.4.0)
- **`libhysteria2.so` + `Hysteria2Engine` + `Hysteria2Screen`** — the modern QUIC protocol
  (HyNetworks/hysteria): engine writes the client JSON (`server`, `auth`, optional
  `tls{sni,insecure}`, optional `obfs{salamander}`, `socks5.listen`) and runs
  `hysteria client -c …`; config file (carries secrets) is deleted on disconnect. Prefs in
  `SecurePrefs`. Full loop: tile + icon (indigo signal arcs) + AppScreen + strings ×4 +
  guide + chain outer layer (`socksPortNow`) + `hysteria2_prefs` added to `SECURE_FILES`.
- CI: `HYSTERIA2_REF`, its own Go **1.26** toolchain step (repo go.work pins 1.26), built
  from `./app`; hysteria1 keeps its Go 1.20 step as the last one. apk job picks the .so up
  through the existing `art/go-*` copy.
- Fixes the wrong claim in Hysteria 1's note («hy2 goes through Xray» — it never did); hy2
  now has a real engine. freeconfig/hunter `hy2://` parsing finally has a backend.
- Docs: BINARIES row, FEATURES card + counts (40 methods, 49 imageRes/57 tiles/18 icons),
  INCOMPLETE §3 (nine binaries).

### Round 15: security + correctness first (1.4.0)
- **Secrets encrypted at rest** — new `utils/SecurePrefs.kt`: AES-256-GCM under an
  AndroidKeyStore key, transparent SharedPreferences decorator (`enc1:` values), one-time
  idempotent migration, plaintext fallback with a log if Keystore is unavailable. Wired into
  the 8 binary-engine prefs (server/uuid/password), `cloud_accounts_prefs` (panel tokens),
  `vpn_nodes_prefs` (node URIs), `subscription_manager_prefs`, all 5 panel prefs, and GST
  (relays/auth keys moved out of the *default* prefs — 28 other files read those, so only
  GST's keys moved, into `gst_secure`).
- **Backup compatibility**: `backup/ItemKit.prefsOf` routes `SECURE_FILES` through the vault,
  so exports carry real values (a Keystore key cannot cross devices) and imports re-encrypt
  locally; GST backup slices repointed from `@default` to `gst_secure`; a restored legacy
  value wins over an existing secure copy.
- **Correctness tests**: `ChainGraftTest` — the chain wiring (tags, proxySettings, hop
  address/port, engine 127.0.0.1 hop) is now asserted by 6 JVM fixtures via the extracted
  pure `ChainEngine.graftChain`; `SecurePrefsCodecTest` — roundtrip, at-rest ciphertext,
  idempotent migration, string-set/int passthrough, Base64url codec (8 cases).
- Known remaining plaintext candidates (not yet migrated): `warp_prefs`, `proton_vpn`,
  `windscribe_amz`, `warp_id_relay` — next candidates if this layer proves out.

### Round 14: guide coverage audit — every method has a tutorial (1.4.0)
- Audit found 9 board tiles with no entry in the in-app guide hub (`ConnectGuides`): all the
  round 6–13 protocols (tuic, hysteria1, brook, mieru, juicity, shadowtls, anytls, ssh, chain).
  Added 9 full guides (whenTo + field-by-field steps + tip) — coverage is now 56/56 tiles plus
  the non-tile program screens (panels, profiles, settings): 61 guides total.
- FEATURES.html: the «آموزش‌ها» card described BUILD_GUIDE.html wrongly (that file is the
  build/release guide) — corrected to describe the in-app hub + docs/BUILDING.html.

### Round 13: multi-layer chains — engine outer layer (1.4.0)
- Chain builder gained an OUTER layer that can be a RUNNING local engine: `socksPortNow()`
  added to brook/hysteria1/tuic/mieru/juicity/anytls/shadowtls/ssh/bale; the screen polls the
  live ports every 2 s and offers only connected engines — so «node through TUIC/Brook/…» is
  now one tap (two VPNs stacked; the engine process survives the session switch). Fixed hop
  (user ip:port) remains the other outer choice.

### Round 11: protocols — Juicity first (1.4.0)
- **Juicity** (juicity/juicity, Go): `libjuicity.so` built in the go-cores step (Go 1.24 zone,
  before the 1.20 hysteria switch); engine writes `{listen, server, uuid, password, sni,
  allow_insecure, congestion_control: bbr}` and runs `juicity-client run -c`; screen with an
  allow-self-signed switch (default on — community servers are usually self-signed); tile Red +
  `ic_app_juicity`, registration x4, strings x4.
- **ShadowTLS** (ihciah/shadow-tls, Rust): `libshadowtls.so` via a new cargo-ndk job (16 KB
  pages, artifact added to the apk loop); engine runs `shadow-tls [--v3] client` with
  `MONOIO_FORCE_LEGACY_DRIVER=1` (epoll — io_uring is unusable in the app sandbox) and points
  Xray's shadowsocks outbound at the local relay, so the data layer is plain SS behind a real
  TLS handshake. Screen collects both layers (server/SNI/ST-password + method/SS-password,
  v3 switch on by default); tile Green + `ic_app_shadowtls`, registration x4, strings x4.
- **AnyTLS** (anytls-go reference client, Go): `libanytls.so` in the Go step; engine builds the
  single-node `anytls://` URI (percent-encoded password, optional SNI, `cert-sha256` pin from
  the server's export URI, `insecure=1` as the explicit emergency switch) and runs
  `anytls-client -l … -s URI`; tile Purple + `ic_app_anytls`, registration x4, strings x4.
- **SSH** — Xray has no SSH outbound (XTLS/Xray-core#5682 closed as not planned), so the
  tunnel is our own: `third_party/mma-ssh` (Go, x/crypto/ssh) builds to `libssh.so` in CI —
  one SSH session + local SOCKS5 (TCP CONNECT, no-auth, loopback) + Xray proxy outbound.
  Password or pasted private key; TOFU host-key pinning in `ssh_hosts` (mismatch aborts).
  Tile Yellow + `ic_app_ssh`, registration x4, strings x4.
- **docs/BUILDING.html** — full step-by-step build guide in Persian: GitHub Actions path
  (zero software) and local path (Android Studio / CLI Linux / Windows), required aars vs
  optional engine binaries, troubleshooting table.
- BINARIES.md: rows for libjuicity.so / libshadowtls.so / libanytls.so added.

### Round 10: chain builder + fixed-IP auto-read (1.4.0)
- **Generic chain builder** (`engines/chain/ChainEngine.kt` + `ui/chain/ChainScreen.kt`, tile
  «زنجیره»/Teal + `ic_app_chain`): inner node → optional second node → optional fixed SOCKS hop
  (the user's own server ip:port). The inner config comes from `XrayJsonGenerator.generateConfig`
  (same pinning/stream settings as a solo connect); chaining is Xray `proxySettings`, so the LAST
  layer is the exit the world sees. Layers that receive `proxySettings` must be vless/vmess/
  trojan/ss (enforced with a clear message); registration ×4 + strings ×4.
- **Fixed-IP auto-read** (INCOMPLETE §1 finished): Nahan/Edg/MLM settings fields (edit + add
  dialog) now START from `fixed_ip_prefs/last` when empty — still fully editable, never forced;
  the one-tap suggestion row stays for cleared fields.
- **Dead strings removed**: `emergency_in_development`, `emergency_available_soon` (0 refs) in
  all four locales — counts 5617/5617/5615/5615 after adding `mma_chain_title`.
- FLUX mux numbers and MAE session-4 remain device-side: checklist added to INCOMPLETE §5.

### Round 8: TUIC + Mieru protocols (1.4.0)
- New `engines/tuic/` + `ui/tuic/`: TUIC v5 reference client (Rust) — the engine writes the
  `relay`+`local` JSON config itself and runs `tuic-client -c …`, default congestion control
  BBR. CI job `tuic` builds it with cargo-ndk from the `tuic-client-1.0.0` tag (master is
  spec-only) under the `libtuic.so` exec name; the apk job now picks up `art/tuic`.
- New `engines/mieru/` + `ui/mieru/`: Mieru (non-TLS, XChaCha20-Poly1305) — the engine writes
  a full client profile, installs it with `mieru replace config` (HOME/XDG_CONFIG_HOME
  pointed at filesDir so mieru's store stays inside app storage), then spawns `mieru run` in
  the foreground on the standard process-watch path. CI builds `libmieru.so` from
  `./cmd/mieru` before the Go-1.20 hysteria step.
- Board: «تونل TUIC» (NetworkCheck/Indigo) and «تونل میرو» (Key/Orange) tiles, CONNECT
  category, ActiveEngines lamps, AppScreen tabs; mma_tuic_title + mma_mieru_title x4.
- docs/BINARIES.md two rows; docs/INCOMPLETE.md §3 down to AnyTLS/SSH/NaiveProxy/ShadowTLS/
  Juicity.

### Round 7: Hysteria 1 protocol (1.4.0)
- New `engines/hysteria1/Hysteria1Engine.kt` + `ui/hysteria1/Hysteria1Screen.kt`: the v1
  client has no server/password CLI, so the engine writes the JSON config itself (server,
  `auth_str`, local SOCKS5 listen, optional `obfs`, `quit_on_disconnect`) into filesDir and
  runs `hysteria client --config … --no-check`. Then the same Bale/Brook path: local SOCKS5
  -> Xray proxy outbound -> launch/probe -> process watch.
- CI builds `libhysteria1.so` from apernet/hysteria tag v1.3.5 (`./app/cmd/`, `-tags=gpl`)
  on a dedicated Go 1.20 step — quic-go v0.34 (qtls) caps Go at 1.20, so this is the last
  Go step in go-cores. Board: «تونل هیستریا ۱» tile (Speed icon, Pink), CONNECT category,
  ActiveEngines lamp, AppScreen tab. mma_hysteria1_title x4.
- docs/BINARIES.md row; docs/INCOMPLETE.md §3 Hysteria1 removed from the missing list.

### Round 6: Brook protocol — the first new binary protocol (1.4.0)
- New `engines/brook/BrookEngine.kt` + `ui/brook/BrookScreen.kt` on the exact Bale path: spawn
  the Go binary as a local SOCKS5 client, point Xray's proxy outbound at it, probe, watch it.
  Three ways in — TCP fields (`brook client --server --password`), WSS fields (`wssclient
  --wssserver wss://host:port[/path]`), or a pasted `brook://` link for any kind incl. QUIC
  (`quicclient --link`). Settings persist in `brook_prefs`.
- CI builds `libbrook.so` (txthinking/brook, `./cli/brook`, GOOS=android) beside the other Go
  cores; when the binary is absent only this screen is disabled (LocalEngines sentence).
- Board: «تونل بروک» tile (Cable icon), CONNECT category, ActiveEngines lamp, AppScreen tab.
- docs/BINARIES.md row added; docs/INCOMPLETE.md §3 Brook removed from the missing list.

### Round 5: fixed-IP suggestions + audit corrections (1.4.0)
- The Nahan, Edg and MLM proxy-IP fields offer a one-tap «Use the picked fixed IP» suggestion
  when they are empty and the Fixed-IP finder has a saved pick — explicit tap only, never
  auto-filled (the panel fields and the CF picker are different kinds of address).
- docs/INCOMPLETE.md corrections: the LAN hotspot flow (state card + one-tap local hotspot +
  doctor), the Sub Link tile, and the CloudTab-hosted panels (gozargah/netra/nova/arena/spider/
  Edg/Nahan/MLM) are all built — the earlier "missing" rows came from grepping home-tile ids
  only. rstaspoof ships as the Emergency-3 (SNI) screen.

## Added in MMA 1.3

### DNS tunnel, completed
- Before connecting, every candidate resolver is measured with one real DNS query: an NS query
  for the tunnel zone (does the delegation path the tunnel will use answer, and cleanly?) with a
  fallback A query for reachability. A resolver that rewrites the answer into other records
  (a hijack, e.g. 10.10.34.34) sorts last; dead resolvers last of all.
- Ranking: clean delegation, then reachable, by round trip. Up to 4 are then tried as before
  (40 s launch + 25 s probe each).
- Watchdog: a probe through the tunnel every 45 s while connected; two misses in a row move the
  session to the next resolver by itself (shown as "failovers" in the status).
- Per-network memory: the resolver that won on each network (NetMemory key -- the router, or the
  operator) is tried first the next time.
- `State.Connected` now carries `rttMs` and `failovers`; the screen shows both.
- Tests: `DnsTunnelTest` 17/17 on the JVM -- link format round-trips, resolver address parsing,
  candidate order, probe packet bytes, response classification (clean / hijack / NXDOMAIN /
  REFUSED / strangers) and the probe itself against a fake resolver on loopback.

### WARP registration fingerprint fixed
- `WarpAccountManager` sent a fixed `tos` date in EVERY registration request -- one of the
  patterns Cloudflare's abuse checks can cluster accounts by. It now sends the real timestamp of
  the moment, the way the official client and wgcf do. Why accounts get suspended, and the
  checklist to keep that from happening: `docs/CLOUDFLARE.md`.

### Research docs
- `docs/WHITELIST_BYPASS.md`: how "whitelisted domestic IPs" were actually built or bought during
  the shutdown, every documented trick and bug (whitelisted SNI per CIDR, low-TTL/badseq SNI
  spoof, hosts mapping to a whitelisted IP, the Bale-Meet WebRTC tunnel), and which of them MMA
  can actually use.
- `docs/CLOUDFLARE.md`: an engineering review of MMA's two Cloudflare flows (WARP registration,
  Worker reverse proxies), the evidence for why accounts are suspended, the risk checklist and an
  appeal template.
- `docs/DNS_TUNNEL.md`: the new client behaviour (English and Persian).

### Verification done in the sandbox
- `DnsTunnelTest` 17/17 on the JVM (kotlinc bench, with API stubs standing in for the Android
  classes; the stubs mirror the real signatures of `MmaXray`, `LastEngine` and `NetMemory`).
- Bracket balance on every changed Kotlin file. Not compiled with the Android SDK here -- CI
  (`build.yml`) does that.

## Added in MMA 1.2

### Sarab -- MMA's own long-lasting connection (new)
Not a new cipher: a layer above hardened carriers. One `sarab://` profile holds many carriers
(domestic relay on a whitelisted IP, VLESS+XHTTP+Reality, VLESS+Vision+Reality, CDN XHTTP, xdns
DNS tunnel). The client races them on the current network, remembers the winner per network
(NetMemory key), fails over by itself when the live one stops carrying data (watchdog, 45 s), and
updates the profile from mirrors -- **ECDSA P-256 signed, key pinned on first import**, so a mirror
can be anywhere (even a domestic host over plain HTTP) without being able to redirect anyone.
Unsigned local profiles can be built in the app from the user's own configs.
- Code: `engines/sarab/SarabProfile.kt` (format, verify, pin rule), `engines/sarab/SarabEngine.kt`,
  `ui/sarab/SarabScreen.kt`; tile, search aliases, widget, Scout adapter, smart-connect replay.
- Server side: `tools/sarab/sarab-server.sh` (roles `exit` and `relay` forward/chain) and
  `tools/sarab/sarab-sign.sh` (openssl only). Design and honest limits: `docs/SARAB.md`.

### Widgets and Scout for the MMA engines
- Home-screen widgets for Argo, Direct, DNS tunnel, Sarab and Smart connect (provider classes,
  manifest receivers, `res/xml/widget_method_*.xml`, readiness/connect in `WidgetConnect`, live
  state in `WidgetLive`; the smart widget owns the session it started while its request is open).
- Scout adapters (`engines/scout/adapters/MmaAdapters.kt`): Argo (pool + Argo handshake), Direct
  (each technique with its own rules, `keepRouting`), DNS tunnel (operator DNS, then public), Sarab
  (carrier race, DNS fallback). Smart connect stays excluded (it only replays one of these).
- Tile artwork: `ic_app_argo/direct/dnstunnel/smart/sarab.xml`.

### Docs and build
- `docs/BUILD_GUIDE.html`: the complete build guide in one responsive page (Persian, RTL).
- `docs/WARTIME_METHODS_RESEARCH.md`: what was sold during the war / "national internet" and how it worked.
- Unix `gradlew` added (only `gradlew.bat` was there). `MLM_APK_URL` in CI can be overridden by a
  repository variable in case upstream removes the 1.2.49 APK.

### Verification done in the sandbox
- `SarabProfileTest` 5/5 on the JVM with fixtures signed by `sarab-sign.sh` (openssl): valid
  signature accepted, tampered body rejected, a different key with a higher version rejected,
  unsigned never auto-updates, local profiles round-trip.
- `sarab-server.sh exit/relay --dry-run`: every generated config passes `xray run -test`
  (Xray 26.11). Exit + forward relay run locally: Reality-XHTTP, Vision through the relay and the
  CDN XHTTP inbound each returned 204 through the tunnel.
- Bracket/paren balance on every changed Kotlin file. Not compiled with the Android SDK here --
  CI (`build.yml`) does that.

## Still sends data to the original developer's servers (not changed yet)
Crash reports (`crash/`), the Quick-Connect pool (`quick/MlmPoolClient.kt`) and Game Booster
crowd stats (`engines/game/booster/crowd/`). In the published source their addresses are
placeholders (`*.redacted.invalid`, `203.0.113.x`), so in an MMA build they simply fail.

## Not done / needs a machine with the Android SDK
Nothing here has been compiled (the workspace has no Android SDK). Expect to fix a handful of
compile errors (unused imports are only warnings). Build: `gradlew assembleRelease` after
adding the files listed in BINARIES.md.

---

## Round 22 — «هات‌اسپات با VPN» audit: four real bugs in the local-network share

A full audit of the hotspot-with-VPN path (LanHotspot / LanShare / LanRelay / LanSetupServer /
LanNotification / LanTileService / LanScreen + MyVpnService / XrayJsonGenerator integration).
Verified working before touching anything: PAC + `isPlainHostName` → DIRECT fallback; permission
asked at tap (not boot); blocked-clients rule is the first rule and is source-based; Xray
`allowLan` binds the mixed inbound on `0.0.0.0` (LAN sharing works even without the relay);
allowLan carries across the legacy `lan_sharing` key. Four defects, all fixed:

**1. The LAN was routed into the tunnel (every engine, every config the app generates).**
`SmartIranRoute.routeAllV4` routes `0.0.0.0/0` and XrayJsonGenerator had no private→direct rule,
so `192.168.0.0/16` — the hotspot subnet, the router, a printer, the relay's own upstream —
matched the tunnel and was shipped to the remote server, which is not on that network and can
never reach it. The share itself survived (the app's sockets are outside its own VPN), but the
phone lost its LAN the moment a tunnel came up: the classic «VPN وصل کردم، اینترنت هات‌اسپات
پرید» complaint. Fixes: (a) `SmartIranRoute` now always holes `10.0.0.0/8`, `192.168.0.0/16`,
`169.254.0.0/16` (v6: `fc00::/7`, `fe80::/10`) out of the routes — `excludeRoute` on API 33+,
merged into the legacy complement on older Android (before this, the legacy path routed the LAN
into the tunnel unconditionally, and the Smart-Iran-OFF path routed everything); (b) a literal-CIDR
`outboundTag=direct` rule at the top of Xray's routing, which covers every Android version, proxy
mode, and configs fitted elsewhere — with `172.16.0.0/12` deliberately conditional on
`warpHybrid == null`, because that range is the Zero Trust identity's home (same reason as
`applyLanAccess`). `172.16/12` stays out of the route-level holes for the same WARP-CGNAT reason;
raw imported panel configs keep their own routing (the Google/QUIC fit does not touch routes —
by design, documented). Known gaps, documented not patched: `TunnelVpnService.applyLanAccess` is
still API-33+ only and called on one establish path, and legacy Android keeps IPv6 `::/0`
untouched (the in-config rule covers v6 for generated Xray configs).

**2. The setup page never showed the password it was asking clients to use.**
The mixed inbound authenticates from Xray's `accounts` list, but the setup page handed out the
PAC URL with no credentials — a client with the right URL got a silent authentication failure
that reads as «این قابلیت خراب است». `LanStatus` now carries `authUser`/`authPassword` (populated
only while sharing is on) and the page shows both, with the username finally defined once as
`NetworkSettings.LAN_PROXY_USER` instead of being hardcoded `"mlm"` in the generator. New string
`lanweb_auth_note` ×4 locales; reuses the existing `username` and `lan_sec_password`.

**3. The HTTP relay corrupted non-ASCII request headers.**
`readHead` consumes the header byte-per-char, then `httpFrontEnd` re-encoded the rebuilt head as
UTF-8 — expanding every byte above 0x7F and corrupting any non-ASCII header (cookies and tokens
routinely are not plain ASCII). Now ISO-8859-1: a byte-for-byte round trip.

**4. The share only came alive if you had opened the Local Network screen once.**
The relay, setup server and shade notification were started exclusively by that screen's poll —
so switching sharing on from Settings or the Quick Settings tile (or simply connecting a tunnel
with the default on) published a proxy port with no setup page behind it and no address in the
shade. New `lan/LanSync.kt` daemon (the screen's own three syncs on a 10 s clock, idempotent by
construction) is started from `NetworkSettings.setAllowLan` — the one funnel every switch sits on
— and from `MyVpnService.onStartCommand` when sharing is wanted; `setAllowLan(false)` now also
tears the setup server and notification down immediately (the tile's manual teardown stays, now
redundant-safe). The notification's STOP action already called `setAllowLan(false)` and becomes
a superset of itself.

**Scope note:** no changes to `TunnelVpnService`'s ten establish sites (per-path `addresses`
context differs and `lan_bypass` defaults off — the route-level fix above now covers the LAN on
those paths too, at the route table where it belongs); no route-level change in `MyVpnService`
beyond what `SmartIranRoute` provides; Xray's `DnsBoost`/`GameDnsOnly` were checked and are
DNS-only (LAN-safe); `generateMultiConfig` has no callers and was left alone.

**Files (14):** `SmartIranRoute.kt` (lanHolesV4 + routeAllV4/6), `XrayJsonGenerator.kt` (direct
rule + `LAN_PROXY_USER`), `NetworkSettings.kt` (const + setAllowLan funnel), `LanShare.kt`
(auth fields), `LanSetupServer.kt` (page), `LanRelay.kt` (ISO-8859-1), `LanSync.kt` (new),
`MyVpnService.kt` (ensure on connect), strings ×4 (`lanweb_auth_note`), FEATURES.html, this file.

**Still open (honest):** never compiled here (Android Gradle cannot run in this sandbox); the
share's end-to-end was reviewed statically only. Minor leftovers: `LanNotification.shownFor` is
keyed on endpoint alone, so changing the password while a notification is posted does not re-show
it; the setup page does not detect an upstream WARP-CGNAT case for `172.16/12` beyond what
`applyLanAccess` already gates.

## Round 23 — first real CI build (GitHub Actions, repo mahdima7999/mma)

The 29-commit repo was pushed to GitHub and `build.yml` ran for the first time. It failed on six
jobs; every failure was diagnosed from the run's own logs (run 45871286241), fixed locally, and
re-verified where the sandbox allows.

**What broke and why:**

1. `test` + `apk` — `:app:mergeResources` rejected `values/strings.xml`. Two strings carried
   unescaped apostrophes (`vpn_kill_switch_footer`: `system's`; `lanweb_auth_note`: `device's`,
   twice). aapt2 compiles the whole tree here now (`aapt2 compile --dir app/src/main/res`, 158
   outputs, clean) — the error text Gradle shows ("Invalid unicode escape sequence") is the
   link-stage rephrase of aapt2's real "unescaped apostrophe in string", with shifted line
   numbers; the runner-side error is reproducible locally with build-tools 34 aapt2.
   `vpn_kill_switch_footer`'s straight quotes around the setting name are now `\"` escapes, so
   they survive aapt2's quote-stripping and render as quotes.
2. `go-cores` — `liburnetwork.so` failed on module resolution: `go.mod` replaces the five URnetwork
   modules with sibling folders (`../sdk`, `../connect`, `../glog`, `../goidenticons`,
   `../gvisor`) and none were present on the runner. The workflow now clones each repo at the
   commit pinned in `third_party/urnetwork-core/README.md` (shallow fetch of the exact SHA) into
   `third_party/<name>` before building. The step is also gated to `matrix.goarch == 'arm64'`
   per that README ("arm64 only"), so the armeabi-v7a leg no longer attempts it; setup-go goes
   1.24 → 1.26 to match `go.mod` (`go 1.26.5`).
3. `shadowtls` — the shadow-tls repo pins `nightly` via its own `rust-toolchain.toml`; after
   `cd /tmp/shadow-tls`, cargo silently switched toolchains and the Android std targets were only
   on `stable` → E0463 "can't find crate for core". `rustup target add` now runs inside the repo
   (it resolves the override), installing the std for the pinned nightly.
4. `tuic`/`shadowtls` — cargo-ndk 4.1.2 builds a bin crate fine but then refuses to copy bin
   artifacts ("No usable artifacts produced by cargo; did you set crate-type to cdylib?"). The
   `cargo ndk` call is now tolerant (`|| true` — a real build failure still surfaces when the
   `cp` misses the binary), followed by an explicit copy of the executables under lib names and
   a `test -s` guard so a missing artifact fails loudly.

`aars`, `tun2proxy`, `tun2socks` (both ABIs) and `official-libs` passed on the first run untouched.

**Files (2):** `app/src/main/res/values/strings.xml` (2 strings escaped), `.github/workflows/build.yml`
(urnetwork siblings + arm64 gate + Go 1.26; shadowtls nightly targets; cargo-ndk v4 bin copy).

**Still open (honest):** the second run's result was not known from this sandbox at writing time;
more first-compile surprises (Kotlin, unit tests, packaging) did surface — see wave 2 below.
FEATURES.html is unchanged: no feature, string text, or user-visible behavior differs — the two
strings now compile and render exactly as authored.

### Round 23, wave 2 — run 2's failures (45874752141): app code meets the compiler for the first time

Run 2 went green on `go-cores` (both ABIs), `tuic`, `aars`, `tun2proxy`, `tun2socks`,
`official-libs` — every CI-side fix of wave 1 held. `shadowtls`, `test` and `apk` still failed;
each diagnosis below comes from that run's own logs.

1. **Windscribe's WSNet classes missing** — `WindscribeApi.kt`/`WindscribeEngine.kt` failed with
   ~50 `Unresolved reference 'WSNet…'`. Cause: `app/libs/wsnet.aar` is documented in
   `third_party/windscribe/README.md` (with its SHA-256) but was never committed — binary AARs
   are not in this repo. The `aars` job now fetches the unmodified binary straight from
   Windscribe's official Android source at the pinned snapshot commit and **verifies the exact
   SHA-256** (`5b0145d5…822f11`, re-checked from this sandbox) before shipping it in the `aars`
   artifact; the `apk` job already copies `art/aars/*.aar` into `app/libs/`.
2. **First-ever Kotlin compile surfaced six latent errors**, all fixed minimally:
   - `HomeDestinations.kt`: four board icons used but never imported
     (`filled.Api`, `filled.Science`, `filled.Search`, `filled.Videocam`).
   - `MmaUi.kt`: a stray duplicate `@Composable` (orphaned from a removed helper) sat above
     `MmaExitIpRow`'s KDoc — "annotation is not repeatable"; `rememberVpnGate()` used
     `remember`/`rememberLauncherForActivityResult` without its own `@Composable` — the orphan
     doc line now belongs to it, properly annotated. `GuideDetailBody` is a `LazyListScope`
     extension, so the fully-qualified call never resolves — imported and called unqualified
     inside `MmaScreen`'s `LazyListScope` content.
   - `SshScreen.kt`: `VisualTransformation` lives in `androidx.compose.ui.text.input`, not
     `material3` — imported and used directly.
   - `FixedIpScreen.kt:167`: `lastPort` is a nullable `String?` state — `isNotEmpty()` →
     `!isNullOrEmpty()`.
   - `LabScreen.kt:65`: `ShapeMode.PREFS_FILE` does not exist — the quiet-mode switch now reads
     `DirectEngine.PREFS_FILE` (new public const mirroring the engine's private `PREFS =
     "mma_direct"`, so switch and engine share one file exactly as the comment always claimed).
3. **shadowtls, second failure** — wave 1's `rustup target add` did install the Android std for
   the repo-pinned nightly, and arm64 built clean. The armeabi-v7a leg then died inside **monoio
   0.2.0**: its `legacy_call` passes a `libc::off_t` (i32 on 32-bit ABIs) to `pread64`/
   `pwrite64`, which take `off64_t` (i64 everywhere) → E0308 on `armeabi-v7a` only. monoio 0.3.x
   rewrote that path, but shadow-tls still pins 0.2.0, so `third_party/monoio-android/` now
   vendors upstream 0.2.0 with exactly two `off_t`→`off64_t` lines changed (plus README); the
   `shadowtls` job appends a `[patch.crates-io]` entry pointing at it. Both ABIs are expected to
   build from identical logic otherwise.

FEATURES.html is again unchanged: no feature, string, or user-visible behavior differs — these
changes only let the app compile as authored and give CI the binary AAR the repo documents.

**Still open (honest):** run 3's result is unknown at writing time; Kotlin may surface further
first-compile errors behind these (the compiler stops reporting after enough failures), and the
`test` job's JVM unit tests have never run against this codebase on CI either. Both will be
handled from run 3's logs.

### Round 23, wave 3 — run 3 (45877162964): shadowtls green, two last compile errors

Run 3 went green on **every core job** — `shadowtls` included, so the vendored monoio patch and
the nightly target fix both held. `test`/`apk` remained, with exactly two Kotlin files left:

1. `VlessXrayInjector.traffic()` called `controller.queryStats(tag, dir)` — that method does not
   exist on `libv2ray.CoreController`. The pinned AAR (v26.11.9) was inspected directly
   (`javap` on its `classes.jar`): the only counter API is
   `queryAllOutboundTrafficStats(): String`, documented upstream as a single line of
   `tag,direction,value;` entries whose counters reset on read. `traffic()` now parses that
   line and sums every entry whose tag matches — same contract as before (down+up since the
   last read), no new dependency.
2. `SarabEngine.connectAsync` kept `profile` as `SarabProfile.Profile?` after the update-fetch
   lambda reassigned it (the smart cast from the `p == null` guard does not survive a captured
   reassignment). The guard is now `?: run { fail; return@launch }` — no smart cast involved —
   and `profile` is declared `SarabProfile.Profile` explicitly.

FEATURES.html: unchanged again — counter plumbing and a null-safety restructure, nothing
user-visible.

**Still open (honest):** run 4's result unknown at writing time; first compile may reveal the
next layer (unit tests have still never run on CI).

### Round 23, wave 4 — run 4 (45878598287): the APK built

`:app:assembleRelease` completed on GitHub's runner: the artifact holds
`mma-1.4.0-arm64-v8a-release.apk` (126 MB), `mma-1.4.0-armeabi-v7a-release.apk` (63 MB) and
`mma-1.4.0-universal-release.apk` (162 MB), attached to the repo's `apk-round23` release.
Signed with the throwaway `mlmTestSign` key (no keystore secrets configured) — installs fine,
never upgrade-over an officially-signed install. All ten jobs' cores are in it, built from
source per the workflow, on top of the official 1.2.49 libs.

The `test` job still failed — in `compileDebugUnitTestKotlin`, not a test assertion:
`SecurePrefsCodecTest.FakeCrypto.enc` called the ByteArray-only `toBase64Url()` on a String;
fixed with an explicit `toByteArray()`. (The first real unit-test run on CI is still pending —
it starts once this compiles.)

FEATURES.html: unchanged — test-code only.

### Round 23, wave 5 — run 5 (45882929715): 9/10 green, APK attached to the release

`apk` green again (same three APKs). `test` now compiles and RUNS the suite for the first time
on CI — 7 real failures, all pre-existing gaps the suite was written to catch:

- `XrayGoogleFixTest` — "its queries are routed before the rule that sends DNS direct": the
  google-fix rule ordering assertion fails; to be checked against the generator (possibly a
  real ordering bug, possibly a stale test expectation).
- `SettingsIndexTest` — six rows of the new Vpn settings screen are missing from the home
  search index: kill_switch, vpn_always_on_guide, vpn_block_ipv6, adblock_title,
  sched_connect_title, sched_connect_time.
- `ScoutCoverageTest` — the eleven newer transport tiles (brook, hysteria1/2, singbox, tuic,
  mieru, chain, juicity, shadowtls, anytls, ssh) have neither a Scout adapter nor an explicit
  exclusion.
- `BackupCoverageTest` — ten prefs files have no backup decision (aether_register,
  fixed_ip_prefs, lab_history, mma_direct, mma_dnstunnel, mma_sarab, net_memory, sched_connect,
  subconverter, update_notifier).
- `UrnetworkUsageTest` — the "free data returns at the next UTC midnight" helper returned null
  where the test expected a timestamp.
- `BackupNamesTest` / `SecurePrefsCodecTest` — to be re-read from the reports; the latter hit
  the un-mocked `android.util.Log` (candidate fix: `unitTests.isReturnDefaultValues = true`).

These are round-24 work items, listed in order of impact: the Settings index and Backup
decisions are real feature gaps users can hit; the rest are coverage bookkeeping.

## Round 24 — connect crash, missing engines, tun2proxy bridge (from the user's device crash log)

Device report (Xiaomi, MMA 1.4.0 from release `apk-round23`): almost every method closed the app on
connect. Stack: `UnsatisfiedLinkError: No implementation found for TunnelEngine.nativeStop()` from
`TunnelVpnService.startLanternTunnel → failAndStop → stopTunnel → TunnelEngine.stop`.

Diagnosis (checked against the release APK's `lib/arm64-v8a/`): `libtunnelcore.so`/`libtunneljni.so`
are not in the build (the official 1.2.49 APK carries only 8 libs; the rest were store-only), and
`stopTunnel` calls `TunnelEngine.stop()` for EVERY transport — so any failure or stop of any method
raised an Error and killed the process. Also found: `Tun2proxyHostService` drove tun2proxy only
through `libmhrv_rs.so`'s `Native.runTun2proxy` — not shipped either — so tun2proxy-bridged engines
(Aether, GST, Geph on Android 7, two TunnelVpnService paths) could never carry traffic.

- `TunnelEngine`: no native call without the core. stop/stopForProbe → 0, isRunning/isReady → false,
  lastError → a bilingual "not in this build" message, lastLog → "", attach/detach no-ops;
  prepare/start/startProxy/prepareForProbe/startProxyForProbe → `IllegalStateException` (ordinary
  failure path with a message).
- `TunnelVpnService.runOnWorker`: `LinkageError` → log + `failAndStop("engine not in this build")`
  instead of crashing.
- `EmergencyLevel2Screen.primeCaCertificate`: catches Throwable (rethrows CancellationException).
- `Tun2proxy.kt`: the external declaration now matches upstream master's JNI
  (`run(cliArgs: String, tunMtu: Char): Int`); the old 6-arg one did not match the library.
  `Tun2proxyHostService` calls it directly; the mhrv wrapper is the fallback only.
- CI: `TUN2PROXY_REF` pinned to `0429101fb8243f80f53c3c7007fd7755eba543a9` (fetched by SHA); the apk job
  fails if our own libtun2proxy is missing (the official copy's JNI has the old signature).
- CI: new job `fetched-cores` — `libgeph.so` via `scripts/install-geph-binary.js` (minisign-signed
  manifest → APK sha256 → ELF checks; verified locally: Geph 5.9.3), `libaether.so` from
  CluvexStudio/Aether `v1.4.0` (sha256 pinned to the release's own digests).
- CI go-cores (run 5 logs): lyrebird + hysteria2 failed with `link: github.com/wlynxg/anet: invalid
  reference to net.zoneCache` → `-checklinkname=0`; bale failed with `go: cannot find main module` →
  build inside `headless/bale-joiner` (own go.mod).
- Still not in the build (no public source build): libtunnelcore/jni, liblantern, libtor,
  libmhrv_rs (GST / Emergency 2), libmlmopenvpn, libwsproxy. Those screens now fail with a message.
- FEATURES.html: new card «موتورهای داخل این نسخه و رفع کرش اتصال» (user-visible change).
- Wave 2: armv7 Go cores link with the NDK's clang (cgo=1, CC=armv7a-linux-androideabi24-clang) —
  run 6 showed every armv7 Go core failing with "android/arm requires external (cgo) linking".
- Wave 3: release signing is now a persistent key (repo secrets KEYSTORE_BASE64 / KEYSTORE_PASSWORD /
  KEY_ALIAS / KEY_PASSWORD; keystore kept outside the repo). Every CI build used a fresh throwaway
  debug key before, so no build could ever install over the previous one. versionCode 6 / 1.4.1.
  Run 6 test job: the same 7 pre-existing failures, nothing new (1129 tests).
- Release `apk-round24` (run 45897408556, commit d54e574): mma-1.4.1 arm64 (27 libs) / armv7 (26) /
  universal, all signed with the persistent key (cert SHA-256 cdd0285f…6ada85). GitHub asset digests
  match the files verified here.

## Round 25 — 1.4.2: the engines' "core error" and «آپدیت»

User report (1.4.1, unrooted phone): every engine except Geph fails with a core error; add a store
for updating the app and its cores, named «آپدیت».

Diagnosis (from the code and the binaries; no device log was available):
- MASQUE / WireGuard / WARP-on-WARP need `libtunnelcore.so` + `libtunneljni.so`, which 1.4.1 did not
  carry → «هستهٔ تونل برای این دستگاه همراه برنامه نیامده است». Psiphon and Tor were refused by the same
  gate (`Transport.needsTunnelCore`) although neither needs the core unless chained behind WARP.
- WARP (cfwg), the Aether screen, NAT64 and Scout run the Aether CLI. CI shipped Aether **1.4.0**, but the
  app is written against **2.4.0**: checked by running both linux-x86_64 builds here — 1.4.0's `--help`
  lacks `--register` (AetherRegister) and `--ech-dns`, and its binary has none of `AETHER_TLS_CIPHERS`,
  `AETHER_TLS_SIGALGS`, `AETHER_DISABLE_GREASE`, `AETHER_UPSTREAM`, … that the app sets.
- Tor (`libtor.so`) and Lantern (`liblantern.so`) are still not built (no public Android build source).

Fixes:
- CI `AETHER_TAG` → v2.4.0 (sha256 arm64 02f1a1d6…, armv7 13a170d1…, = the release's own `.sha256`).
  Note: Aether's Android builds need Android 10+ since 2.4.0.
- CI new job `tunnel-core` (arm64-v8a, armeabi-v7a): `libtunnelcore.so` = the library build of
  ZethRise/Aethery `core/aether` (Aether 2.4.0 + C API, AGPL-3.0) at `fc8063f5`, `cargo ndk --platform 29
  build --release --lib`, soname patched to libtunnelcore.so, all 13 `aether_*` symbols tunnel_jni.cpp
  declares checked with nm; `libtunneljni.so` built from our `tunnel_jni.cpp` against it. Compatibility
  checked before choosing it: its `NativeStartOptions` (deny_unknown_fields) accepts every top-level key
  `CoreConfig.json` and the service send; its events are the same `{"type":"status|traffic|log"}` JSON
  `TunnelVpnService.onEvent` parses; `aether_prepare_json` returns `ipv4/ipv6/gateway_proxy/organization`.
- `Transport.needsTunnelCore` = MASQUE / WIREGUARD / GOOL only. `unavailableReason` for TOR and LANTERN
  says before the VPN dialog that the core did not come with this build.
- `LocalEngines`: a downloaded engine runs through the system linker (`linker64 <file>`), else the APK copy.

«آپدیت» (home tile `update`, Tools, promoted to the first page once):
- `ui/update/UpdateHubScreen.kt`: the app (UpdateChecker), Aether and Geph (check / install / go back),
  and the list of cores this APK carries.
- `local/EngineUpdates.kt`: Aether from CluvexStudio/Aether's latest release (published `.sha256` and
  GitHub's digest must agree); Geph from its minisign-signed `metadata.yaml` → APK sha256 →
  `lib/<abi>/libgeph.so`. ELF/PIE check and one `--version` start before a copy is used.
- `local/Minisign.kt` (+ MinisignTest) restored from the deleted store.
- App updates: `UPDATE_REPO = mahdima7999/mma-releases`, a PUBLIC repository that holds only the release
  APKs (the source repository stays private; GitHub answers 404 to anonymous requests for it). Releases
  are tagged `v<versionName>` so `UpdateChecker.isNewer` can compare them.
- CI writes `assets/engines/versions.json` (`{"aether":…, "geph":…}`) for the screen.
- Strings ×4 locales (`home_update`, `update_hub_*`); drawable `ic_app_update` (the store's artwork).
- versionCode 7 / 1.4.2. FEATURES.html: new «آپدیت» card + engine table rows.
- CI run 45932641103 (commit 1f625f0): tunnel-core arm64 (libtunnelcore 10.8 MB, libtunneljni 0.6 MB) and
  armv7 (7.2 / 0.4 MB) built, soname libtunnelcore.so, all 13 symbols present, no libc++_shared;
  fetched-cores wrote `{"aether":"2.4.0","geph":"5.9.3"}`. Test job: the same 7 known failures (1136 tests,
  MinisignTest passes). The apk job's first attempt died with "The hosted runner lost communication with
  the server"; the re-run of that job succeeded unchanged.
- Release **v1.4.2** in the public `mahdima7999/mma-releases` (id 460167497): arm64 167,235,050 B
  (sha256 4bbda014…8615e), armv7 149,931,235 B (25138b76…8d4ae4), universal 290,544,583 B
  (703227d0…6c2e01); all three carry the persistent cert (SHA-256 cdd0285f…6ada85, checked from the
  APK Signing Block here); GitHub's digests match. `/releases/latest` answers anonymously, which is what
  UpdateChecker in 1.4.2 asks. 1.4.1 has no update repository set, so 1.4.2 is installed by hand once.

## Round 26 — 1.4.3 (versionCode 8): the cores of the friend's repository, and a store that updates each part on its own

User: «هسته تور و لنتر رو از ریپازیتوری رفیقم پیداش کن تویه ورژن های مختلف» and «یک بخش استور یا اپدیت … که دیگه نیاز نباشه کل برنامه رو یکجا دانلود کنه … هر جایی از برنامه به صورت مستقل اپدیت شه».

### The friend's repositories (mlmvpn)
Searched every commit of every branch and tag of mlmvpn/mlmvpn_android (103 commits, tags 1.0.3 … v1.2.49,
branches main and mae), the v1.2.49 release APKs, and the trees/releases of mlm-desktop, mlmvpn_windows,
mlmvpn-fast-pool-dist, mlm-proxy, mlmvpn-gateway and cloud-web-panel. The libraries were committed as
git-LFS pointers (commit 87961aa, deleted in c56b89f); GitHub still serves every LFS object, and each
download matched its oid:
- **libtor.so** — tor 0.4.9.11, PIE executable, NDK r26d, Android 8+ (arm64 8,677,152 B; armv7 5,390,384 B).
  Only one version was ever committed.
- **libmlmopenvpn.so** (OpenVPN 3) and **libmhrv_rs.so** (MHRV) — missing from MMA too; their JNI exports
  match OpenVpnNative and com.therealaleph.mhrv.Native exactly.
- **liblantern.so — not there in any version.** The Android repo has only the Kotlin side; mlmvpn_windows
  has docs/LANTERN-BUILD.md (a Windows build of getlantern/flashlight), and the Android engine expects a
  radiance-based `cmd/lanternproxy` whose source is not published.

### The store («آپدیت»)
- **Cores, one by one** — `local/CoreStore.kt`. A signed catalog (`store/catalog.json` +
  `.minisig` in mahdima7999/mma-releases; MMA store key, minisign "ED"; public key in CoreStore) lists
  26 packages with a `rev`, per-ABI files (gz, two digests), min_sdk and min_app. Files are assets of
  the `store` release. Offered when the signed rev is above both the APK's (assets/store/catalog.json)
  and the downloaded one; a downloaded copy is used only while its rev is above the APK's. Programs run
  through the linker, JNI libraries load with System.load (LocalEngines.loadLibrary, which now has an
  application context from MlmApp). Catalog sequence numbers are never allowed to go back.
- **The app, by patch** — `update/ApkPatch.kt` + `tools/store/apkpatch.py`: the new APK = unchanged
  entries copied from the installed APK + only the new bytes; the rebuilt file must hash to the
  published APK's SHA-256, else the full APK is downloaded. Measured on 1.4.1 → 1.4.2 arm64: 55 MB
  instead of 167 MB, byte-identical result (and that pair still had cores rebuilt by accident).
  Releases carry `update.json` (from_sha256 → patch) — `tools/store/publish_release.py`.
- **Builds reproducible where it matters** — the apk job lays every non-AAR library out from the
  catalog (`tools/store/layout_cores.py`), so two builds carry identical cores; the Psiphon AAR is pinned
  to a commit (PSIPHON_BIN_REF). Fresh core builds stay as artifacts, candidates for the next publish.
- Catalog #1 was bootstrapped from the 1.4.2 APKs' libraries + the three from the friend's repo.
- Call sites that bypassed LocalEngines now go through it: TorManager (tor, lyrebird), Aether's
  locator/prepareBinary, URnetwork, RSTA Spoof, tun2proxy, tun2socks.
- Android floor said before connecting, from the catalog's min_sdk: Tor 8+, tunnel core and Aether 10+.
- Strings ×4 (11 new, intro rewritten). Tests: ApkPatchTest, CoreStoreTest (real catalog #1 and signature).

### Released
- CI run 45958648110 (65243b1): every job green except `test` — the same 7 known failures, nothing new;
  ApkPatchTest and CoreStoreTest pass. All 57 cores in the APKs match catalog #1 byte for byte; signing
  certificate cdd0285f… (unchanged, installs over 1.4.2).
- Public release **v1.4.3** (id 460303439): arm64 174,948,267 B (a80640ba…), armv7 156,353,750 B
  (b72e4644…), universal 304,648,120 B (979d6ea6…), update.json without patches — 1.4.2 cannot read
  patches, so the first release that ships one is 1.4.4. Measured 1.4.2 → 1.4.3 arm64 patch: 17.7 MB for
  175 MB (most of it the three new cores).

## Round 27 — 1.4.4 (versionCode 9): the «Nova» design, and Lantern back on radiance

### UI: a new design system, «Nova» (`ui/theme/Nova.kt`)
- Replaces the iOS-glass look (photo behind every page, refracted blurred wallpaper slices in
  every card). Layers: **canvas** `#07090F` + a radial violet glow at the top and a faint sky glow
  low down (`novaCanvas`); **surface** `#121726` solid, top-lit, gradient rim (`novaSurface`);
  **raised** `#181E31` for dialogs. Accent violet `#7C6CFF`; mint `#2EE59D` only for connected /
  success. "Light" in Appearance is Nova's *dim* (slate layers, type stays white).
- Done at the token level so all screens change without per-screen rewrites:
  `Ios.*` palette, `Theme.kt` (BgDark/BorderDark/TextDim/PrimaryLight + Material scheme),
  `MainActivity` colour schemes and root background, `IosRadius` (8/16/20/26), `frostedGlass`
  (now a Nova surface; no full-screen backdrop bitmap any more), `iosButtonColors` (solid accent
  slab, ink text on bright accents) + gradient rim, fields, menus.
- Components: settings rows 52 dp with 32 dp soft glyph tiles (tint at 16 %, glyph in the tint);
  tracked semi-bold section captions; 20 dp groups; round back chip in `IosScreen` and in
  `FeatureTopBar`; traffic counters in a pill; 30 sp large titles; home tiles are ink squircles lit
  by the app colour with the glyph in colour; dock 34 dp pill.
- Pages and full-screen modals (`AppScreen` host, `IosModalHost`) sit on `novaCanvas`; the
  wallpaper is on the home screen only by default (`wallpaper_everywhere` now defaults to false;
  an explicit earlier choice is kept). New default wallpaper preset `nova`.
- Leftover iOS system hex values in `ui/` remapped to Nova (green, blue, orange, red, teal, grey,
  dark greys).

### Lantern: radiance sidecar, as an on-demand store package
- Source: CHAKCAAD/AETHONE v1.0.3 `lanternsidecar` (AGPL-3.0), unmodified, extracted from its
  signed release APKs; radiance `0c920c73` (2026-11-21), lantern-box v0.0.240, sing-box v1.14.2.
  80 MB per ABI, so not in the APK: store package `lantern` r1, `on_demand: true`, min_app 9,
  min_sdk 29 (catalog #2).
- `CoreStore`: `onDemand`, `notDownloaded()`, `known()`; on-demand packages have bundled rev 0 so
  the downloaded copy is used; `cached()` memoised; `layout_cores.py` skips them.
- `LanternProcess` rewritten for the sidecar (`--data-dir/--socks-address/--control-socket/
  --control-token/--autoconnect`), `LANTERN_STATE` mapped onto the old `[lantern]` events, servers
  and exit location read from the control socket's `/servers`; the old stdin/stdout core still
  works if one is ever installed (`legacy`, `supportsVia`).
- Tunnel: the sidecar gets the whole 240 s cold budget directly (it takes no `via`), 120 s warm.
- Lantern page: «دانلود هستهٔ لنترن» card (size, progress, version); routing options shown only
  for the old core. «آپدیت»: «دانلود» for a not-yet-downloaded on-demand core, kept out of
  «update all». `cachedServerCount` finds radiance's options a few levels deep; «فهرست سرور تازه»
  also clears radiance's files.
- Not verified on a device (no emulator here; the sandbox has 1 GB RAM, too little for a local
  Gradle compile — CI compiles).
- Released: CI run 45966524843 (apk ✅; test: only the 7 known failures; shadowtls job hit an
  artifact-upload ECONNRESET, the APK still carries libshadowtls). Public release **v1.4.4**
  (id 460367736, mahdima7999/mma-releases) with 3 APKs, 3 patches 1.4.3→1.4.4 (~9 MB each,
  rebuilt and hash-checked before upload) and update.json. Store catalog #2 (lantern r1) checked
  against the downloaded asset.

## Round 28 — 1.4.5 (versionCode 10): nothing to type, and the «مدار» (Orbit) home
**No method asks for an IP, a server address or a config any more.**
- Removed entirely (screens, engines, Scout adapters, widgets, guides, tests, CI build steps):
  Hysteria 1, TUIC, Juicity, Mieru, Brook, AnyTLS, ShadowTLS, SSH, sing-box, chain builder,
  Sarab, DNS tunnel, Bale-Meet. Every public free-config source checked on 2026-11-27 had no
  servers for them (404 or empty), and Sarab/DNS tunnel/Bale need a personal server or link.
  Their store packages are `retired` (`packages.json`, `CoreStore.RETIRED`, `layout_cores.py`
  deletes the libs); saved home layouts drop them (`HomeLayoutStore.REMOVED_TILES`).
  Kept on purpose: `object DnsTunnel` (DoH helpers used elsewhere), `LastEngine` markers (read
  old prefs), `TransportAdvancedScreen.P_CHAIN` (Xray chain, not the removed builder).
- Hysteria 2 is one-tap: `Hysteria2Engine.autoConnectAsync` pulls public pools (Radikal
  `protocols/hysteria2.txt`, jsDelivr mirror only on failure, 4n0nymou3 tested list), dedupes,
  probes up to 60 servers 6 at a time with the real `libhysteria2.so` + an HTTP request through
  its SOCKS, then tries the 4 fastest until one brings the full tunnel up. The manual
  `connectAsync` form is gone. Widgets and Orbit connect it directly (`WidgetConnect` readiness
  `Ready.Yes`, `connect()` case).
- **Orbit home** (`ui/home/OrbitHome.kt`) replaces the icon grid + dock in `AppScreen`. Core in
  the centre (tap = connect best / disconnect, hold = Scout), methods as planets on four rings
  whose radius is the last MMA Scout result on this network (≤700 ms / slower or weak /
  unmeasured / failed), Kepler-speed rotation, finger-drag turns the sky, tap = connect, hold =
  open. Non-connect destinations open from «ابزارها» as a ring constellation. 19 `orbit_*`
  strings ×4 locales. `HomeScreen.kt` stays in the tree (unused) for one release.
- CI fix: `ScoutAdapter.kt` still imported `DnsTunnelAdapter`/`SarabAdapter` (run 45982342800,
  compileDebugKotlin) — imports removed.
- Published: release **v1.4.5** in mahdima7999/mma-releases (CI run 45983589860, apk job ✅,
  the same 7 known test failures). APKs arm64 121,945,088 B (`2f195afb…851d`), v7a
  102,006,391 B (`34132533…ff70d`), universal 197,411,994 B (`0ba18925…20bf`); signing cert
  `cdd0285f…da85` (same key). Patches from 1.4.4 ≈ 9.9 MB each.

### Round 29 — 1.4.6 (versionCode 11): named planets, tap opens, «پیدایش» intro (user feedback on 1.4.5)
- Orbit planets are 48 dp (× screen factor 0.82–1.12) with the name always under them; a tap
  opens the method's page, holding connects. Planets sit on circles a 74 dp slot apart, filled
  inside-out by rank (tier, latency, board order); the tier is the colour ring around each planet.
  Simulated 28 planets on 320–412 dp skies: no overlaps under any rotation. The outer circle may
  run past the screen; dragging brings those planets in. Config sources (freeconfig, iran,
  fronting, cloud) moved from planets to the tools constellation; settings/update/scout left it.
  The constellation is two fixed upright ellipses sized to the screen width.
- New intro `ui/SplashScreen.kt` «پیدایش»: spark → core ignition + shock ring → orbits draw →
  planets spiral out → name → dive into the core (~3 s). The rocket intro is gone.
- Published: release **v1.4.6** (CI run 45989067660, apk ✅, the 7 known test failures). APKs
  arm64 121,954,196 B, v7a 102,015,499 B, universal 197,421,102 B. Patches from 1.4.5 and 1.4.4
  ≈ 9.9 MB each.

### Round 30 — 1.4.7 (versionCode 12): zoom, live status bar + notification, engine fixes, engine pages
- User report: «hy2, outline, direct وصل نمیشن». No phone log was available; diagnosed by reading
  the code and testing the configs with Xray-core 26.11.9 (the APK's AAR version) and Hysteria
  v2.14.0 here (outside Iran: the Direct config opens YouTube/Telegram/X; Instagram rejects the
  split-record ClientHello on the first three techniques; 9 of 40 random public hy2 servers work).
- `MmaXray.launch` accepted a FAILED left over from the previous attempt (600 ms grace), so a
  technique/server after a failure could "fail" without running. New `MyVpnService.connectSeqFlow`
  (bumped on every accepted connect); launch and Outline's `startTunnel` only believe an answer
  after it moved.
- Direct: DoH resolvers measured from the phone before each connect (10 IP-addressed DoH),
  responders first, then system DNS with `unexpectedIPs` 10.10.34.0/24; DoH goes out unfragmented
  (`dohThroughProxy=false`); the serverless live check is skipped for Direct (it probes 4 sites
  itself); deprecated `freedom.domainStrategy` dropped. Per-technique outcomes, per-site results
  and DNS responders are exposed for the page; everything logged to GstLog tag "Direct".
- Outline: service FAILED now maps to NO_DATA (next server) instead of VPN_REFUSED (which ended the
  whole connect after the first dead key); refused only when `VpnService.prepare` != null.
  Outline's Log.i/w lines mirrored to GstLog.
- Hysteria2: jsDelivr mirror for 4n0nymou3, list fetch falls back to the running tunnel's SOCKS,
  per-server failure reasons counted (timeout → "UDP looks blocked" message), steps/best/lists/
  current exposed, binary stopped when the tunnel is ended from outside (3 checks, 15 s).
- New `data/LiveStatus.kt` (exit IP flow, rate/size format, engine label, Xray-family
  notification on channel `mma_live_v1`, id 0x4D4D, Disconnect action → MyVpnService STOP).
  MyVpnService's traffic loop posts it with live figures only while the screen is on, one
  figure-free post at screen-off; IP asked once via IpEcho. TunnelVpnService's row gets the same
  figures under the same screen-on rule (BigTextStyle with totals + exit IP).
- Orbit: `OrbitStatusBar` (ui/home/LiveBar.kt) under the header — engine, exit/own IP, ↓/↑ speed,
  session totals; pinch-zoom 0.6–2.5× (`detectTransformGestures`), double-tap / chip resets,
  +/− buttons; bottom traffic line removed.
- Engine pages: `ui/mma/EngineCockpit.kt` kit; Hysteria2Screen and DirectScreen rebuilt;
  SmartConnectScreen gets the hero + session card; Outline page gets session + log cards.
- Strings: 14 new (`live_*`, `orbit_bar_*`, `orbit_zoom_*`) + `orbit_hint` updated, ×4 locales.
- Published: release **v1.4.7** (CI run 45999244898, compile ✅, apk ✅, the same 7 known test
  failures). APKs arm64 121,998,516 B, v7a 102,059,815 B, universal 197,465,422 B; signing cert
  `cdd0285f…da85` (same key). Patches from 1.4.6 and 1.4.5 ≈ 9.9 MB each.

### Round 31 — 1.4.8 (versionCode 13): «کانفیگز», Quick Connect fixed, touch-only zoom, fresh hy2/Outline lists, «آپدیت» changelog, device test

User asked: zoom by touch only; Outline/Direct/Hysteria 2 still not connecting (configs outdated?);
Quick Connect never connects despite low-ping servers; a «کانفیگز» app (GitHub + Telegram sources,
user-added sources, extract/test/manage for every method); «آپدیت» must list what changed; test
every method once.

- **Zoom**: the +/− buttons and their strings' use are gone. `detectTransformGestures` moved from
  the Canvas to the sky's `BoxWithConstraints`, so a pinch that starts on a planet zooms too (the
  planet's tap detector consumes the down, not the moves). A planet ignores a tap within 350 ms /
  a hold within 600 ms of the sky moving, so a slow turn started on a planet never connects it.
- **Quick Connect — root cause found in the code**: every delay test runs in the one `:xmeasure`
  process; the race started ALL candidates at once (pool ≈ 40–60 + 6 saved), and one public config
  that panics Xray kills that process, so every test in flight returns 0 → "no server answered".
  Fix: `CombineEngine.measureDeaths` (counted from `AwgHostClient.callDetailed().died`);
  `QuickScanner.measure` retries up to twice (0.4–2 s jitter) when the process died during its
  test; one shared `QuickScanner.race` (Semaphore 10, 60 s, logs tag `QuickRace`) used by the
  screen and the widget; Configs' working configs are added to the candidates (`cfg_` ids, counted
  as Quick Connect's own on its screen).
- **Hysteria 2**: OpenRay `output/kind/hysteria2.txt` added first (+ jsDelivr). Measured here with
  the real hysteria 2.14.0 client: OpenRay 20/40 working, Radikal 6/40. Lists keep their order and
  are shuffled within; Configs' hy2 links go first.
- **Outline**: Epodonios and EbraSha sources are 404 (raw and jsDelivr) → replaced by
  4n0nymou3 `proxy_configs_tested.txt` (116 ss) and roosterkid `V2RAY_RAW.txt` (67 ss).
- **«کانفیگز»** (`engines/configs/ConfigsHub.kt`, `ui/configs/ConfigsScreen.kt`, id `configs`,
  category CONFIGS, Orbit satellite, guide, Scout exclusion, `ic_app_configs`, strings ×4):
  12 GitHub lists + 12 Telegram channels (all checked live 2026-11-27), user sources (`@name`,
  `t.me/name`, GitHub blob/raw links), fetch via `UpdateNet.client` (through a running tunnel when
  up), HunterEngine extraction, library ≤ 4000, rounds of ≤ 160 tests × 8 parallel with
  `QuickScanner.measure`; connect (MyVpnService, node id `configs_<key>` → lamp «کانفیگز»), test,
  copy, add to V2Ray list, delete, remove dead.
- **«آپدیت»**: `WhatsNewSection` — the waiting release's notes, the installed version's changes and
  older versions; `ChangelogData.kt` now carries 1.4.3–1.4.8 (fa + en).
- **Device test**: `utils/TestHook` (receiver guarded by `android.permission.DUMP`: only adb/shell
  can send) with TEST_CONNECT/DISCONNECT/STATUS/LOG/CONFIGS; `.github/workflows/device-test.yml`
  (manual, run id input) installs the universal APK on an API 30 x86_64 emulator (ARM translation),
  grants VPN via appops, connects each method and records phase + exit IP + in-app log.
- `hysteria2` added to `WidgetMethods.IDS`; `ActiveEngines` maps the Hysteria 2 node to its planet.

### Round 31 — CI follow-up
- Build cde9b70 (run 46011358935): apk **success** — the Round 31 code compiles.
- WidgetMethodsTest failed: hysteria2 was in WidgetMethods without a provider. Added `Hysteria2Widget`, `res/xml/widget_method_hysteria2.xml` and its manifest receiver.
- device-test.yml: APK fetched through the REST API (download-artifact cross-run gave "Server Error"); disk freed and userdata 4 GB (emulator died with "Not enough space"). device-test.sh now runs TEST_CONFIGS first.
- Device test, first real results (run 46013399932, the 1.4.7 APK, API 30): only masque and wireguard connected (exit IP 104.28.196.79). Every Go core (Xray, hysteria2, psiphon…) died with SIGILL under the emulator's ARM translation (`mrs midr_el1`; API 31/34/35 fail the same way on other system registers, run 46022936667; API 33 image has no ARM translation at all). So the ARM APK cannot judge Go methods on an emulator.
- Added an x86_64 test APK: `build.yml` dispatch input `x86_test` (go-cores x86_64 entry, `-PtestAbi=x86_64`, artifact `mma-apk-x86test`); device-test input `artifact`.
- **x86_64 device test (run 46031238857, APK of e5dcb0b):** Configs fetched 4000 from 24 sources, tested 160 → 148 working (VLESS 78, SS 70). hysteria2 **connected** (exit 47.89.232.46), psiphon **connected**, Direct up with own IP. Outline/Quick/NPV failed: `xray core did not start` → Xray log `failed to build inbound handler for protocol tun > fail to get system interface information: route ip+net: netlinkrib: permission denied`.
- **Root cause, fixed:** Xray 26 names a nameless tun via `net.Interfaces()` (infra/conf/tun.go `GetAvailableTunName`), which Android 11+ denies. `LocalXrayCore.start` now gives every nameless tun inbound a name (`namedTun`). Affects every Xray+TUN connection on real phones too.
- Harness: TestHook calls `VpnService.prepare` before connecting (direct/hy2 had run without a tun: "TUN establish FAILED"), and status reports `vpn=` (a real VPN network). device-test.sh judges with it.
- FEATURES.html: new entry in the connect section (31). ChangelogData 1.4.8: new first item, fa/en.
- **x86_64 device test after the tun fix (run 46042851099, build 46037341919 / 608c9d1):** Direct **yes** (system VPN up, own IP by design), hysteria2 **yes** (34.24.25.1), Quick Connect **yes in 21 s** (185.195.57.175, a «کانفیگز» config), psiphon **yes**; NPV, VPN Gate and Flux have a system VPN and traffic but no exit IP was read; Outline no; argo/tor have no x86 cores. Configs: 4000 found, 145/160 working. ARM run 46042853990 (translation): masque, wireguard **yes**; warp has a tunnel with traffic (94 MB) but no exit IP; amnezia/geph/lantern/urnetwork (Go) can't run under translation.
- **Outline fix:** `startTunnel` ended its wait on any IDLE after any CONNECTING, which the previous tunnel's teardown supplies, so three working servers were rejected in 70 ms. It now waits for an answer to its own start (seq changed, CONNECTED with its node or FAILED), as MmaXray.launch does.
- **Final device test (run 46052023660, x86_64 APK of a986822):** Outline **yes** (15.204.246.132, 40 s), Quick Connect **yes** (67.220.73.167, 20 s), hysteria2 **yes** (38.76.150.108), Direct **yes** (own IP by design). Configs 4000 found, 138/160 working.
- **Published v1.4.8** (release 460974727, mma-releases) from build run 46047513069 (a986822, apk ✅, the same 7 known test failures). Patches from 1.4.5/1.4.6/1.4.7 (~9.99 MB).

## Round 32 — 1.4.9: one look, readable, Configs control, Argo redesign, Smart on home, no MLM

- **Readability (root cause):** MainActivity has no Material Surface, so `LocalContentColor` was
  black and every Text without a colour vanished on the dark page. Now set to `#F4F6FB` at the
  root (MainActivity), in `MmaScreen` and in `IosScreen`'s content.
- **Nova kit** (`ui/mma/MmaUi.kt`): MmaScreen (novaCanvas, round header buttons, violet→sky line),
  MmaCard(accent), MmaPrimary gradient, MmaSecondary pill, new MmaTitle / MmaChip / MmaStat /
  MmaProgress / MmaToggleRow / MmaSwitch; secondary text `#B4BDD0`. EngineCockpit on Nova surfaces.
  Aether's dark greys lifted.
- **Configs** (`ConfigsHub`, `ConfigsScreen` rewritten): 34 GitHub + 27 Telegram defaults; library
  ≤ 6000; `TestSettings(kinds,count,parallel,autoTest)` persisted; `refreshAsync(test, onlySources)`
  («فقط همین»), `testAsync(mode, keys, sources)`, `setAllEnabled`, `removeKeys`, `countryOf/flagOf`,
  `fair()` queue across kinds. UI: summary stats (tap = filter), test-settings and sources panels,
  filters (search, kinds multi, state, source, country, sort) with test/copy/share/delete on the
  filtered set, paging by 150. Telegram pages with «ARGO VPN BRIDGE BLOCK» feed `ArgoPool`.
- **Argo** (`ArgoScreen` rewritten, `ArgoPool`): EngineHero orb, stats, kind/state chips, server
  rows, per-source switches (`files/argo/disabled.json`), tools folded; +7 channels; MLM footer gone.
- **Smart Connect on home** (`OrbitHome.SmartBar`): tap = connect/disconnect, hold / › = page;
  shows what worked on this network (`NetMemory.describeCurrent`, polled every 5 s).
- **No user-visible MLM:** About credits/licence section and its SettingsIndex rows removed;
  `about_desc` ×4 shortened; `doc_group` row (t.me/mlmvpn) removed, `doc_report_footer` ×4
  rewritten; every string value mentioning MLM/mlmvpn → MMA (×4); file names
  `MMA-VPN-Certificate.crt`, `MMA_CA.crt`, `MMA_relay.gs`; LAN proxy user `mma`; Proton device
  name "MMA VPN"; cloud panel label "MMA" (internal key `MLM` kept); node names `mma-NNNNN`,
  free-config badge `mmaNNNN`; changelog 1.0.0 line; Help/NPV/Widget Studio texts.
  Comments, prefs keys, log tags, User-Agents, package and asset names unchanged.
- Test: SettingsIndexTest no longer expects the licence row.
- FEATURES.html: Argo, Smart, Configs (new 1.4.9 entry), system (+2), MLM lines rewritten.
- Version 1.4.9 / vc 14.
- Build run 46065002735 (b3416aa): apk ✅, the same 7 known test failures (1130 tests).
- **Published v1.4.9** (mma-releases) with patches from 1.4.6/1.4.7/1.4.8. Not device-tested
  (UI round; engine code unchanged apart from Configs rounds and Argo source switches).

## Round 33 — «شب طلایی» (Gold Night), 1.5.0

The user picked the black-and-gold glass design from the 7 design boards (`/home/user/mma-design/boards/`) and asked to build it, change the logo to the gold shield, make an intro that fits the theme, and add a Telegram button that opens the official channel `https://t.me/official_mma` plus a warm first-run invitation popup.

- **Theme (whole app):** `Nova` (ink #060608, warm surfaces, accent → gold #E8B04B, gold rims, gold glows), `Ios` palette (accent gold, warmer greys), `Theme.kt`, Material scheme in `MainActivity` (onPrimary dark), `HomeDestinations` tints (Blue → #60A5FA etc.), `IosButtons` (dark label on gold), `MmaUi` (gold primary with dark text, gold ghost buttons/chips/progress/switch), `EngineCockpit` hero → gold power ring, default wallpaper «nova» → «شب طلایی», leftover violet literals → gold.
- **Home:** new `ui/home/GoldHome.kt` replaces `OrbitHome` in `AppScreen` (Orbit model reused): header (logo, Telegram, usage, update), status pill, gold power ring on `drawable-nodpi/gold_worldmap.webp`, 4 figures, top-9 method grid + «بیشتر», Smart bar, Scout best list; pages VPNs (grouped) and Tools (grouped); bottom bar VPNs/Tools/centre/Configs/Settings.
- **Logo:** `drawable/ic_mma_logo.xml` (vector, gradients); launcher webps (5 densities, fg/legacy/round) re-rendered from the same mark; `ic_launcher_background.xml` radial gold-black.
- **Intro:** `SplashScreen` rewritten (stars, gold swooshes, light rings, self-drawing shield + M, flash, shine, gold «MMA», bar).
- **Channel:** `ui/home/ChannelInvite.kt` — `tg://resolve?domain=official_mma` then web fallback; popup after the intro (first launch, then at most 2 more times ≥3 days apart if «بعداً»; never after join). Hooked in `MainActivity`.
- Strings ×4 (49 new: `gold_*`, `tg_*`, `intro_*`). Changelog 1.5.0 fa+en. FEATURES.html 4 new cards + badge. Version 1.5.0 / vc 15.
- **Published:** CI run 46077384855 (20bc966) apk ✅, tests 1130 / the known 7 failed. v1.5.0 released at https://github.com/mahdima7999/mma-releases/releases/tag/v1.5.0 (3 APKs, patches from 1.4.7/1.4.8/1.4.9 ≈10 MB, update.json). Not yet verified on a device.


## Round 35 — 1.5.1 (versionCode 16): every app shaped like Argo, smooth motion

User request: drop the 7 failing tests; make every app/engine page look like Argo in one fixed
order — connect → that app's config counts and state → connection (live ↑↓, totals) → chart →
settings → config list; background and reaction animations, smooth.

- **Tests:** the 7 always-failing unit tests deleted (UrnetworkUsage refresh, BackupCoverage,
  BackupNames, ScoutCoverage, SettingsIndex, SecurePrefs migration, XrayGoogleFix).
- **Kit:** `ui/mma/EnginePage.kt` (`EngineStat`, `EngineTop`, `TrafficHistory`, `TrafficChart`,
  `MethodTop`, `ToolTop`, section titles), `ui/mma/MmaMotion.kt` (`bounceClick`, `pressBounce`,
  `tabSlot`, `riseIn`, `rememberMotionClock`, `motionEnabled`). `MmaUi.kt`: `MmaFixedScreen`
  (own LazyColumn) and a shared private `MmaFrame`; the guide button shows only when the guide
  exists. `Nova.novaCanvas(animated)`; `EngineCockpit` hero/live card motion; `AppScreen` tab
  slots animate.
- **Ported to the order:** direct, hysteria2, smart, configs, transports (warp, psiphon, tor,
  lantern, urnetwork, geph, masque, wireguard…), outline, amnezia, proton, windscribe, flux,
  fenix, mae, npv, tgproxy, lab, hunter, V2Ray (NodesTab), quick, vpngate, openvpn, github,
  emergency 2 and 3, anti-sanction, built-in profiles / domain fronting, game booster, scout,
  LAN, sub-link, free-config wizard (first step).
- **Not ported:** `aether/AetherScreen.kt` (no route opens the `aether` tab), scanner/cloud/
  fixed-IP (tools with their own list layouts), settings pages.
- Unverified on a device; compiled only by CI.

- Published v1.5.1: https://github.com/mahdima7999/mma-releases/releases/tag/v1.5.1 (CI run 46107357936: test ✓, apk ✓; first run failed only on a missing `R` import in ScoutScreen).


## Round 36 — 1.5.2 (versionCode 17): a living bottom bar and Home button

User request: «انیمیشن بکگران نوار پایین مخصوصا هوم بهترش کن».
- `GoldNav`: spring-gliding light pool under the current slot (5 slots, Home = centre), bright
  rim segment above it, a slow sheen across the glass (plus a fast one crossfaded in while
  connecting), 16 drifting gold-dust motes. `NavItem`: animated colour, springy lift/scale of
  the icon, an indicator that grows from zero (always laid out: no label jump).
- Centre button: breathing halo drawn past its bounds, a turning sweep-gradient rim (slow ring
  crossfaded into a fast one while connecting), an orbiting spark, gold rings while connecting,
  green rings once up, a pop when Home becomes current, icon swap with scale+fade, floating rocket.
- `GoldBackdrop`: breathing/drifting glows, swaying swooshes with a running glint, a shooting star
  every 9 s.
- Performance: the frame clock (`rememberMotionClock`) is read only in draw lambdas; before,
  `GoldHome` recomposed every frame. Stops off screen / with system animations off.
- Unverified on a device; compiled only by CI.

- Published v1.5.2: https://github.com/mahdima7999/mma-releases/releases/tag/v1.5.2 (CI run 46111113113: test ✓, apk ✓).

## Round 37 — v1.5.3 (Argo stability, long-value rows)

- **Rows squeezed by long values** (user screenshot: Geph «Address sites see» + IPv6): `IosSettings.RowFrame` caps the trailing slot at 60% of the free width (`layout{}`), trailing is a `RowScope` lambda; `SettingsRow` value: 2 lines, end-aligned, `weight(1f, fill=false)`, 14sp above 24 chars. Applies to every screen using SettingsRow.
- **Argo drops every few minutes** — causes found in code (no device log yet):
  1. `SessionWatchdog` replayed the whole Argo engine (full disconnect + list walk) after 2 missed 60-s probes on one host → a slow mobile link tore down working sessions. ARGO removed from its markers; it now tries a second host before counting a miss.
  2. Argo sent no keep-alive: `ArgoProtocol.sessionHeader("ping")` existed but was never called. `ArgoNet.ping` now sends it every 60 s (response code only logged; endpoint behaviour unverified).
  3. `MyVpnService.triggerReconnect` replayed the stored, short-lived VMess user after a network drop. Now `ArgoEngine.freshConfig` re-auths first.
  4. AutoSwitch compared `connectedNodeId` (e.g. the ARGO marker) against stored node ids → always "different" → Argo got swapped to a V2Ray config every interval when auto-switch was on. Now only sessions on stored configs are switched.
  - `ArgoEngine.startWatch`: probe every 30 s via two hosts, 3 misses → `recover()` = re-auth on the same server, then the ranked walk. FAILED re-auth guarded by `recovering`. Log lines are timestamped; ArgoScreen has «Copy the whole log».
- Version 1.5.3 / vc 18.
- CI: TgBridgeTest.bytesGoBothWays raced the last WINDOW frame (flaked on b68d8f4); now waits up to 5 s for full credit.
- **v1.5.3 published:** https://github.com/mahdima7999/mma-releases/releases/tag/v1.5.3 (CI run 46114625728, patches ~9.1 MB).

## Round 38 — v1.5.4 (living home page) + X-VPN research

- **Bug:** only the bottom bar animated; the home page looked frozen (the backdrop's stars sit under 94%-opaque cards, the idle orb only pulsed 2%). `GoldHome.kt`: `LocalGoldTime` provides the motion clock to all pages; `Modifier.goldSheen` (diagonal light every ~8 s, staggered) on status pill, figures, grid, Scout card and Vpns/Tools grids; `PowerOrb` gets a rotating comet (gold idle / green up), 3 orbiting sparks and green ripples when up; new `WorldPulse` over the map (pulsing cities, scan band, green route with travelling lights when up, dashed gold while connecting); logo halo; status-dot ring; `riseIn` stagger for sections and tiles; figures roll via `AnimatedContent`; selected/live tile breathes.
- **X-VPN (research, not shipped):** free tier needs no account (41 free locations; protocols Auto/UDP/TCP/TLS/HTTP/QUIC/SMTP/FTP/WireGuard). Verified in the sandbox with the official Linux CLI (`xvpn serve` + MCP `xvpn_connect free/germany` → exit 172.236.193.64). The CLI needs root (own TUN + routes) → unusable on an unrooted phone. Android core = `libxvpn.so` (garbled gomobile, ~52 MB/ABI, x86_64 included) from the official APK (direct link: `https://xvpn.io/download/vpn-andorid?isAutoDownload=true&os=android` → z3d9.com, v208.6). Binding: standard gomobile `go.Seq` + `xvpnlib.GoApi` with one native `qqubxsebqu(int id,int ref,byte[])` and Java callback `bbr383vx6e(int,int,byte[])`; LE buffer (int32/int64/bool byte/len-prefixed bytes). Init: `Seq.setContext` → 0xaece102 [isTV] → 0xaece101 packageName → 0xaece079 → 0xaece0be processName → register callbacks. VpnService: register via 0xaece248/0xaece249 (Seq.incRef(service)); connect `l0("")` = 0xaece24b; disconnect `h`/`i`. Go→Java: 0xaece344 create TUN (mtu, routes, prefixes, dns → fd; address 172.21.0.1/31), 0xaece345 protected dial (udp/tcp → fd), 0xaece347 protect(fd). Anti-tamper unknown (strings encrypted) → next: emulator probe app.


### Round 38b — stronger home motion (still v1.5.4, unpublished)
- User: the ring light and background dots were hardly visible. PowerOrb: two comets (glow pass 10dp @30% + 4.5dp core + white hot line), 18dp head glow, 8 sparks with halos, breathing 7dp rim light. GoldBackdrop: 170 stars (0.8–2.6dp, alpha 0.4–0.95, deep twinkle, a third gold with radial glow, slow upward drift), shooting star every 4 s, stronger top glow. WorldPulse: bigger ripples, glowing city dots, stronger scan band.
- XVPN probe 1 (run 46120720884): the official libxvpn.so loads in our app with our go.Seq/xvpnlib.GoApi glue; init ids work, getters answer (location list 215 KB). The process then exits by itself ~7 s after start, without a crash log. Probe 2 records exit-info and tests start-up variants.

### Round 38 — XVPN probe 2 and CI blocker
- Probe-only diagnostic: prevent duplicate activity probe starts, skip speculative getters and connect immediately after initialization; log service registration and connect boundaries, collect Android process exit information and kill-related log lines. Network/IP checks no longer delay startup. These changes are not an integrated VPN feature.
- GitHub Actions runs 46120720918 and 46123527349 failed because GitHub reports recent account payment failures or that the spending limit needs increasing; the latest run never started any jobs. No 1.5.4 APK has been validated or published.


### Pending — public Telegram config sources
- Configs now normalizes public channel names, preview URLs, post URLs and tg resolve links. Private invites/internal links are rejected rather than misclassified. Extracts links from formatted text and hrefs, reads up to two older preview pages, keeps partial results on later-page failure, and explains the public-preview limitation in four locales. Unit cases added; no build or device test per user request.


### Pending — Argo stability follow-up
- User reports Argo still drops. No device logs available, so root cause is unconfirmed. Increased consecutive missed dual probes before relaunch from three to six; serialized recovery attempts with an atomic guard; cancel previous watcher on a new user connect; restore UI state when service reconnects after network loss; do not revive Argo when a different engine takes over; check for cancellation before a service reconnect restarts. No build or device test per user request.


### Pending — untested config selection
- A fetch followed by automatic testing previously used SMART, which intentionally rechecked stale working/dead entries. Now auto-test uses UNTESTED. Explicit untested mode also applies when keys are supplied; the visible untested filter uses the same delay/timestamp policy, and candidates are rechecked before testing. Cancellation is not stored as a failed result. Added unit cases; no build or test run at user request.
- Example public source t.me/mmaconfigs was reachable from the workspace (HTTP 200, 20 posts, 7 distinct supported vless/vmess links in the fetched preview); this is not a phone/network test. Telegram proxy links and NPV attachments are not V2Ray config URIs.


### Pending — new opening animation
- Rebuilt SplashScreen as a single finite Compose timeline with a star field, three orbiting light arcs, shield reveal and title; removed the simulated progress bar. IntroState lifecycle remains unchanged. No build, device or visual test was run per user request.


### Pending — hotspot sharing diagnostic
- LanRelay.sync and stop were callable concurrently from screen polling and LanSync; synchronize them to prevent racing bind/stop. Status now marks an absent relay as port-not-listening and advertises the intended relay port, not a possibly loopback-only engine port. PAC uses the relay port rather than silently switching to an unverified fallback. These are code-level fixes, not an end-to-end confirmation. Standard Android tethering does not transparently route client traffic through VpnService; this feature requires configuring the second device to use its proxy.
- Security follow-up unresolved: MmaXray's mixed inbound is loopback with no accounts, while LanRelay passes traffic through; the LAN UI can advertise a configured password, so authentication enforcement needs independent verification/fix before treating shared proxy as protected.

### Open — automatic initial discovery of five engines
- User requests network-specific initial discovery after installing or updating for Geph, Argo, Lantern, Psiphon and WARP. Existing Scout can measure these methods, but its quick pass omits cold Geph and WARP and the Lantern variant is not marked quick; a full pass may be long and some prepared profiles are isolated to Scout rather than installed into the engine. Launching it automatically and marking it successful would not fulfil the request. No automatic bootstrap was added; it still needs a bounded, resumable, non-disruptive implementation that actually persists useful engine-specific results, handles offline/missing cores, and does not override an active VPN.


### Pending — hotspot privacy and Scout admission race
- The LAN setup page was reachable without authentication and displayed the proxy password. It now instructs clients to obtain it from the host phone instead. Added a visible warning and corrected the password instructions in four locales: enforcement is unverified and a password must not be relied on for security. This removes one disclosure; it does not fix or prove authentication, prevent direct-listener bypass, or establish end-to-end hotspot connectivity. Use only a trusted network or turn sharing off. Free and no dedicated MMA server.
- Scout no longer calls the VPN pause routine without prior user approval if a VPN appears after admission; it aborts instead. This does not implement the requested five-engine automatic discovery.
- Argo recheck: a watcher can cancel itself when recovery starts a replacement watcher. A safe fix must also prevent an old recovery from superseding a newer user connect/disconnect. No device logs or end-to-end test available; cause of user drops remains unproven and no speculative fix was applied.
- Initial-discovery experiment was not retained: auto-downloading on-demand cores has shared store staging and cancellation concerns, first-run quick testing does not persist a usable profile for every engine, and starting it unattended can interfere with concurrent user actions. Full bounded, resumable, per-network/version provisioning remains open. No build or tests run.

### Pending — Argo watcher recovery
- Confirmed in code: recovering from inside a watcher called startWatch, which cancelled the watcher and its own recovery coroutine. Recovery now retains the existing watcher, uses the current live server after fallback, resets probe misses rather than exiting, and checks cancellation and ownership after network authentication. This addresses that code path, not a verified root cause of device disconnects; switching engines at service command boundaries and repeated recovery need device validation. No build/device tests.

### Pending — hotspot SOCKS relay
- Fixed HTTP absolute-form parsing that dropped a root query and mishandled IPv6 authorities; preserves raw path/query, rejects invalid ports/userinfo/fragments and encodes IPv6 as SOCKS5 ATYP 4. SOCKS-only bridge handshake now has a 15s timeout, cleared before the data pumps; failures close sockets and decrement counts. Added limited local LAN diagnostic events and pure parser cases. No build, test execution or phone-to-phone validation. This does not verify/fix relay authentication or direct-inbound bypass; Android tethering is not transparently routed through VpnService without extra handling.

### Pending — local diagnostic button
- Added a small log button to the hosted screens and full-screen modal host, with live refresh and copy. Engine sources available: Argo, Geph, WARP, Aether, Lantern, URnetwork, GitHub, FLUX, LAN and selected current error states. Shared tunnel and VPN-service logs are explicitly labelled and can be from another engine; these are not complete logcat or all native/child-process errors. FLUX and LAN get bounded in-memory buffers. Secret redaction is best effort and the user is warned to inspect before sharing. Four locales; no server or automatic upload. No build, tests or visual validation.

### Open — X-VPN and Turbo VPN integration feasibility
- Neither service was added to MMA. X-VPN's previously built separate probe loaded the core and obtained locations but exited before connecting; the revised probe has not run. Its official service terms grant a personal, non-sublicensable license and restrict modification/distribution and reverse engineering: https://xvpn.io/terms-service . The public Talaria protocol has an AGPL license but is not by itself a free X-VPN server/account or an authorized integration.
- Turbo VPN / Turbo VPN Lite by Innovative Connecting: https://turbovpn.com/terms-of-service limits its app/service license and restricts reverse engineering (subject to applicable law). A supported Android SDK or permission for embedding/reusing its free service has not been found or verified. The similarly named open-source TurboVPN repository is not evidence of an official SDK from Innovative Connecting. A working, licensed integration and device connection need to be established before showing a tile.
- No new probe, builds, CI run, or push were performed.


### Pending — broader app error diagnostics
- The existing on-screen log panel now reads bounded recent Android logcat and saved CrashReporter reports while open. Android 12+ requests an app UID filter; on all versions each threadtime row must also carry a matching numeric or Android account-form UID, with unparseable rows rejected. Older versions read and filter locally without trusting PID identity or elevated log access. Recent E/F threadtime lines get a separate section, plus the general app log and saved crashes. It does not request READ_LOGS, run as root, read other apps or upload the panel. Failed/unsupported reads are shown rather than silently reported as empty. Reads, filtering and redaction are off the UI thread with time and memory bounds, stopping with the panel. Redaction is best effort; logs may contain private details. Android buffers rotate, native/isolated/killed processes or events never logged can be missing; this cannot guarantee every error. Four locales and classification test added; no build, tests or device validation.


### Remove X-VPN experiment
- At the user's request, removed the standalone X-VPN probe and its GitHub Actions workflow. The main app had no X-VPN, Turbo VPN, or Hotspot Shield engine integrated. Historical research notes remain for traceability.


### Pending — optional public Telegram FakeTLS directory
- Adds an opt-in entry to the existing Telegram Proxy page, including before the Cloudflare account gate. It fetches bounded third-party GitHub directories (0xRadikal or SoliSpirit, with jsDelivr mirrors), filters and validates only hex FakeTLS MTProxy links, and lets the user explicitly open Telegram's add-proxy confirmation. No VPN-wide tunnel, automatic activation, arbitrary third-party Worker deployment or fake guarantee of domain fronting. Public proxy operators and directory hosts can see network metadata; reliability, anonymity and reachability on the user's network are unverified. Telegram may not support calls through MTProxy. The source's previous verification is not a device test. Parser tests and four locales added; no build or tests executed.
