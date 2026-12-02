package com.mlmvpn.scanner.utils

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

/**
 * Hysteria2 links (`hysteria2://` and `hy2://`) -- MMA.
 *
 * MLM VPN ran Hysteria2 only inside FLUX and the AmneziaWG engine, and its parser refused port
 * hopping. Here a HY2 link is a first-class node: it can be pasted, imported from a subscription,
 * pinged, speed-tested and connected like a VLESS link, and every documented link field is carried:
 *
 *  - `hy2://auth@host:443/?sni=x&obfs=salamander&obfs-password=p&pinSHA256=..#name`
 *  - port hopping either as `mport=20000-50000` or a multi-port authority (`host:443,20000-50000`)
 *    with `hop-interval` / `hopInterval` (seconds, at least 5)
 *  - `upmbps` / `downmbps` (Brutal); without them the core uses BBR
 *  - `insecure=1` is dropped -- this core refuses `allowInsecure` and the whole config would fail.
 *    A self-signed server must be pinned with `pinSHA256` instead (FLUX can measure the pin).
 *
 * Pure Kotlin (no android.net.Uri) so it is unit-testable on the JVM.
 */
object Hy2Link {

    fun isHy2(uri: String): Boolean {
        val l = uri.trimStart().lowercase()
        return l.startsWith("hysteria2://") || l.startsWith("hy2://")
    }

    fun parse(raw: String): VpnConfig? = try {
        parseOrThrow(raw.trim())
    } catch (e: Exception) {
        null
    }

    private fun dec(s: String): String = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (e: Exception) { s }

    private fun parseOrThrow(uri: String): VpnConfig? {
        val schemeEnd = uri.indexOf("://")
        if (schemeEnd < 0) return null
        var rest = uri.substring(schemeEnd + 3)
        var name = ""
        rest.indexOf('#').takeIf { it >= 0 }?.let { name = dec(rest.substring(it + 1)); rest = rest.substring(0, it) }
        var query = ""
        rest.indexOf('?').takeIf { it >= 0 }?.let { query = rest.substring(it + 1); rest = rest.substring(0, it) }
        rest = rest.trimEnd('/')
        val at = rest.lastIndexOf('@')
        val auth = if (at >= 0) dec(rest.substring(0, at)) else ""
        val hostPort = if (at >= 0) rest.substring(at + 1) else rest

        val host: String
        val portSpec: String
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close < 0) return null
            host = hostPort.substring(1, close)
            portSpec = hostPort.substring(close + 1).removePrefix(":")
        } else {
            val colon = hostPort.indexOf(':')
            host = if (colon >= 0) hostPort.substring(0, colon) else hostPort
            portSpec = if (colon >= 0) hostPort.substring(colon + 1) else ""
        }
        if (host.isBlank()) return null

        val q = HashMap<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val eq = pair.indexOf('=')
            val k = (if (eq < 0) pair else pair.substring(0, eq)).lowercase()
            val v = if (eq < 0) "" else dec(pair.substring(eq + 1))
            q.putIfAbsent(k, v)
        }

        // "443" | "443,20000-30000" | "20000-30000"
        val firstPort = Regex("\\d+").find(portSpec)?.value?.toIntOrNull() ?: 443
        if (firstPort !in 1..65535) return null
        val multi = portSpec.contains(',') || portSpec.contains('-')
        val hop = (q["mport"] ?: q["ports"])?.takeIf { validPorts(it) }
            ?: portSpec.takeIf { multi && validPorts(it) }
            ?: ""

        val c = VpnConfig()
        c.protocol = "hysteria2"
        c.rawUri = uri
        c.name = name
        c.uuid = auth
        c.address = host
        c.port = firstPort
        c.network = "hysteria"
        c.tls = "tls"
        c.sni = q["sni"] ?: q["peer"] ?: ""
        c.alpn = "h3"
        val obfs = q["obfs"].orEmpty().lowercase()
        if (obfs.isNotEmpty() && obfs != "salamander") return null
        c.obfs = obfs
        c.obfsPassword = q["obfs-password"] ?: q["obfs_password"] ?: q["obfspassword"] ?: ""
        if (c.obfs.isNotEmpty() && c.obfsPassword.isEmpty()) return null
        c.hopPorts = hop
        c.hopInterval = (q["hop-interval"] ?: q["hopinterval"])?.filter { it.isDigit() }?.toIntOrNull()?.coerceAtLeast(5) ?: 0
        c.pinSha256 = pin(q["pinsha256"])
        c.upMbps = mbps(q["upmbps"] ?: q["up"])
        c.downMbps = mbps(q["downmbps"] ?: q["down"])
        c.finalMask = q["fm"]?.takeIf { it.trim().startsWith("{") } ?: ""
        return c
    }

    private fun validPorts(s: String): Boolean =
        s.isNotBlank() && s.split(',').all { seg ->
            val p = seg.trim().split('-')
            p.size in 1..2 && p.all { it.toIntOrNull()?.let { n -> n in 1..65535 } == true }
        }

    private fun mbps(s: String?): Int = s?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() } ?: 0

    /** 64 lowercase hex digits, or "". */
    fun pin(raw: String?): String {
        val hex = raw.orEmpty().replace(":", "").replace("-", "").trim().lowercase()
        return if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) hex else ""
    }
}

