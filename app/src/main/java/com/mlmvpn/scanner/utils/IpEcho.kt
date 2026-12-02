package com.mlmvpn.scanner.utils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

/**
 * «آی‌پی من چیست؟» — ask an echo service for the exit IP *through the currently running
 * tunnel*, so the answer belongs to the layer the user actually left through.
 *
 * Every MMA session (the chain and every engine's own Xray) exposes the same mixed inbound
 * on `LocalPort.get` (see `MmaXray.inbounds`), and its routing sends that inbound's traffic
 * to the session's proxy outbound — so dialing `127.0.0.1:LocalPort` with a SOCKS proxy
 * answers with whatever exit is live right now. If no session is up, the connect fails and
 * the caller shows the error; we never fall back to the direct path, because a direct answer
 * would be a lie about the tunnel.
 */
object IpEcho {

    private val ENDPOINTS = listOf(
        "http://api.ipify.org",
        "http://ipv4.icanhazip.com",
    )

    /** The exit IP as seen by the echo service, via the live tunnel's SOCKS inbound. */
    suspend fun currentIp(context: Context): Result<String> = withContext(Dispatchers.IO) {
        val port = com.mlmvpn.scanner.utils.LocalPort.get(context)
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
        var lastError: Exception? = null
        for (endpoint in ENDPOINTS) {
            try {
                val conn = URL(endpoint).openConnection(proxy) as HttpURLConnection
                conn.connectTimeout = 5_000
                conn.readTimeout = 5_000
                conn.instanceFollowRedirects = true
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val ip = body.trim().substringBefore('\n').trim()
                if (ip.isNotEmpty() && ip.length <= 45) return@withContext Result.success(ip)
            } catch (e: Exception) {
                lastError = e
            }
        }
        Result.failure(lastError ?: IllegalStateException("no answer"))
    }

    /** Parse helper kept for the JSON shape of some echo services (and tests). */
    fun ipFromJson(raw: String): String? = runCatching {
        JSONObject(raw).getString("ip").trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
}
