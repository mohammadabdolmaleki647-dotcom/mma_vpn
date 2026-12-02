package com.mlmvpn.core.firewall

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Standalone, opt-in block-only VPN. It is not a filter for another VPN's traffic. */
object AppFirewall {
    private const val PREFS = "standalone_app_firewall"
    private const val PACKAGES = "blocked_packages"

    sealed class State {
        object Idle : State()
        object Starting : State()
        data class Active(val count: Int) : State()
        data class Error(val reason: String) : State()
    }
    internal val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState

    fun packages(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(PACKAGES, emptySet()).orEmpty().toSet()

    fun save(context: Context, packages: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(PACKAGES, (packages - context.packageName).toHashSet()).apply()
    }

    /** Refuse startup if another VPN is detected. Android has no atomic reservation across apps. */
    fun otherVpnActive(context: Context): Boolean {
        // An MMA VPN may be connecting before Android has published its VPN network.
        if (com.mlmvpn.scanner.MyVpnService.isRunning || com.mlmvpn.core.tunnel.TunnelStatus.isActive() ||
            com.mlmvpn.scanner.openvpn.OpenVpnRuntime.connection.value.active) return true
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        return try {
            cm.allNetworks.any { network -> cm.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
        } catch (_: Exception) { true }
    }
}
