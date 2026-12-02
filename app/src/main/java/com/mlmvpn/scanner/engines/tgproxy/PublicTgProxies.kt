package com.mlmvpn.scanner.engines.tgproxy

import android.content.Context
import com.mlmvpn.scanner.update.UpdateNet
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** Third-party public FakeTLS links: no auto-connect, no health or trust claim. */
object PublicTgProxies {
    data class Entry(val host: String, val port: Int, val secret: String, val cover: String)
    private const val MAX_BYTES = 256 * 1024L
    private const val MAX_ENTRIES = 30
    private val sources = listOf(
        "https://raw.githubusercontent.com/0xRadikal/Free-Telegram-Proxy/main/faketls/tg.txt",
        "https://cdn.jsdelivr.net/gh/0xRadikal/Free-Telegram-Proxy@main/faketls/tg.txt",
        "https://raw.githubusercontent.com/SoliSpirit/mtproto/master/verified.txt",
        "https://cdn.jsdelivr.net/gh/SoliSpirit/mtproto@master/verified.txt",
    )
    private val label = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")
    private fun publicHost(host: String): Boolean {
        if (host.length > 253 || host.length < 4 || host.endsWith('.')) return false
        val parts = host.split('.')
        if (parts.size < 2 || parts.any { !label.matches(it) }) return false
        if (parts.all { it.all(Char::isDigit) }) {
            if (parts.size != 4) return false
            val n = parts.map { it.toIntOrNull() ?: return false }
            if (n.any { it !in 0..255 }) return false
            return n[0] in 1..223 && n[0] != 10 && n[0] != 127 &&
                !(n[0] == 100 && n[1] in 64..127) && !(n[0] == 169 && n[1] == 254) &&
                !(n[0] == 172 && n[1] in 16..31) && !(n[0] == 192 && n[1] == 168)
        }
        return parts.last().length >= 2 && parts.last().any(Char::isLetter) &&
            parts.last() !in setOf("local", "localhost", "lan", "internal", "home", "test", "invalid", "example")
    }

    fun parse(text: String): List<Entry> {
        val unique = LinkedHashMap<String, Entry>()
        for (line in text.lineSequence().take(4000)) {
            if (unique.size >= MAX_ENTRIES) break
            val item = parseLine(line.trim()) ?: continue
            unique.putIfAbsent("${item.host}:${item.port}:${item.secret}", item)
        }
        return unique.values.toList()
    }

    private fun parseLine(line: String): Entry? = runCatching {
        if (line.length !in 1..2048) return null
        val uri = URI(line)
        val isTg = uri.scheme.equals("tg", true) && uri.host.equals("proxy", true) && uri.path.orEmpty().isEmpty()
        val isWeb = uri.scheme.equals("https", true) && uri.host.equals("t.me", true) && uri.path == "/proxy"
        if ((!isTg && !isWeb) || uri.userInfo != null || uri.port != -1 || uri.fragment != null) return null
        val params = LinkedHashMap<String, String>()
        for (pair in uri.rawQuery.orEmpty().split('&')) {
            val n = pair.indexOf('=')
            if (n < 1) return null
            val key = URLDecoder.decode(pair.substring(0, n), "UTF-8")
            val value = URLDecoder.decode(pair.substring(n + 1), "UTF-8")
            if (key !in setOf("server", "port", "secret") || params.put(key, value) != null) return null
        }
        val host = params["server"]?.lowercase(Locale.ROOT) ?: return null
        if (!publicHost(host)) return null
        val port = params["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val secret = params["secret"]?.lowercase(Locale.ROOT) ?: return null
        if (!secret.startsWith("ee") || secret.length !in 40..540 || secret.length % 2 != 0 || !secret.all { it in '0'..'9' || it in 'a'..'f' }) return null
        val bytes = secret.substring(34).chunked(2).map { it.toInt(16) }
        if (bytes.any { it !in 33..126 }) return null
        val cover = bytes.map(Int::toChar).joinToString("").lowercase(Locale.ROOT)
        if (!publicHost(cover) || cover.all { it.isDigit() || it == '.' }) return null
        Entry(host, port, secret, cover)
    }.getOrNull()

    /** On IO only. This is a directory fetch, not a reachability test. */
    fun fetch(context: Context): List<Entry> {
        val client = UpdateNet.client(context.applicationContext, 8, 12).newBuilder()
            .followRedirects(false).followSslRedirects(false).build()
        var foundReadableFeed = false
        for (url in sources) {
            val result = runCatching {
                client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val source = response.body?.source() ?: return@use null
                    source.request(MAX_BYTES + 1)
                    if (source.buffer.size > MAX_BYTES) return@use null
                    parse(source.readUtf8())
                }
            }.getOrNull()
            if (result != null) {
                foundReadableFeed = true
                if (result.isNotEmpty()) return result
            }
        }
        if (foundReadableFeed) return emptyList()
        throw IllegalStateException("public proxy feed unavailable")
    }
}
