# PowerTunnel integration — opt-in experimental mode

PowerTunnel, LibertyTunnel and the TCP-only local bridge are included in the app source set.
The VPN and user-facing activity require explicit user action and VPN consent; they are not
started automatically. UDP/QUIC, final DNS encryption, persistent kill switch and anti-leak
behavior are not guaranteed. Only older diagnostic builds have been observed in an emulator;
the current release configuration has not been exercised on a device. Licenses are retained
in this directory and bundled in assets. No new device or unit tests are to be run under the
user's latest instruction. Three final source reviews remain outstanding.

- PowerTunnel v2.5.2: https://github.com/krlvm/PowerTunnel/tree/7dff06e74ea65befe618adc845c8a4cfb3d9985a
  - Git commit `7dff06e74ea65befe618adc845c8a4cfb3d9985a`.
  - Downloaded codeload ZIP SHA-256 `dcd82795e1068949838457ea720cbed0eb284f0c2785c94ccdab0b1ef6c44413` (recorded locally; not an upstream signature).
  - Only `core`, `sdk`, and `littleproxy` main Java sources, README and LICENSE copied. MMA subsequently modified `ClientToProxyConnection.java` to suppress raw request and proxy-authorization debug logs.
- LibertyTunnel v1.0.8: https://github.com/krlvm/LibertyTunnel/tree/d0ce47d184956ee1e14dde78d9693e6565d22a7a
  - Git commit `d0ce47d184956ee1e14dde78d9693e6565d22a7a`.
  - Downloaded codeload ZIP SHA-256 `426767de09099b3bec5a7bfbb2233ec30d2d030c061f7956bd3d833cb45f605f` (recorded locally; not an upstream signature).
  - Only main Java sources/resources, README and LICENSE copied without modifications.

- LittleProxy 2.0.5 sources: https://repo.maven.apache.org/maven2/xyz/rogfam/littleproxy/2.0.5/littleproxy-2.0.5-sources.jar, SHA-256 `a1b7b4b1e13c58e8a9bf6f3cd4aa1da22746f91ebe3ebcd28e13798de2d6f57e` (locally recorded, not a signature). Of 44 Java files, five were omitted in favor of PowerTunnel's patched versions; `DnsSecServerResolver.java` is omitted. `DefaultHttpProxyServer.java` is modified, with notice, to reject the DNSSEC option instead of invoking that resolver. The other files were originally unmodified; MMA subsequently modified `ProxyConnection.java` to suppress logging raw HTTP messages. LICENSE is included. The proxy does not provide DNSSEC validation.

Both projects state GPL-3.0-or-later; the patched LittleProxy sources retain their Apache-2.0 notices. Before redistribution, audit the complete source and dependency notices and license obligations; inclusion here is not legal advice or proof of compliance.

## Integration blockers to resolve

