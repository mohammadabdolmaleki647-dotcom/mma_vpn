# MMA — prebuilt binaries / باینری‌های آماده

The upstream repository published **no** `.so`, `.aar` or `.dat` files. MLM VPN downloaded most
engines at run time through its store; MMA has no store, so **an engine works only if its file is
inside the APK**. Missing ones do not crash the app: the screen shows
"The «…» engine is not in this build".

مخزن اصلی هیچ فایل `.so` یا `.aar` منتشر نکرده بود و بیشتر موتورها را استور در زمان اجرا دانلود
می‌کرد. MMA استور ندارد؛ پس هر موتوری فقط وقتی کار می‌کند که فایلش داخل APK باشد. نبودن یک موتور
برنامه را کرش نمی‌دهد؛ فقط پیام «این موتور در این نسخه نیست» نشان داده می‌شود.

Put `.so` files in `app/src/main/jniLibs/arm64-v8a/` and `app/src/main/jniLibs/armeabi-v7a/`.
Put `.aar` files in `app/libs/`.

## Required to compile / لازم برای کامپایل

| File | Where | Source |
|---|---|---|
| `libv2ray.aar` | `app/libs/` | Xray core for Android — `2dust/AndroidLibXrayLite` releases (the same one v2rayNG uses) |
| `psiphontunnel-2.0.39-ns.aar` | `app/libs/` | Psiphon's `ca.psiphon.aar` 2.0.39 (Psiphon-Labs), **repackaged**: `python scripts/repackage-psiphon-aar.py` — see `third_party/README.md` |

Without these two the Kotlin code does not compile (Xray `libv2ray.*` and `ca.psiphon.*` classes).

## Engines (optional, one per feature) / موتورها (اختیاری)

