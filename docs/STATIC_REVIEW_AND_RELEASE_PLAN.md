# Static review and deferred build plan

The user requested code work and three reviews, with no tests, emulator, device run, build or release now. The diagnostic workflow is manual-only while this work is paused. A manual release build later is not a public release: publication remains a separate deliberate action.

## Three targeted static review passes

These are focused reviews of the changed integrations and their boundaries, not a line-by-line security audit of the whole inherited app or of every upstream library. They provide no runtime or build assurance.

1. **Service and lifecycle pass.** Reviewed Conduit, I2P, Ouinet, standalone firewall, process isolation, stop paths, packet sampling and VPN consent/handoff. Corrected firewall cleanup when establishing the TUN succeeds but later setup fails. Bounded the dedicated Conduit process's teardown on service destruction. Earlier revisions added Ouinet and I2P termination watchdogs, atomic bootstrap copies and I2P failure persistence (later changed to synchronous persistence in the fatal callback). Android lifecycle and native shutdown are unverified without running them. I2P's loopback proxy remains unauthenticated, its port check is not atomic, and the firewall is not an always-on or leak-proof filter.
2. **Network and UI pass.** Reviewed SOCKS/HTTP CONNECT bridge, authenticated local endpoints, Direct DoH/fallback configuration, I2P and Ouinet readers' URL/response limits, Psiphon probes, and the local physical-network web probe. Bounded Psiphon throughput reads to the requested per-stream byte count and sanitized a tun2proxy shutdown exception log to avoid printing a potential credential-bearing message. Direct DoH is not system-wide; the web probe is not OONI; I2P/Ouinet are restricted readers; PowerTunnel is TCP-oriented and its runtime behavior, local authentication, DNS leakage and bypass effectiveness remain unverified. Loopback is not an OS isolation boundary.
3. **Build, release and source pass.** Reviewed the Gradle integration, Android manifest and dedicated processes, release signing and version setup, pinned i2pd/Ouinet/Conduit inputs, store staging/retired binaries, and the public source-distribution checklist. Disabled automatic publication on tag push; the signed private artifact must be checked before a separate manual release. Removed automatic diagnostic builds on branch push to honor the user's six-hour deferral. Legacy native binary provenance, complete corresponding source/notices, sensitive-data review and matching the previous signer remain blockers to public distribution; see `SOURCE_DISTRIBUTION_AUDIT.md`.

The last successful diagnostic debug compile without tests was for `0f49350`. Later code changes have **not** been compiled. Syntax-only inspection parsed the four changed Python helper files and the store JSON; `git diff --check` checks whitespace only. None of these is an Android build or a runtime test.

## Scope and known gaps

The current code is not equivalent to every named upstream product: the OONI-inspired probe has no control vantage point or OONI engine; the firewall does not combine with another VPN and packet observation is not PCAPdroid; the Ouinet and I2P integrations are limited readers, not full browsers or device-wide VPNs; the unofficial Conduit integration has not established broker compatibility; and PowerTunnel is experimental, not a verified censorship bypass. These are substantive limitations, not just untested claims.

## After the user returns after six hours

1. Confirm GitHub Actions artifact quota has been recalculated. If still exhausted, do not repeatedly launch builds; resolve storage/quota first.
2. Compile the exact final commit privately, with no tests/lint and no emulator: manual diagnostic first if useful, then `build.yml` with `use_official_apk=true`, `run_tests=false` and `x86_test=false`. Do not dispatch device workflows. If compilation fails, fix errors and re-review changes; do not represent an incomplete run as a successful release.
3. Verify every APK's actual version code, expected ARM ABI, SHA-256 and signing certificate against v1.5.4. Never expose signing credentials.
4. Resolve or replace/remove unclear binary origins without misleading about removed features; verify all applicable licenses, source, modifications and dependency notices. Review the **actual** final source archive for sensitive data. Do not assume a baseline secret scan or generic upstream source proves this complete.
5. Only when the above is complete, publish APK(s) and their verified corresponding source/notices in this public repository. Keep the original working repository private. The user can then inspect the build on their phone; none of the features should be described as device-tested.

## Additional build-readiness inspection

- A pinned public v1.5.4 armeabi-v7a APK was downloaded as a reference; its SHA-256 matched the public release asset metadata. The certificate in its APK v2 signing block matched the public certificate extracted from the locally held release keystore (SHA-256 `cdd0285f884f521e363b910351837a215a92d8532e3caca83bbef4bd796ada85`). This comparison alone did not cryptographically verify that APK's signature and does not prove the GitHub secrets contain the same keystore.
- The future private workflow now checks the certificate in the CI keystore, checks staging integrity and uses Android `apksigner`/`aapt`, plus APK ZIP inspection, on all three final APKs before upload. These gates have been reviewed statically, **not run**; a deliberately rotated signing key would require a separately reviewed update to the pinned fingerprint.
- Xray, raw Psiphon, and the upstream MLM 1.2.49 APK are now SHA-256 pinned, in addition to the existing i2pd, Ouinet and store checks. A configured mirror must serve exactly the pinned APK bytes. Hashes protect input integrity, not provenance/license completeness.
- The i2pd fatal callback now persists its failure synchronously before returning because upstream may exit immediately after the callback; native stop remains deferred to another worker. This may perform disk I/O on the fatal-callback thread and remains unverified at runtime.
- Actual upstream license texts for Ouinet's three referenced source submodules were added as a precaution. Presence or absence of those modules in the AAR and the complete set of third-party notices and corresponding source still need verification.
- This round used static source inspection, JSON/XML/YAML/Python parsing and shell syntax checks only. No Android compilation, emulator or unit tests were executed. Parsing checks cannot establish Gradle, R8, signature-verifier or Android runtime success.