/**
 * The Xray outbound for a Hysteria2 [VpnConfig] (Xray 26.x: `protocol "hysteria"`, version 2,
 * `streamSettings.network "hysteria"`, Salamander and port hopping through `finalmask`).
 */
object Hy2Xray {

    fun isHy2(c: VpnConfig) = c.protocol == "hysteria2"

    fun settings(c: VpnConfig): JSONObject = JSONObject()
        .put("version", 2)
        .put("address", c.address)
        .put("port", c.port)

    fun stream(c: VpnConfig): JSONObject {
        val isLiteral = c.address.contains(':') || Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$").matches(c.address)
        val sni = c.sni.ifBlank { if (isLiteral) "" else c.address }
        val tls = JSONObject().put("alpn", JSONArray().put("h3"))
        if (sni.isNotEmpty()) tls.put("serverName", sni)
        if (c.pinSha256.isNotEmpty()) tls.put("pinnedPeerCertSha256", c.pinSha256)

        val stream = JSONObject()
            .put("network", "hysteria")
            .put("security", "tls")
            .put("tlsSettings", tls)
            .put("hysteriaSettings", JSONObject()
                .put("version", 2)
                .put("auth", c.uuid)
                .put("udpIdleTimeout", 60))

        val fm = c.finalMask.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        if (c.obfs == "salamander") {
            val udp = fm.optJSONArray("udp") ?: JSONArray()
            val out = JSONArray().put(JSONObject().put("type", "salamander")
                .put("settings", JSONObject().put("password", c.obfsPassword)))
            for (i in 0 until udp.length()) {
                val m = udp.optJSONObject(i) ?: continue
                if (m.optString("type") != "salamander") out.put(m)
            }
            fm.put("udp", out)
        }
        if (c.hopPorts.isNotEmpty() || c.upMbps > 0 || c.downMbps > 0) {
            val qp = fm.optJSONObject("quicParams") ?: JSONObject()
            if (c.hopPorts.isNotEmpty()) {
                val iv = if (c.hopInterval >= 5) c.hopInterval else 30
                qp.put("udpHop", JSONObject().put("ports", c.hopPorts).put("interval", iv))
            }
            if (c.upMbps > 0) qp.put("brutalUp", "${c.upMbps} mbps")
            if (c.downMbps > 0) qp.put("brutalDown", "${c.downMbps} mbps")
            fm.put("quicParams", qp)
        }
        if (fm.length() > 0) stream.put("finalmask", fm)
        return stream
    }

    /** A whole outbound (`tag` given), for engines that build their own config. */
    fun outbound(c: VpnConfig, tag: String = "proxy"): JSONObject = JSONObject()
        .put("tag", tag)
        .put("protocol", "hysteria")
        .put("settings", settings(c))
        .put("streamSettings", stream(c))
}
