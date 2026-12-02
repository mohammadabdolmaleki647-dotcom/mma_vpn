package com.mlmvpn.scanner.engines.mma

import android.content.Context
import android.content.Intent
import com.mlmvpn.scanner.MyVpnService
import com.mlmvpn.scanner.utils.LocalPort
import com.mlmvpn.scanner.utils.NetworkSettings
import com.mlmvpn.scanner.utils.SafeStart
import com.mlmvpn.scanner.utils.XrayJsonGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * The few things every MMA engine that runs a whole Xray config shares (Argo, Direct):
 * the two local inbounds the rest of the app expects, the hand-off to [MyVpnService] and the
 * wait for its CONNECTED phase. Same arrangement MLM VPN's own Argo engine used (1.2.49).
 */
object MmaXray {

    /** `mixed` on the user's local port (SOCKS+HTTP) and `http` on port+10000 for the status probes. */
    fun inbounds(ctx: Context): JSONArray {
        val port = LocalPort.get(ctx)
        return JSONArray()
            .put(JSONObject()
                .put("tag", "socks").put("port", port).put("listen", "127.0.0.1").put("protocol", "mixed")
                .put("settings", JSONObject().put("auth", "noauth").put("udp", true))
                .put("sniffing", JSONObject().put("enabled", true).put("destOverride", JSONArray().put("http").put("tls"))))
            .put(JSONObject()
                .put("tag", "http").put("port", port + 10000).put("listen", "127.0.0.1").put("protocol", "http"))
    }

    /**
     * A whole config around [proxy] (tag "proxy"): DoH through the tunnel, private ranges direct,
     * QUIC refused the way the rest of the app refuses it so apps fall back to TCP at once.
     */
    fun wrap(ctx: Context, remarks: String, proxy: JSONObject, extraOutbounds: List<JSONObject> = emptyList(),
             dohThroughProxy: Boolean = true, refuseQuic: Boolean = true): String {
        val root = JSONObject().put("remarks", remarks).put("log", JSONObject().put("loglevel", "warning"))
        root.put("inbounds", inbounds(ctx))
        val quic = if (refuseQuic) XrayJsonGenerator.quicRefusalOutbound() else null
        val outs = JSONArray().put(proxy)
        extraOutbounds.forEach { outs.put(it) }
        outs.put(JSONObject().put("tag", "direct").put("protocol", "freedom"))
        outs.put(JSONObject().put("tag", "dns-out").put("protocol", "dns"))
        outs.put(JSONObject().put("tag", "blocked").put("protocol", "blackhole"))
        quic?.let { outs.put(it) }
        root.put("outbounds", outs)
        root.put("dns", JSONObject()
            .put("tag", "mma-dns")
            .put("servers", JSONArray()
                .put(JSONObject().put("address", "https://8.8.8.8/dns-query"))
                .put(JSONObject().put("address", "https://1.1.1.1/dns-query")))
            .put("queryStrategy", "UseIPv4"))
        val rules = JSONArray()
            .put(JSONObject().put("type", "field").put("port", "53").put("outboundTag", "dns-out"))
            .put(JSONObject().put("type", "field").put("inboundTag", JSONArray().put("mma-dns"))
                .put("outboundTag", if (dohThroughProxy) "proxy" else "direct"))
            .put(JSONObject().put("type", "field").put("ip", JSONArray().put("geoip:private")).put("outboundTag", "direct"))
        if (quic != null) rules.put(JSONObject().put("type", "field").put("network", "udp").put("port", "443")
            .put("outboundTag", quic.optString("tag", "blocked")))
        root.put("routing", JSONObject().put("domainStrategy", "AsIs").put("rules", rules))
        if (quic != null) XrayJsonGenerator.addQuicRefusalPolicyTo(root)
        return root.toString()
    }

    /** Start [config] under [nodeId]; true once the service says CONNECTED (within [timeoutMs]). */
    suspend fun launch(ctx: Context, config: String, nodeId: String, proxyMode: Boolean = false, timeoutMs: Long = 25_000): Boolean {
        val app = ctx.applicationContext
        val intent = Intent(app, MyVpnService::class.java)
            .putExtra("NODE_URI", config)
            .putExtra("MTU_PROFILE", NetworkSettings.Method.V2RAY.id)
            .putExtra("NODE_ID", nodeId)
            .putExtra("PROXY_MODE", proxyMode)
            .putExtra("LOCAL_PORT", LocalPort.getString(app))
        val seq = MyVpnService.connectSeqFlow.value
        if (!SafeStart.service(app, intent)) {
            com.mlmvpn.scanner.engines.gst.GstLog.w("MmaXray", "$nodeId: the VPN service could not be started")
            return false
        }
        // Only an answer to THIS command counts: a FAILED left standing by the previous attempt
        // used to end the wait at once (a slow main thread takes more than the old 600 ms grace
        // to deliver the command), so every later technique / server "failed" without running.
        val phase = withTimeoutOrNull(timeoutMs) {
            kotlinx.coroutines.flow.combine(MyVpnService.connectSeqFlow, MyVpnService.connectionPhaseFlow, MyVpnService.connectedNodeIdFlow) { s, p, id -> Triple(s, p, id) }
                .first { (s, p, id) ->
                    s != seq && ((p == MyVpnService.Phase.CONNECTED && id == nodeId) || p == MyVpnService.Phase.FAILED)
                }.second
        }
        if (phase != MyVpnService.Phase.CONNECTED) {
            com.mlmvpn.scanner.engines.gst.GstLog.w("MmaXray", "$nodeId: tunnel not up (${phase ?: "timeout ${timeoutMs / 1000}s"})")
        }
        return phase == MyVpnService.Phase.CONNECTED
    }

    /** True when a plain HTTP request gets through the running tunnel (its HTTP inbound). */
    suspend fun probe(ctx: Context, url: String = "http://cp.cloudflare.com/generate_204", timeoutMs: Int = 10_000): Boolean =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val proxy = java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", LocalPort.get(ctx) + 10000))
                val c = java.net.URL(url).openConnection(proxy) as java.net.HttpURLConnection
                c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.useCaches = false
                try { c.responseCode in 200..399 } finally { c.disconnect() }
            }.getOrDefault(false)
        }

    fun isOurs(nodeId: String): Boolean =
        MyVpnService.connectedNodeIdFlow.value == nodeId && MyVpnService.connectionPhaseFlow.value != MyVpnService.Phase.IDLE

    fun stop(ctx: Context, nodeId: String) {
        if (MyVpnService.connectedNodeIdFlow.value == nodeId) {
            SafeStart.service(ctx.applicationContext, Intent(ctx.applicationContext, MyVpnService::class.java).apply { action = "STOP" })
        }
    }
}
