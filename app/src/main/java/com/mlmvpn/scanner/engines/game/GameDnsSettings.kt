package com.mlmvpn.scanner.engines.game

import android.content.Context
import android.net.Network
import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/** User-selected resolvers are untrusted. Fetching a list never selects or applies one. */
object GameDnsSettings {
    private const val PREFS = "game_dns_sources"
    private const val SELECTED = "selected_ipv4"
    const val GITHUB = GameDnsSourceCatalog.GITHUB
    const val TELEGRAM = GameDnsSourceCatalog.TELEGRAM
    private val ips = Regex("(?<![0-9.])(?:[0-9]{1,3}\\.){3}[0-9]{1,3}(?![0-9.])")
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun validIp(s: String): Boolean {
        val p = s.split('.')
        if (p.size != 4 || p.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } || (it.toIntOrNull() ?: -1) !in 0..255 || (it.length > 1 && it.startsWith("0")) }) return false
        val n = p.map { it.toInt() }
        return n[0] !in listOf(0, 127) && n[0] < 224 && !(n[0] == 169 && n[1] == 254)
    }
    fun selected(c: Context): String? = prefs(c).getString(SELECTED, null)?.takeIf(::validIp)
    fun select(c: Context, ip: String?) { prefs(c).edit().apply { if (ip == null) remove(SELECTED) else if (validIp(ip)) putString(SELECTED, ip) }.apply() }
    @Synchronized
    fun sources(c: Context): List<String> {
        val p = prefs(c)
        val legacy = p.getString("sources", null)?.let { raw -> runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { a.optString(it).takeIf { url -> url.isNotBlank() && validSource(url) } }.distinct()
        }.getOrNull() }
        if (!p.getBoolean("source_catalog_v2", false)) {
            val merged = GameDnsSourceCatalog.migrate(legacy)
            p.edit().putString("sources", JSONArray(merged).toString()).putBoolean("source_catalog_v2", true).apply()
            return merged
        }
        return legacy.orEmpty().take(GameDnsSourceCatalog.MAX_SOURCES)
    }
    @Synchronized
    fun addSource(c: Context, url: String): Boolean {
        if (!validSource(url)) return false
        val all = (sources(c) + url).distinct().take(GameDnsSourceCatalog.MAX_SOURCES)
        prefs(c).edit().putString("sources", JSONArray(all).toString()).apply()
        return url in all
    }
    @Synchronized
    fun removeSource(c: Context, url: String) { prefs(c).edit().putString("sources", JSONArray(sources(c).filterNot { it == url }).toString()).apply() }

    private fun validSource(url: String): Boolean = try {
        val u = java.net.URI(url)
        u.scheme == "https" && u.userInfo == null && u.port == -1 && u.fragment == null &&
            (u.host == "raw.githubusercontent.com" || (u.host == "t.me" && u.path.startsWith("/s/")))
    } catch (_: Exception) { false }
    data class Candidate(val ip: String, val source: String)
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    suspend fun fetch(source: String): List<Candidate> = withContext(Dispatchers.IO) {
        if (!validSource(source)) return@withContext emptyList()
        try {
            client.newCall(Request.Builder().url(source).build()).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body ?: return@withContext emptyList()
                if (body.contentLength() > 262144) return@withContext emptyList()
                val bytes = body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (out.size() <= 262144) {
                        val count = input.read(buf)
                        if (count < 0) break
                        out.write(buf, 0, count)
                    }
                    out.toByteArray()
                }
                if (bytes.size > 262144) return@withContext emptyList()
                val text = bytes.toString(Charsets.UTF_8)
                // Never scrape every IP on a Telegram page: proxy posts and image URLs are not DNS lists.
                val plain = if (source.startsWith("https://t.me/")) {
                    val posts = Regex("(?s)<div class=\"tgme_widget_message_text[^>]*>(.*?)</div>")
                    posts.findAll(text).map { Html.fromHtml(it.groupValues[1], Html.FROM_HTML_MODE_LEGACY).toString() }
                        .filter { Regex("(?i)dns|دی[‌ ]?ان[‌ ]?اس").containsMatchIn(it) }.joinToString("\n")
                } else text
                ips.findAll(plain).map { it.value }.filter(::validIp).distinct().take(100).map { Candidate(it, source) }.toList()
            }
        } catch (_: Exception) { emptyList() }
    }
    /** UDP DNS query latency, not ICMP ping and not in-game RTT. */
    suspend fun measure(ip: String, network: Network?): Long? = withContext(Dispatchers.IO) {
        if (!validIp(ip) || network == null) return@withContext null
        try {
            DatagramSocket().use { socket ->
                network.bindSocket(socket)
                socket.connect(InetSocketAddress(ip, 53))
                socket.soTimeout = 2500
                val query = DnsRaceTester.buildDnsQuery("example.com")
                val id = SecureRandom().nextInt(65536)
                query[0] = (id shr 8).toByte(); query[1] = id.toByte()
                val start = System.nanoTime()
                socket.send(DatagramPacket(query, query.size))
                val data = ByteArray(2048)
                val response = DatagramPacket(data, data.size)
                socket.receive(response)
                if (response.length < 12 || data[0] != query[0] || data[1] != query[1] ||
                    (data[2].toInt() and 0x80) == 0 || (data[3].toInt() and 15) != 0 ||
                    DnsRaceTester.parseDnsResponse(data, response.length) == null) return@withContext null
                (System.nanoTime() - start) / 1_000_000
            }
        } catch (_: Exception) { null }
    }
}
