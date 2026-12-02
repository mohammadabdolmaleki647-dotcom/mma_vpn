package com.mlmvpn.core.tunnel

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** A user-initiated HTTPS check via Psiphon's local SOCKS proxy, not a TUN or leak test. */
object PsiphonPathProbe {
    private const val URL = "https://www.cloudflare.com/cdn-cgi/trace"

    suspend fun check(port: Int): Long? = withContext(Dispatchers.IO) {
        if (port !in 1..65535) return@withContext null
        try {
            val client = OkHttpClient.Builder()
                .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)))
                .connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
                .callTimeout(12, TimeUnit.SECONDS).followRedirects(false)
                .retryOnConnectionFailure(false).build()
            val started = System.nanoTime()
            client.newCall(Request.Builder().url(URL).get().build()).execute().use { response ->
                if (response.code != 200) return@withContext null
                val body = response.body ?: return@withContext null
                val firstByte = body.byteStream().read()
                if (firstByte < 0) return@withContext null
                (System.nanoTime() - started) / 1_000_000
            }
        } catch (_: Exception) { null }
    }
}
