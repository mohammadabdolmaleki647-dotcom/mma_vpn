# MMA — Android

A multi-engine VPN for restrictive networks: Xray/V2Ray, WARP / MASQUE (Aether), WireGuard,
AmneziaWG, Hysteria2, Psiphon, Tor + bridges, OpenVPN, Geph, Lantern, URnetwork, **Argo**,
**Direct (serverless SNI fragmenting)**, a **DNS tunnel**, **Sarab** (a signed multi-carrier
profile with per-network racing, failover and self-update) and more, with a clean-IP scanner,
self-hosted Cloudflare panels, adaptive engines (MAE, FLUX, Scout) and **smart connect that
remembers what works on each network**.

**MMA is a modified version of [MLM VPN](https://github.com/mlmvpn/mlmvpn_android) by
[mlmvpn](https://github.com/mlmvpn)**, licensed GPLv3 (see `LICENSE`, including its §7
attribution term). Changes: the Gereh messenger and the store were removed and the app was
renamed, and Argo/Direct (from MLM VPN 1.2.49), a DNS tunnel, stronger Hysteria2 and per-network
smart connect (1.1), and Sarab, widgets and Scout for the new engines (1.2) were added — see
[MMA_CHANGES.md](MMA_CHANGES.md).

## Build

**Full step-by-step guide (Persian, one responsive page): [docs/BUILD_GUIDE.html](docs/BUILD_GUIDE.html).**

**Easiest: GitHub Actions.** Push this repo to GitHub and run the `build` workflow
(`.github/workflows/build.yml`): it builds/collects the cores and uploads the APK as an
artifact. For release signing add the secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
`KEY_ALIAS`, `KEY_PASSWORD`.

Locally: Android Studio (JDK 17), Android SDK 36, Gradle 8.13.

1. Put the prebuilt cores in place — **[BINARIES.md](BINARIES.md)**. `libv2ray.aar` and the
   repackaged Psiphon `.aar` are required to compile; each engine `.so` is optional.
2. `./gradlew assembleRelease` (or Build ▸ Generate APKs in Android Studio).
   Output: `app/build/outputs/apk/release/mma-1.4.0-<abi>-release.apk`.
3. Sign it with your own key (Build ▸ Generate Signed APK).

Building from a filtered network: Google's Maven and Gradle's servers must be reachable — turn
on a VPN on the PC, or uncomment the SOCKS proxy lines in `gradle.properties`.

## Layout

| Folder | What it is |
|---|---|
| `app/` | The app (Kotlin, Jetpack Compose) |
| `worker-src/` | Sources of the Cloudflare Workers the app deploys to *your* account |
| `third_party/` | Upstream sources/patch notes for OpenVPN, URnetwork, Windscribe, Psiphon |
| `scripts/` | Build helpers (OpenVPN, tunnel JNI, Aether/Geph installers, tests) |
| `docs/` | `BUILD_GUIDE.html`, `SARAB.md`, `WHITELIST_BYPASS.md`, `CLOUDFLARE.md`, `BALE.md`, `WARTIME_METHODS_RESEARCH.md`, original README |
| `tools/sarab/` | Sarab server setup and profile signer |
| `.github/workflows/` | CI: cores + APK |
