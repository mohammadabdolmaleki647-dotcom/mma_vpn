package com.mlmvpn.scanner.utils

import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Whitelist-window scanner (MMA, "Lab"): under a whitelist, some address+only-one-SNI pairs are
 * open while everything else on the same address is dropped. The documented example from the
 * May-2026 shutdown: Cloudflare's `104.19.229.21` answered ONLY for `hcaptcha.com`
 * (bol-van/zapret#2142). This probes exactly that: TCP + a TLS ClientHello carrying a chosen
 * SNI, trusting nothing -- success means "the filter let these bytes through", which is the
 * window; the certificate is never checked because the point is the filter, not the site.
 */
object WhiteWindow {

    data class Candidate(val ip: String, val sni: String, val note: String = "") {
        override fun toString() = "$ip · $sni"
    }

    enum class Verdict { OPEN, REFUSED, TIMEOUT, ERROR }

    /** One documented pair, plus the shape of the list users extend from the screen. */
    val WELL_KNOWN: List<Candidate> = listOf(
        Candidate("104.19.229.21", "hcaptcha.com", "قطعی خرداد ۱۴۰۵ — فقط این SNI باز بود"),
    )

    /** `ip sni [note...]` lines -> candidates. Pure; the screen feeds it the text field. */
    fun parseCandidates(text: String): List<Candidate> = text.lineSequence()
        .map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = line.split(Regex("\\s+"))
            val ip = parts.getOrNull(0) ?: return@mapNotNull null
            val sni = parts.getOrNull(1) ?: return@mapNotNull null
            if (!ip.matches(Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$"))) return@mapNotNull null
            if (!sni.contains('.')) return@mapNotNull null
            Candidate(ip, sni, parts.drop(2).joinToString(" "))
        }.toList()

    /** Connect + TLS handshake to [ip]:443 with [sni] as the server name. Never verifies the cert. */
    fun probe(candidate: Candidate, timeoutMs: Int = 5000): Verdict {
        val ctx = runCatching {
            SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(object : javax.net.ssl.X509TrustManager {
                    override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, auth: String?) {}
                    override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, auth: String?) {}
                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
                }), java.security.SecureRandom())
            }
        }.getOrNull() ?: return Verdict.ERROR
        return try {
            Socket().use { raw ->
                raw.connect(InetSocketAddress(candidate.ip, 443), timeoutMs)
                raw.soTimeout = timeoutMs
                val tls = ctx.socketFactory.createSocket(raw, candidate.ip, 443, true) as SSLSocket
                tls.use { s ->
                    s.sslParameters = s.sslParameters.apply {
                        serverNames = listOf(SNIHostName(candidate.sni))
                    }
                    s.startHandshake()
                }
                Verdict.OPEN
            }
        } catch (e: java.net.SocketTimeoutException) {
            Verdict.TIMEOUT
        } catch (e: java.net.ConnectException) {
            Verdict.REFUSED
        } catch (e: javax.net.ssl.SSLException) {
            // A completed handshake that then fails on OUR terms is still a window; a reset
            // mid-ClientHello is the filter. SSLHandshakeException after startHandshake with a
            // completed flight reads as REFUSED.
            Verdict.REFUSED
        } catch (e: Exception) {
            Verdict.ERROR
        }
    }

    /** The pairs that opened, in order. Pure. */
    fun openWindows(results: List<Pair<Candidate, Verdict>>): List<Candidate> =
        results.filter { it.second == Verdict.OPEN }.map { it.first }

    /** A one-line summary for the screen. Pure. */
    fun summarize(results: List<Pair<Candidate, Verdict>>): String {
        if (results.isEmpty()) return "—"
        val open = openWindows(results).size
        val timeout = results.count { it.second == Verdict.TIMEOUT }
        val refused = results.count { it.second == Verdict.REFUSED }
        return "باز: $open · بسته: $refused · سکوت: $timeout"
    }
}
