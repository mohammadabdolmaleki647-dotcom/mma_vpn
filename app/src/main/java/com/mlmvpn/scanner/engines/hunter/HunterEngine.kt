package com.mlmvpn.scanner.engines.hunter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64
import java.util.concurrent.TimeUnit

/**
 * Config hunter (MMA): point it at Telegram channels/groups, raw pages or subscription URLs --
 * it fetches them, pulls every node link out, and the screen puts the harvest in front of
 * `IranProfileTester` (a real core per config, YouTube as the judge).
 *
 * Telegram is read through the PUBLIC preview pages (`t.me/s/<name>`): no account, no API key,
 * and a private channel simply has no preview -- the source reports that instead of pretending.
 * Everything here except [fetch] is pure and unit-tested.
 */
object HunterEngine {

    /** Where the source list is kept between visits. */
    const val PREFS = "mma_hunter"
    const val KEY_SOURCES = "sources"

    /**
     * The schemes [VpnConfig.parseUri] accepts, longest first. Not http(s): those are the
     * pages and subscriptions that CONTAIN links, and matching them would harvest the web.
     */
    private val LINK = Regex("""(?<![A-Za-z0-9])(?:vless|vmess|trojan|hysteria2|hy2|ss)://[^\s<>"'\\]+""")

    /** Public usernames and links to a channel or a particular public post. Private invites
     * and internal /c/ links cannot be read without a Telegram account. */
    fun telegramName(raw: String): String? {
        val s = raw.trim().removePrefix("«").removeSuffix("»").trim()
        val name = when {
            s.startsWith("@") -> s.drop(1)
            Regex("^[A-Za-z][A-Za-z0-9_]{3,63}$").matches(s) -> s
            else -> {
                val withScheme = if (s.contains("://")) s else "https://$s"
                val uri = runCatching { java.net.URI(withScheme) }.getOrNull() ?: return null
                when {
                    uri.scheme.equals("tg", true) && uri.host.equals("resolve", true) ->
                        uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("domain=") }?.substringAfter('=')
                    uri.host?.lowercase() in setOf("t.me", "www.t.me", "telegram.me", "www.telegram.me") -> {
                        val parts = uri.path.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
                        val i = if (parts.firstOrNull().equals("s", true)) 1 else 0
                        val candidate = parts.getOrNull(i)
                        val tail = parts.drop(i + 1)
                        if (tail.size > 1 || (tail.isNotEmpty() && tail[0].toLongOrNull() == null)) null else candidate
                    }
                    else -> null
                }
            }
        } ?: return null
        return name.takeIf {
            Regex("^[A-Za-z][A-Za-z0-9_]{3,63}$").matches(it) &&
                it.lowercase() !in setOf("joinchat", "proxy", "share", "addstickers", "addemoji", "socks", "c", "iv")
        }
    }

    /** Telegram sources use the public web preview; normal URLs remain unchanged. */
    fun normalizeSource(raw: String): List<String> {
        val s = raw.trim().removePrefix("«").removeSuffix("»").trim()
        if (s.isEmpty() || s.startsWith("#")) return emptyList()
        telegramName(s)?.let { return listOf("https://t.me/s/$it") }
        // Do not accidentally fetch an invite/private Telegram link as a generic URL.
        val host = runCatching { java.net.URI(if (s.contains("://")) s else "https://$s").host?.lowercase() }.getOrNull()
        if (host in setOf("t.me", "www.t.me", "telegram.me", "www.telegram.me") || s.startsWith("tg://", true)) return emptyList()
        return when {
            s.startsWith("https://") || s.startsWith("http://") -> listOf(s)
            s.contains('.') && !s.contains(' ') -> listOf("https://$s")
            else -> emptyList()
        }
    }

    /** HTML entities a link survives inside; decoded before the pattern runs. */
    fun decodeEntities(text: String): String = text
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#34;", "\"").replace("&#39;", "'")
        .replace("&#x27;", "'").replace("&#x2F;", "/").replace("&nbsp;", " ")
        .replace("&#x2f;", "/")

    /** Every node link in one page, cleaned of the punctuation a sentence can leave on the end. */
    fun extractLinks(page: String): List<String> =
        LINK.findAll(decodeEntities(page))
            .map { m -> m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '،') }
            .filter { it.length > 14 }   // a real link is never shorter than "ss://" + something
            .distinct()
            .toList()

    /** Telegram can split a visible config across inline formatting tags; also inspect link targets. */
    fun extractTelegramLinks(html: String): List<String> {
        val targets = Regex("""(?is)href\s*=\s*["']([^"']+)["']""").findAll(html)
            .map { it.groupValues[1] }.joinToString("\n")
        val text = html.replace(Regex("""(?i)<br\s*/?>|</(?:div|p|pre|li|blockquote)\s*>"""), "\n")
            .replace(Regex("<[^>]*>"), "")
        return (extractLinks(targets) + extractLinks(text)).distinct()
    }

    /** Oldest message ID on a preview page, used for bounded backwards pagination. */
    fun oldestTelegramPost(html: String, channel: String): Long? =
        Regex("""data-post=["']([A-Za-z0-9_]+)/([0-9]+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html).filter { it.groupValues[1].equals(channel, true) }
            .mapNotNull { it.groupValues[2].toLongOrNull() }.minOrNull()

    /**
     * Links in a body that may be a raw page OR a base64 subscription (the common format:
     * one base64 blob of newline-separated links). Direct extraction first; the decoder only
     * when nothing was found and the body looks like base64 at all.
     */
    fun harvestPage(body: String): List<String> {
        val direct = extractLinks(body)
        if (direct.isNotEmpty()) return direct
        val compact = body.trim().replace(Regex("\\s"), "")
        if (compact.length < 16 || !compact.matches(Regex("^[A-Za-z0-9+/=]+$"))) return emptyList()
        val decoded = runCatching {
            compact.decodeBase64()?.utf8()
        }.getOrNull() ?: return emptyList()
        return extractLinks(decoded)
    }

    /** All sources at once, deduplicated across pages. Pure. */
    fun harvest(pages: List<String>): List<String> = pages.flatMap { harvestPage(it) }.distinct()

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /** Fetch one URL. Null = unreachable/failed; the screen shows which source died. */
    suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13; MMA) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
                )
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }

    data class Source(val input: String, val urls: List<String>, val links: List<String>, val failed: Int)

    /**
     * Fetch every source (in parallel) and harvest each. The result keeps the user's own line
     * as the key so the screen can say "channel X: 12, dead link Y: failed" rather than a number.
     */
    suspend fun run(sources: List<String>): List<Source> = coroutineScope {
        sources.map { line ->
            async {
                val urls = normalizeSource(line)
                if (urls.isEmpty()) return@async Source(line, emptyList(), emptyList(), 0)
                var failed = 0
                val links = urls.mapNotNull { u -> fetch(u) ?: run { failed++; null } }
                    .flatMap { harvestPage(it) }
                    .distinct()
                Source(line, urls, links, failed)
            }
        }.awaitAll()
    }
}