| Library | Used by | How to get it |
|---|---|---|
| `libtun2socks.so` | Psiphon / Tor / the VPN layer (JNI) | in the official APK, or build `src/main/cpp` (badvpn) with the NDK |
| `libtun2proxy.so` | Shadowsocks-style / several engines (JNI) | in the official APK; upstream `tun2proxy/tun2proxy` |
| `librstaspoof.so` | SNI / «Emergency 3» engine (exec) | in the official APK |
| `libaether.so` | WARP, Aether screen, NAT64, Scout (exec) | CI `fetched-cores`: CluvexStudio/Aether **v2.4.0** release (sha256 pinned); updatable in «آپدیت» |
| `libtor.so` | Tor (exec) | tor 0.4.9.11 (NDK r26d, Android 8+), from mlmvpn/mlmvpn_android commit 87961aa (git-LFS oid sha256 6da94506… arm64 / 7b572ccc… armv7); published to the store as `tor` r1 |
| `libobfs4proxy.so` | Tor bridges: obfs4, snowflake, webtunnel (exec) | Tor Project's `lyrebird`, cross-compiled with Go for android/arm64 + arm |
| `libgeph.so` | Geph (exec) | `node scripts/install-geph-binary.js` (takes it from Geph's own signed APK) |
| `liblantern.so` | Lantern (exec, **store only — not in the APK**, 80 MB) | CHAKCAAD/AETHONE **v1.0.3** `lanternsidecar` (AGPL-3.0; adapted from mbm110/MSN-GUARD), taken unmodified from AETHONE's signed release APKs (sha256 ddc052ba… arm64 / df7dbc2b… v7a): getlantern/radiance `v0.0.0-20261121161923-0c920c73b969`, lantern-box v0.0.240, sing-box v1.14.2, Go 1.26.10, NDK r26d, Android 10+. Rebuild: AETHONE `scripts/build_lantern.sh`. Store package `lantern` r1 (`on_demand`), downloaded from the Lantern page or «آپدیت». Source of the AGPL work: https://github.com/CHAKCAAD/AETHONE |
| `liburnetwork.so` | URnetwork (exec) | `third_party/urnetwork-core/build.sh` (Go) |
| `libbale.so` | Bale-Meet tunnel (exec) | CI step in `.github/workflows/build.yml` (`BALE_REF`, kulikov0/whitelist-bypass-iran `headless/bale-joiner`), or `sh build-headless.sh` from that repo — see `docs/BALE.md` |
| `libbrook.so` | Brook proxy client (exec: local SOCKS5, TCP/WSS/QUIC) | CI step in `.github/workflows/build.yml` (`BROOK_REF`, txthinking/brook built from `./cli/brook`) |
| `libhysteria1.so` | Hysteria 1 client (exec: local SOCKS5; writes its own JSON config) | CI step in `.github/workflows/build.yml` (`HYSTERIA1_REF = v1.3.5`, built from `./app/cmd/` with `-tags=gpl` on a Go 1.20 step — quic-go v0.34 caps Go at 1.20) |
| `libhysteria2.so` | Hysteria 2 client (exec: local SOCKS5; JSON `{server, auth, tls, obfs, socks5}`) | CI step in `.github/workflows/build.yml` (`HYSTERIA2_REF`, HyNetworks/hysteria built from `./app` on its own Go 1.26 step — go.work pins 1.26) |
| `libsingbox.so` | sing-box universal client (exec: local SOCKS; runs the user's own JSON config with a injected SOCKS inbound) | CI step in `.github/workflows/build.yml` (`SINGBOX_REF = v1.14.4`, SagerNet/sing-box built from `./cmd/sing-box` on the Go 1.26 step, before the Go 1.20 hysteria1 step) |
| `libmieru.so` | Mieru client (exec: local SOCKS5; installs config via `mieru replace config`) | CI step in `.github/workflows/build.yml` (`MIERU_REF`, enfein/mieru `./cmd/mieru`) |
| `libtuic.so` | TUIC v5 client (exec: local SOCKS5; JSON `relay`+`local` config) | CI job `tuic` in `.github/workflows/build.yml` (`TUIC_REF = tuic-client-1.0.0` tag — master is spec-only — built with cargo-ndk, like tun2proxy) |
| `libjuicity.so` | Juicity client (exec: local SOCKS5; JSON `{listen, server, uuid, password, …}`) | CI step in `.github/workflows/build.yml` (`JUICITY_REF`, juicity/juicity `./cmd/client`, Go 1.24 zone) |
| `libshadowtls.so` | ShadowTLS client (exec: local relay; SS data layer via Xray) | CI job `shadowtls` in `.github/workflows/build.yml` (`SHADOWTLS_REF = master`, ihciah/shadow-tls with cargo-ndk, 16 KB pages) |
| `libanytls.so` | AnyTLS client (exec: local SOCKS5; single-node `anytls://` URI) | CI step in `.github/workflows/build.yml` (`ANYTLS_REF`, NiuStar/anytls-go `./cmd/client`, Go 1.24 zone) |
| `libssh.so` | SSH tunnel — our own `ssh -D` equivalent (exec: local SOCKS5 over one SSH session) | built from `third_party/mma-ssh` in the go-cores CI step (Go + `golang.org/x/crypto/ssh`, TOFU host-key pinning) |
| `libwsproxy.so` | Windscribe (JNI) | `third_party/windscribe/` (see its README / PROXY.md) |
| `libmlmopenvpn.so` | OpenVPN (JNI) | `scripts/build-openvpn.ps1` (openvpn3, pinned in `third_party/openvpn3/source-lock.json`); the build in the APK from 1.4.3 is MLM's own, from mlmvpn/mlmvpn_android (git-LFS oid 2cd755e8… arm64 / 04692137… armv7), store package `openvpn` |
| `libtunnelcore.so` + `libtunneljni.so` | Tunnel core: MASQUE / WireGuard / WARP-on-WARP, Scout tunnel adapter (JNI) | CI `tunnel-core`: ZethRise/Aethery `core/aether` library build (soname libtunnelcore.so) + `src/main/cpp/tunnel_jni.cpp` |
| `libmhrv_rs.so` | Google Apps Script relay («Emergency 2», GST) (JNI) | `therealaleph` mhrv-rs (Rust, `cargo ndk`); the build in the APK from 1.4.3 is MLM's, from mlmvpn/mlmvpn_android (the last tree before c56b89f), store package `gst` |

Also shipped inside the official v1.2.49 APK (copy them as they are): `libam.so`, `libam-quick.so`,
`libhev-socks5-tunnel.so`, `liblanguage_id_l2c_jni.so`. The obsolete `libmlmdirect.so` is excluded from new APKs: Direct is implemented using Xray. The old signed online store may still offer its historical binary; retiring it publicly requires a separately signed catalog update.

## Fastest path / سریع‌ترین راه

1. Download the official `mlmvpn-1.2.49-universal-release.apk` (it is a zip).
2. Copy everything under `lib/arm64-v8a/` and `lib/armeabi-v7a/` into the matching
   `app/src/main/jniLibs/<abi>/` folder.
3. Add `libv2ray.aar` and the repackaged Psiphon `.aar` to `app/libs/`.
4. Add the store-only engines from the table above (Aether, Tor, lyrebird, Geph, …) for the
   features you want.

Data files `geoip.dat` / `geosite.dat` for Xray routing are in the official APK's `assets/`;
copy them into `app/src/main/assets/` if your `libv2ray.aar` does not carry them.


## From 1.4.3: the store catalog is the lock

Every native library outside the AARs reaches the APK through `app/src/main/assets/store/catalog.json`:
the apk job lays jniLibs out from it (`tools/store/layout_cores.py`, both digests checked), after this
run's own builds -- which stay as artifacts, as candidates. A core changes only by being published
(`tools/store/publish_cores.py --from <dir with abi/lib.so>`), which uploads it gzip'd to the public
`mahdima7999/mma-releases` release `store`, raises its `rev`, signs the catalog with the MMA store key
(minisign; secret outside the repo) and writes it both to the public repo (`store/catalog.json`, what
phones read) and to the assets file above (commit it). Phones take it at once from «آپدیت»; the next
APK carries the same rev.
