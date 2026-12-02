package com.mlmvpn.scanner.engines.i2p

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Read-only I2P text fetch through a separately running, user-controlled HTTP proxy.
 * There is no direct connection, proxy fallback, cookie jar, automatic redirect or router here. */
object I2pReader {
    private const val MAX_BYTES = 128 * 1024
    private val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    data class Result(val status: Int = 0, val contentType: String = "", val text: String = "", val error: String? = null)

    fun allowedUrl(input: String): HttpUrl? {
        if (input.length > 2048) return null
        val url = input.trim().toHttpUrlOrNull() ?: return null
        if (url.scheme !in setOf("http", "https") || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.fragment != null || !url.host.endsWith(".i2p") || url.host.length <= 4) return null
        return url
    }

    suspend fun fetch(input: String, port: Int): Result {
        val url = allowedUrl(input) ?: return Result(error = "invalid_url")
        if (port !in 1..65535) return Result(error = "invalid_port")
        val client = OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(loopback, port)))
            // Only the loopback proxy can be resolved by this client. If a target ever needs
            // local DNS instead of the HTTP proxy, fail rather than leak its .i2p name.
            .dns { name -> if (name == "127.0.0.1") listOf(loopback) else throw UnknownHostException("direct DNS disabled") }
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS)
            .build()
        val call = client.newCall(Request.Builder().url(url).get().build())
        return suspendCancellableCoroutine { continuation ->
            fun finish(result: Result) {
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdown()
                if (continuation.isActive) continuation.resume(result)
            }
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = finish(Result(error = "proxy_or_network"))
                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use responseScope@ { r ->
                            if (r.code in 300..399) return@responseScope Result(status = r.code, error = "redirect")
                            val body = r.body ?: return@responseScope Result(status = r.code, error = "empty")
                            val type = body.contentType()?.let { "${it.type}/${it.subtype}" } ?: "text/plain"
                            if (type !in setOf("text/plain", "text/html")) return@responseScope Result(status = r.code, error = "unsupported_type")
                            if (body.contentLength() > MAX_BYTES) return@responseScope Result(status = r.code, error = "too_large")
                            val bytes = ByteArrayOutputStream()
                            body.byteStream().use { stream ->
                                val buffer = ByteArray(4096)
                                while (true) {
                                    val n = stream.read(buffer)
                                    if (n < 0) break
                                    if (bytes.size() + n > MAX_BYTES) return@responseScope Result(status = r.code, error = "too_large")
                                    bytes.write(buffer, 0, n)
                                }
                            }
                            val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
                            Result(status = r.code, contentType = type, text = bytes.toByteArray().toString(charset))
                        }
                    } catch (_: Exception) { Result(error = "proxy_or_network") }
                    finish(result)
                }
            })
        }
    }
}
