package com.mlmvpn.scanner.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The device test's handle on the app (Round 31): `adb shell am broadcast` connects a method the
 * way holding its planet does, disconnects, and prints the state to logcat (tag MMATEST), so every
 * method can be tried on a real Android in CI without touching the screen.
 *
 * The receiver is declared with `android:permission="android.permission.DUMP"`: only the shell
 * (adb) and the system hold that, so no installed app can drive it.
 */
class TestHook : BroadcastReceiver() {

    companion object {
        const val TAG = "MMATEST"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                when (intent.action) {
                    "com.mlmvpn.scanner.TEST_CONNECT" -> {
                        val method = intent.getStringExtra("method").orEmpty()
                        Log.i(TAG, "connect $method")
                        // What the consent dialog does on a phone: makes this app the prepared VPN.
                        // With ACTIVATE_VPN allowed (device-test.sh) it returns null and switches
                        // silently; without it every tun this app builds comes back null.
                        val consent = runCatching { android.net.VpnService.prepare(app) }.getOrNull()
                        Log.i(TAG, "vpn consent ${if (consent == null) "granted" else "MISSING"}")
                        com.mlmvpn.scanner.widget.WidgetConnectService.start(app, method, null)
                    }
                    "com.mlmvpn.scanner.TEST_DISCONNECT" -> {
                        Log.i(TAG, "disconnect")
                        runCatching { com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine.disconnectAsync(app) }
                        runCatching { com.mlmvpn.scanner.engines.direct.DirectEngine.disconnectAsync(app) }
                        com.mlmvpn.scanner.widget.WidgetConnect.disconnect(app)
                    }
                    "com.mlmvpn.scanner.TEST_STATUS" -> {
                        val c = runCatching { com.mlmvpn.scanner.widget.WidgetLive.now(app) }.getOrNull()
                        val ip = if (c?.up == true) kotlinx.coroutines.withTimeoutOrNull(8_000) {
                            IpEcho.currentIp(app).getOrNull()
                        } else null
                        val counts = com.mlmvpn.scanner.data.SessionTraffic.count
                        val hy = runCatching { com.mlmvpn.scanner.engines.hysteria2.Hysteria2Engine.state.value.javaClass.simpleName }.getOrNull()
                        val direct = runCatching { com.mlmvpn.scanner.engines.direct.DirectEngine.state.value.javaClass.simpleName }.getOrNull()
                        // Whether the system really has a VPN network up (the key icon), not only an
                        // app-side "connected": an exit IP read through the core's own HTTP inbound
                        // looks the same with or without a tun.
                        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
                        val vpnUp = runCatching {
                            cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true }
                        }.getOrDefault(false)
                        Log.i(TAG, "status vpn=$vpnUp method=${c?.method} phase=${c?.phase} xray=${com.mlmvpn.scanner.MyVpnService.connectionPhaseFlow.value}" +
                            " node=${com.mlmvpn.scanner.MyVpnService.connectedNodeIdFlow.value}" +
                            " tunnel=${com.mlmvpn.scanner.ui.tunnel.TunnelController.state.value.stage}" +
                            " hy2=$hy direct=$direct ip=${ip ?: "-"} rx=${counts?.rx ?: 0} tx=${counts?.tx ?: 0}")
                    }
                    "com.mlmvpn.scanner.TEST_CONFIGS" -> {
                        // «کانفیگز»: fetch every default source and test a round. It takes minutes,
                        // longer than a receiver may hold its broadcast, so it runs on its own and
                        // reports when done (tag MMATEST, "configs total=").
                        val hub = com.mlmvpn.scanner.engines.configs.ConfigsHub
                        hub.init(app)
                        Log.i(TAG, "configs refresh")
                        val job = hub.refreshAsync(test = true)
                        scope.launch {
                            job?.join()
                            val items = hub.items.value
                            val kinds = com.mlmvpn.scanner.engines.configs.ConfigsHub.Kind.entries.joinToString(" ") { k ->
                                "${k.name}=${items.count { it.kind == k }}/${items.count { it.kind == k && it.working }}"
                            }
                            Log.i(TAG, "configs total=${items.size} working=${items.count { it.working }} dead=${items.count { it.dead }} $kinds " +
                                "sources=" + hub.sources.value.joinToString(",") { "${it.label}:${if (it.lastError == null) it.lastCount.toString() else "x"}" })
                        }
                    }
                    "com.mlmvpn.scanner.TEST_LOG" -> {
                        // The in-app log, line by line, for the CI artifact.
                        com.mlmvpn.scanner.engines.gst.GstLog.dump().lineSequence().forEach { Log.i("$TAG-LOG", it) }
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "hook failed: ${e.javaClass.simpleName} ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
