# MMA 1.5.5: binary distribution evidence

This is a limited static provenance review, not a device or functional test and not a legal opinion. It does not establish complete corresponding source or compliance for the whole APK.

## Examined

- The private 1.5.5 arm64 APK produced by run `46825968010`; SHA-256 `b6a4ecf0520f038bec424a199712f39b032886ea440eacca08cef1204247182b`. The release gate checked package identity, ABI sets, version codes and APK signatures for all three APKs; the input gate checked 35 catalog ABI entries. No unit or device tests were run.
- The private build commit `8ddc9b8091ce161c8ce4cc87cbb2062b2b43ebe8` differs from public source commit `dc8ae5c0c6fb5ebea98cd4ab37feef4137ce6042` only in `.github/workflows/build.yml`; the private workflow builds on one runner and saves the resulting APKs in a private draft. Do not claim it is the unmodified public workflow.
- Static extraction from the actual arm64 APK found 30 native libraries. Catalog entries in that APK matched their pinned binary hashes. Hash identity does **not** establish a right to redistribute, exact corresponding source, build reproducibility or functional correctness.

## Concrete findings

- **RSTA**: the arm64 `librstaspoof.so` SHA-256 is `7648735bfea95f398ad03685eb8a8d5a07de9ea5466124c8763fe1f075219fdd`, exactly the same bytes as the library extracted from the official MLM VPN 1.2.49 reference APK. Go build metadata names `command-line-arguments`, not a source revision. The upstream RSTA repository https://github.com/rstagit/rstaspoof at commit `b64486d43ceeda0acf43a3da1c8cc3ca3cb430f5` contains public source with similar behavior, but has no explicit license file and has not been proved to be the exact source for this binary. Further provenance and rights information from the relevant copyright holders, or a properly licensed compatible replacement/removal, is needed before confidently distributing it. Removing it disables Emergency 3's local SNI front and affects other paths that use that front; adding it again through the online store would not resolve the distribution issue.
- **Lyrebird**: arm64 `libobfs4proxy.so` SHA-256 `1068411ffc22d91260bd5d6be46028e4a13d13f15ac6e7d1ffe1291188e11102` contains Go build metadata naming revision `59ac7e400c384773f5584dbe366516ad04a33d9f` and `vcs.modified=false`. This is strong provenance evidence, not independently reproduced binary identity or a complete dependency-license audit.
- **Hysteria 2**: arm64 `libhysteria2.so` reports revision `7040c16752192e1ba72ee251005809a6bd9c9fd6` and `vcs.modified=true`; the reported revision alone does not identify the modifications or exact corresponding source.
- **URnetwork**: arm64 `liburnetwork.so` reports revision `1f625f0524cca64976e298f74c6aa9f11f245592` and `vcs.modified=true`; the reported revision alone does not identify the modifications or exact corresponding source.
- The previously retired `libmlmdirect.so` is absent from this APK. This does not clear the other native components, AARs, transitive dependencies, notices or corresponding-source questions.

**Decision:** the present evidence is insufficient to declare the APK ready for public distribution. This does not prove a copyright violation or that removal is legally inevitable. Establish provenance and permissions where applicable, supply corresponding sources and notices, or replace/remove unsupported components. Any change to APK contents requires a new build and signing verification. Runtime compatibility remains unverified because testing was not authorized.
