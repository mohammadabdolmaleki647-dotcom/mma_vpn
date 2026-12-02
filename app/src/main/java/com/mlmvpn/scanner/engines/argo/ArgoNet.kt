package com.mlmvpn.scanner.engines.argo

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Network half of Argo (MMA rewrite of 1.2.49 `ArgoNet`): the auth exchange and plain fetches. */
object ArgoNet {

    data class Auth(
        val ok: Boolean,
        val ms: Long,
        val code: Int = 0,
        /** The server is not (or no longer) an Argo server: don't retry it soon. */
        val fatal: Boolean = false,
        val error: String = "",
        val info: ArgoProtocol.SessionInfo? = null,
    )

    private const val BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36"

    private val base: OkHttpClient by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    }

    /**
     * Authenticate against [host]:[port]. [connectIp] = dial this address instead of resolving the
     * name (a clean Cloudflare IP for a falcon). The server's clock is learnt from its Date header
     * and the request is retried once with that offset when it was refused.
     */
    fun authenticate(host: String, port: Int, connectIp: String, protocol: String, timeoutMs: Long = 9_000, clockOffsetSec: Long = 0, retried: Boolean = false): Auth {
        val start = System.currentTimeMillis()
        val req = ArgoProtocol.authRequest(protocol, clockOffsetSec = clockOffsetSec)
        val b = base.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 2_000, TimeUnit.MILLISECONDS)
        if (connectIp.isNotBlank()) b.dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                if (hostname.equals(host, true)) listOf(InetAddress.getByName(connectIp.trim('[', ']'))) else Dns.SYSTEM.lookup(hostname)
        })
        val url = "https://$host${if (port != 443) ":$port" else ""}/"
        val request = Request.Builder().url(url)
            .header("Authorization", req.header)
            .header("User-Agent", ArgoProtocol.USER_AGENT)
            .header("Accept", "*/*")
            .build()
        return try {
            b.build().newCall(request).execute().use { resp ->
                val ms = System.currentTimeMillis() - start
                val code = resp.code
                if (code in 200..299) {
                    val body = resp.body?.string().orEmpty().take(65_536).trim()
                    try {
                        Auth(true, ms, code, info = ArgoProtocol.openAnswer(req, body, clockOffsetSec))
                    } catch (e: Throwable) {
                        Auth(false, ms, code, fatal = true, error = "پاسخ سرور باز نشد — این دامنه سرور آرگو نیست")
                    }
                } else {
                    // A refused request with a skewed phone clock: retry once on the server's time.
                    if ((code == 401 || code == 403) && !retried) {
                        val skew = serverSkewSec(resp.header("Date"))
                        if (skew != null && kotlin.math.abs(skew) > 30) {
                            return authenticate(host, port, connectIp, protocol, timeoutMs, skew, retried = true)
                        }
                    }
                    val down = code == 521 || code == 522 || code == 523 || code == 530
                    val why = when {
                        down -> "سرور پشت این دامنه خاموش است یا دامنه دیگر به آرگو اشاره نمی‌کند"
                        code == 403 || code == 401 -> "سرور درخواست را نپذیرفت"
                        code == 404 -> "این دامنه سرور آرگو نیست"
                        else -> "پاسخ نامعتبر"
                    }
                    Auth(false, ms, code, fatal = down || code == 404, error = "$why (کد $code)")
                }
            }
        } catch (t: Throwable) {
            val ms = System.currentTimeMillis() - start
            when {
                connectIp.isNotBlank() && (t is SSLPeerUnverifiedException || (t is SSLException && t.message.orEmpty().contains("certificate", true))) ->
                    Auth(false, ms, fatal = true, error = "این دامنه دیگر پشت کلادفلر نیست")
                t is UnknownHostException -> Auth(false, ms, fatal = true, error = "دامنه دیگر وجود ندارد")
                t is ConnectException -> Auth(false, ms, error = "اتصال رد شد")
                t is SocketTimeoutException || t is InterruptedIOException -> Auth(false, ms, error = "بی‌پاسخ (مهلت تمام شد)")
                t is IOException && t.message.orEmpty().contains("reset", true) -> Auth(false, ms, error = "اتصال در میانه قطع شد (احتمالاً فیلتر)")
                else -> Auth(false, ms, error = t.message ?: "خطای شبکه")
            }
        }
    }

    /**
     * The open session's keep-alive: the same `GET /` as the handshake, carrying a sealed
     * `"request":"ping"` session header. Returns the HTTP code, or -1 when nothing answered.
     * Best effort -- the caller only logs it.
     */
    fun ping(host: String, port: Int, connectIp: String, s: ArgoProtocol.SessionInfo, timeoutMs: Long = 8_000): Int = try {
        val b = base.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 2_000, TimeUnit.MILLISECONDS)
        if (connectIp.isNotBlank()) b.dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                if (hostname.equals(host, true)) listOf(InetAddress.getByName(connectIp.trim('[', ']'))) else Dns.SYSTEM.lookup(hostname)
        })
        val url = "https://$host${if (port != 443) ":$port" else ""}/"
        val request = Request.Builder().url(url)
            .header("Authorization", ArgoProtocol.sessionHeader("ping", s))
            .header("User-Agent", ArgoProtocol.USER_AGENT)
            .header("Accept", "*/*")
            .build()
        b.build().newCall(request).execute().use { it.code }
    } catch (t: Throwable) {
        -1
    }

    private fun serverSkewSec(date: String?): Long? = runCatching {
        val f = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        (f.parse(date!!)!!.time - System.currentTimeMillis()) / 1000
    }.getOrNull()

    /** GET [url] (through [proxy] when given). Returns (HTTP code, body) -- (0, "") on failure. */
    fun fetchText(url: String, proxy: Proxy? = null, timeoutMs: Long = 25_000, maxBytes: Long = 8_000_000): Pair<Int, String> = try {
        val c = base.newBuilder()
            .followRedirects(true).followSslRedirects(true)
            .proxy(proxy ?: Proxy.NO_PROXY)
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 5_000, TimeUnit.MILLISECONDS)
            .build()
        c.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()).execute().use { r ->
            val src = r.body?.source()
            val text = if (src == null) "" else {
                src.request(maxBytes)
                src.buffer.readUtf8(minOf(src.buffer.size, maxBytes))
            }
            r.code to text
        }
    } catch (t: Throwable) {
        0 to ""
    }

    /** TLS handshake time to [ip]:443 presenting [sni], or -1. Used to find clean Cloudflare edges for falcons. */
    fun tlsHandshakeMs(ip: String, sni: String, timeoutMs: Int = 3_000): Long = try {
        val start = System.nanoTime()
        val raw = java.net.Socket()
        raw.connect(InetSocketAddress(ip, 443), timeoutMs)
        raw.soTimeout = timeoutMs
        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, sni, 443, true) as SSLSocket
        s.sslParameters = s.sslParameters.apply { serverNames = listOf(SNIHostName(sni)) }
        s.use { it.startHandshake() }
        (System.nanoTime() - start) / 1_000_000
    } catch (t: Throwable) {
        -1
    }
}