1. The upstream PowerTunnel Android app ships a fat core jar and a dex-only LibertyTunnel plugin jar. The fat jar includes Gson, Netty, Bouncy Castle and other classes; MMA already declares Gson. Directly adding it can cause duplicate classes, and dynamic dex loading has a separate trust and lifecycle surface.
2. The source fork replaces classes provided by LittleProxy 2.0.5 and Netty (including `io.netty.handler.codec.http.HttpMethod`) and contains a `java.nio.charset.StandardCharsets` compatibility shim. The staged module selects the patched LittleProxy sources, omits the Java shim, and defines a filtered Netty jar task that removes the original HttpMethod and nested classes. Static source-path inspection found no duplicate source paths, and diagnostic app builds have succeeded. **This is not proof of a conflict-free runtime dependency graph.** Other app libraries can still bring Netty/Bouncy Castle, and PowerTunnel's weakened HttpMethod validation affects any Netty consumer in the same application classpath. The old pinned Netty and Bouncy Castle versions and all license notices require security/compatibility review before release; newer versions may not be binary compatible with the patch.
3. PowerTunnel provides HTTP proxying, whereas MMA's existing TUN engine expects SOCKS5 and Psiphon's special UDP gateway. The SOCKS-to-HTTP CONNECT adapter is used by the opt-in experimental VPN mode in normal builds. CI 46733320585 observed a separate Chrome process load an HTTPS page on an API 34 x86_64 emulator while the diagnostic VPN was active. This is limited observational evidence, not proof of all routing, no leaks, UDP support or censorship circumvention. Deliberate UDP/DNS behavior (or another appropriate VPN architecture) is still required; routing HTTP only is not a whole-device integration. Prevent loops and handle existing VPN conflicts.
4. The opt-in foreground VPN service starts local-only HTTP and SOCKS listeners with ephemeral ports, no MITM or downloaded plugin, and serializes stop/cleanup on a worker. Its concurrency, failure paths, Android foreground-service restrictions and localhost exposure need more review. Listeners remain reachable on loopback by other apps, but the staged code now requires fresh in-memory authentication on both SOCKS5 and HTTP; that protection has not yet been verified on-device. The UI discloses the TCP and privacy limits; supported Android ABIs, SDK levels and runtime behavior remain unverified in the current release configuration.
5. After implementation, perform the requested three final static review rounds. The staged code has since been compiled in diagnostic CI; runtime behavior still needs device verification.

## Staged VPN path and native-host IPC

A draft VPN service is in `app-integration/PowerTunnelVpnService.kt`; the source set, merged manifest entry and activity are included in normal builds as an opt-in experimental mode. It requests an IPv4 TUN, excludes the app UID, and reports only that routing was requested. CI run 46733320585 additionally observed a separate Chrome process display an HTTPS page while the VPN was active and the UI return to Off after stop. It did not independently verify rejection of unauthorized proxy clients, DNS privacy, leak resistance, UDP or filtering circumvention.

The main app now contains `PowerTun2proxyHostService` in a dedicated `:power_tun` process and the single-use `PowerTun2proxySession` client. The base host accepts optional replies for worker launch/exit and an owner-scoped stop token. Legacy callers do not have to supply the new fields. The opt-in VPN uses this transport. The diagnostic version was observed on an emulator; that observation does not verify the current release build. Accepted means a native thread was launched, not that tun2proxy initialized or packets can flow. Callers must close the TUN and session on unexpected exit, including if the callback arrives before start returns.

The planned route is TUN → tun2proxy (`--dns virtual`) → local SOCKS CONNECT adapter → PowerTunnel HTTP proxy → direct origin. Virtual DNS maps queries to synthetic addresses and forwards domain names to the proxy; final destination lookup is still system DNS by the proxy, not encrypted DNS. Source reference: https://github.com/tun2proxy/tun2proxy. UDP ASSOCIATE is rejected by the adapter, so applications relying on UDP/QUIC may fail or use TCP fallback; it is not a complete UDP transport. IPv6, Android Private DNS/DoH, and leak behavior require device verification; claims of a leak-proof VPN are not justified.

To avoid loops, the VPN builder excludes MMA's UID and aborts if it cannot do so. The UI requires explicit consent, checks for other VPNs and discloses the limitations; Android offers no atomic protection against races during VPN takeover. These paths need final review.

## Local listener authentication change (staged)

The experimental adapter now generates independent 256-bit random hex username/password
values for the SOCKS and HTTP listeners. The SOCKS bridge requires RFC 1929 password
authentication and uses the HTTP listener credentials in CONNECT requests. The pinned
tun2proxy release documents `socks5://user:pass@host:port`; its runtime interaction with
negative authentication checks have not produced a conclusive result. The upstream `ClientToProxyConnection.java` and
`ProxyConnection.java` have small MMA privacy modifications to avoid raw-message and
Proxy-Authorization debug logs. Secrets remain in app memory and the internal Binder
command; local proxies are not OS-isolated and this is not a proof against local attacks.
The standalone proxy service is not registered; only the explicitly activated VPN uses
the authenticated listeners. No claim is made that they protect against every local attack.
