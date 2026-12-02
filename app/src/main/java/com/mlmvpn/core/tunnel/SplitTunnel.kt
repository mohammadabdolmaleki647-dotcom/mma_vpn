package com.mlmvpn.core.tunnel

import android.content.Context
import android.net.VpnService
import android.util.Log

/**
 * The ONE place the app-layer split tunnel is applied to a VPN builder.
 *
 * Before this file the same question was answered four times: MyVpnService hand-rolled it
 * from raw `vpn_routing_prefs`, OpenVPN and the kittoku terminal each had a near-copy over
 * `SplitTunnelSettings` + `appsFor`, and `TunnelVpnService` had a fourth with logging. One
 * store already existed (`vpn_routing_prefs`, see [SplitTunnelSettings]); what was missing
 * was one *policy*: which packages get `addAllowedApplication` / `addDisallowedApplication`
 * for a given mode, with Smart Iran in the same spot everywhere and the same fallback when
 * an «only these apps» list names nothing installed.
 *
 * The two call shapes differ only in where the VPN app itself sits:
 *
 *  - `selfInside = false` — the Xray path: the core's own sockets to the server must not
 *    loop back into its own tun, so this package is always left out.
 *  - `selfInside = true` — OpenVPN / the tunnel terminal: they stay inside deliberately
 *    (the connection check rides the tunnel, LAN sharing uses the local port).
 *
 * Policy, for every mode (Smart Iran on or off — [SmartIranRoute] no-ops when off):
 *
 *  - INCLUDE: the user's list minus the Iranian apps the route leaves outside; if nothing
 *    valid is left, Android would tunnel the WHOLE device, so fall back to "everything
 *    minus Iranian apps" (self out when it must be) — the same fallback MyVpnService and
 *    TunnelVpnService already had, now everywhere.
 *  - EXCLUDE: the user's list is left out, then the remaining Iranian apps, then self if
 *    it belongs outside.
 *  - ALL: only the Iranian apps (and self when it belongs outside).
 *
 * The layer-2 address exclusions ([SmartIranRoute.excludeIranRoutes] / `routeAllV4`) are a
 * separate concern and stay at each service — they depend on how that service builds routes.
 */
object SplitTunnel {

    private const val TAG = "SplitTunnel"

    /** Apply the app layer to [builder] from the one shared store. */
    fun applyAppLayer(ctx: Context, builder: VpnService.Builder, selfInside: Boolean) {
        val settings = SplitTunnelSettings(ctx)
        val mode = settings.mode()
        val userApps = settings.packages() - ctx.packageName
        val (apps, iranian) = SmartIranRoute.appsFor(ctx, mode, userApps)

        when (mode) {
            SplitTunnelSettings.Mode.INCLUDE -> {
                var added = 0
                apps.forEach { pkg ->
                    try {
                        builder.addAllowedApplication(pkg)
                        added++
                    } catch (e: Exception) {
                        Log.w(TAG, "split tunnel skipped missing app: $pkg")
                    }
                }
                if (added > 0) {
                    if (selfInside) runCatching { builder.addAllowedApplication(ctx.packageName) }
                } else {
                    // No allowed app means Android tunnels every app — take the sane fallback.
                    Log.i(TAG, "INCLUDE list empty or uninstalled; whole device tunnels (minus Iranian apps)")
                    if (!selfInside) runCatching { builder.addDisallowedApplication(ctx.packageName) }
                    SmartIranRoute.excludeApps(ctx, builder, SplitTunnelSettings.Mode.ALL)
                }
            }
            SplitTunnelSettings.Mode.EXCLUDE -> {
                apps.forEach { runCatching { builder.addDisallowedApplication(it) } }
                if (!selfInside) runCatching { builder.addDisallowedApplication(ctx.packageName) }
                iranian.forEach { runCatching { builder.addDisallowedApplication(it) } }
            }
            SplitTunnelSettings.Mode.ALL -> {
                if (!selfInside) runCatching { builder.addDisallowedApplication(ctx.packageName) }
                iranian.forEach { runCatching { builder.addDisallowedApplication(it) } }
            }
        }
    }
}
