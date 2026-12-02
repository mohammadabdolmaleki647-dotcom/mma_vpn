package com.mlmvpn.scanner.engines.argo

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.util.Locale
import java.util.zip.GZIPOutputStream
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * ArgoVPN's client side ("Argo Authenticator"), rewritten in Kotlin for MMA from MLM VPN 1.2.49
 * (`engines/argo/ArgoProtocol`, decompiled with the author's permission; GPLv3).
 *
 * How an Argo server is reached:
 *  1. The client makes 3x32 random bytes, derives `secret` (HKDF-SHA512) and from salt+secret an
 *     AES-256-GCM key and IV (HKDF-SHA256, "Argo-AES-Key"/"Argo-AES-IV").
 *  2. `{"protocol","request":"auth","salt","secret","t","version":3}` is sealed with Argo's public
 *     RSA-2048 key (OAEP/SHA-256), padded with 1-32 random bytes, gzipped and base64'd, and sent as
 *     the `Authorization` header of `GET https://<server>/`.
 *  3. The answer is base64 AES-GCM (AAD = HMAC-SHA256 of the header under a key derived from the
 *     RSA key) carrying `{uuid, token, wsPath, grpcServiceName, headers}`: a short-lived VMess user.
 *  4. The tunnel itself is plain VMess over WebSocket (protocol A) or gRPC (protocol B) inside TLS
 *     to the same server -- which Xray runs.
 *
 * Servers come from three places: the public list ("snowcfg", ECDSA-signed), private **bridges**
 * (`-----BEGIN ARGO VPN BRIDGE BLOCK-----` texts, zlib+base64, ECDSA-signed) and **falcons**
 * (any domain a user points at an Argo origin through Cloudflare).
 *
 * Pure JVM (no Android types) so it can be unit tested.
 */
object ArgoProtocol {

    const val USER_AGENT = "okhttp/4.12.0"
    const val FP = "chrome"

    private const val RSA_SPKI = "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAz/M4JOwjHadx2ZsZZOATv0sT+YCtleYy4BPBBYA1KKypT59gVc5y1geVIbV6ssktTGnWE7q2BQsKG6QLZ13Xzdc/uYHm8hcQewlsUrh5i3qs9kyZSHXV9TqPna4sKX9pVxMxO+PfUWABzygRgDdpP3x/Y8my7oh3NVbRKrWrabcAtuyL3mdQGCWHooaVQfYttLWBuCSDUF8C5AnDUNQ5DnOrQFt8bKMQoqt7aj97Ecf2TiU0jxUAKt5QpmuS+Yjrny6/U7aCFU9iP+uQFwKNBRpxwlR/OS4mIq9gCWkrI7FWJ2i4AGU878IwiwGKYwvJK2Pyk3+6fW4dVg7+K+6B7QIDAQAB"
    private const val BRIDGE_SIG_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEwVEhfRU709R1WPT3cVgu2beUJGJ7OHk27uQjfc6PxpLdg+GKqm/t8c2GMH6FCgcRsB+s8FH+YD8gXiiE5b4g/Q=="
    private val SNOW_KEYS = mapOf(
        "snowcfg" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEe9JfBCUoFo1vmiYHLNz0EbAN/xkzFlBrdBFbCGCQ4N41Cjt6c7vNi6dAfJSdn/a39m5AkbBcn9a/ITxMxZNHJQ==",
        "snowcfg-f" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEfMH+QlcC9f0wsbsHWJYcei+cp4rO2WnTzHcdhQF3OJFP58+I1O/Z/HTJE9GXUZ5SV3WPQgJF8V/YFoObjvmZtw==",
        "snowcfg-b" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEvOr0llysYNMT+F4fRE0S7Bh/s29X8EXyKIbcZFwXmm2KebR9YvG+nBasKrH0QzZLgxdNDggIqgTdU0wAJXtMJA==",
    )

    private val random = SecureRandom()
    private val RSA_DER: ByteArray by lazy { b64(RSA_SPKI) }
    private val RSA_KEY: PublicKey by lazy { KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(RSA_DER)) }
    private val MAC_KEY: ByteArray by lazy { hkdfExpand("HmacSHA256", RSA_DER, "Argo-RSA-MAC-Key", 32) }

    private val BLOCK_RE = Regex("(?:-\\+|-+)\\s*BEGIN ARGO VPN BRIDGE BLOCK\\s*(?:-\\+|-+)([\\s\\S]*?)(?:-\\+|-+)\\s*END ARGO VPN BRIDGE BLOCK\\s*(?:-\\+|-+)", RegexOption.IGNORE_CASE)
    private val MARKER_RE = Regex("(?:-\\+|-+)\\s*(BEGIN|END) ARGO VPN BRIDGE BLOCK\\s*(?:-\\+|-+)", RegexOption.IGNORE_CASE)
    private val NOT_FALCON = Regex("(^|\\.)(t\\.me|telegram\\.(org|me)|argovpn\\.com|google\\.com|youtube\\.com|youtu\\.be|instagram\\.com|twitter\\.com|x\\.com|github\\.com|githubusercontent\\.com|apple\\.com|play\\.google\\.com|cloudflare\\.com|workers\\.dev|pages\\.dev|bit\\.ly|wikipedia\\.org)$", RegexOption.IGNORE_CASE)
    private val HOST_RE = Regex("^(?=.{1,253}$)([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]{1,23}$", RegexOption.IGNORE_CASE)
    private val IPV4_RE = Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$")

    // ---------------------------------------------------------------- models

    /** A server to authenticate against. [kind] = public | bridge | falcon; [protocol] = A (ws) | B (gRPC). */
    data class Endpoint(val id: String, val kind: String, val host: String, val port: Int = 443, val protocol: String = "A")

    data class AuthRequest(val header: String, val key: ByteArray, val iv: ByteArray, val aad: ByteArray)

    data class SessionInfo(
        val uuid: String,
        val token: String,
        val wsPath: String,
        val grpcServiceName: String,
        val headers: Map<String, String>,
        val clockOffsetSec: Long,
    )

    data class Bridge(val host: String, val port: Int, val protocol: String, val sigOk: Boolean, val headers: Map<String, String>?)
    data class PublicServer(val host: String, val port: Int, val profile: String)
    data class FalconOrigin(val ip: String, val cc: String, val load: Double)
    data class Snowcfg(val kid: String, val serial: Long, val issuedMs: Long, val sigOk: Boolean, val params: JSONObject)

    // ---------------------------------------------------------------- handshake

    fun authRequest(protocol: String, nowMs: Long = System.currentTimeMillis(), clockOffsetSec: Long = 0): AuthRequest {
        val salt = ByteArray(32).also { random.nextBytes(it) }
        val a = ByteArray(32).also { random.nextBytes(it) }
        val b = ByteArray(32).also { random.nextBytes(it) }
        val secret = hkdfExpand("HmacSHA512", hkdfExtract("HmacSHA512", a, b), "ArgoVPN-Derivation", 32)
        val prk = hkdfExtract("HmacSHA256", salt, secret)
        val key = hkdfExpand("HmacSHA256", prk, "Argo-AES-Key", 32)
        val iv = hkdfExpand("HmacSHA256", prk, "Argo-AES-IV", 12)
        val header = sealRequest(json(
            "protocol" to (if (protocol == "B") "B" else "A"),
            "request" to "auth",
            "salt" to b64NoPad(salt),
            "secret" to b64NoPad(secret),
            "t" to (clockOffsetSec * 1000 + nowMs),
            "version" to 3,
        ))
        return AuthRequest(header, key, iv, hmac("HmacSHA256", MAC_KEY, header.toByteArray(Charsets.UTF_8)))
    }

    fun openAnswer(req: AuthRequest, body: String, clockOffsetSec: Long = 0): SessionInfo {
        val raw = b64(body)
        require(raw.size >= 17) { "short" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(req.key, "AES"), GCMParameterSpec(128, req.iv))
        c.updateAAD(req.aad)
        val o = JSONObject(String(c.doFinal(raw), Charsets.UTF_8))
        val uuid = o.optString("uuid", "")
        require(uuid.isNotBlank()) { "no uuid" }
        return SessionInfo(
            uuid = uuid,
            token = o.optString("token", ""),
            wsPath = o.optString("wsPath", "").ifBlank { "/" },
            grpcServiceName = o.optString("grpcServiceName", ""),
            headers = stringMap(o.optJSONObject("headers")),
            clockOffsetSec = clockOffsetSec,
        )
    }

    /** A sealed follow-up header for an open session (`request` = e.g. "ping"). */
    fun sessionHeader(request: String, s: SessionInfo, nowMs: Long = System.currentTimeMillis()): String =
        sealRequest(json(
            "request" to request,
            "sessionId" to sha256Hex(s.uuid + s.token),
            "t" to (s.clockOffsetSec * 1000 + nowMs),
            "version" to 3,
        ))

    fun sealRequest(plain: String): String {
        val bytes = plain.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 190) { "request too long for RSA" }
        val c = Cipher.getInstance("RSA/ECB/OAEPPadding")
        c.init(Cipher.ENCRYPT_MODE, RSA_KEY, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT))
        val sealed = c.doFinal(bytes)
        val pad = ByteArray(random.nextInt(32) + 1).also { random.nextBytes(it) }
        return b64NoPad(gzip(sealed + pad))
    }

    // ---------------------------------------------------------------- Xray

    private fun grpc(ep: Endpoint, s: SessionInfo) = ep.protocol == "B" && s.grpcServiceName.isNotBlank()

    /** The VMess outbound for an authenticated session. [connectIp] = a clean Cloudflare IP to dial instead of the name. */
    fun xrayOutbound(ep: Endpoint, s: SessionInfo, tag: String = "proxy", connectIp: String = "", fingerprint: String = FP): JSONObject {
        val g = grpc(ep, s)
        val stream = JSONObject()
        if (g) {
            stream.put("network", "grpc")
            stream.put("grpcSettings", JSONObject().put("serviceName", s.grpcServiceName))
        } else {
            val headers = JSONObject()
            s.headers.forEach { (k, v) -> if (!k.equals("host", ignoreCase = true)) headers.put(k, v) }
            stream.put("network", "ws")
            stream.put("wsSettings", JSONObject().put("path", s.wsPath.ifBlank { "/" }).put("host", ep.host).put("headers", headers))
        }
        stream.put("security", "tls")
        stream.put("tlsSettings", JSONObject()
            .put("serverName", ep.host)
            .put("fingerprint", fingerprint.ifBlank { FP })
            .put("alpn", JSONArray().put(if (g) "h2" else "http/1.1")))
        val user = JSONObject().put("id", s.uuid).put("security", "auto").put("alterId", 0)
        return JSONObject()
            .put("tag", tag)
            .put("protocol", "vmess")
            .put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject()
                .put("address", connectIp.ifBlank { ep.host })
                .put("port", ep.port)
                .put("users", JSONArray().put(user)))))
            .put("streamSettings", stream)
    }

    /** The same session as a shareable `vmess://` link (valid only while the session lives). */
    fun vmessUri(ep: Endpoint, s: SessionInfo, connectIp: String = "", name: String = ""): String {
        val g = grpc(ep, s)
        val j = JSONObject()
            .put("v", "2").put("ps", name.ifBlank { "Argo · ${ep.host}" })
            .put("add", connectIp.ifBlank { ep.host }).put("port", ep.port.toString())
            .put("id", s.uuid).put("aid", "0").put("scy", "auto")
            .put("net", if (g) "grpc" else "ws").put("type", if (g) "gun" else "none")
            .put("host", ep.host).put("path", if (g) s.grpcServiceName else s.wsPath.ifBlank { "/" })
            .put("tls", "tls").put("sni", ep.host).put("alpn", if (g) "h2" else "http/1.1").put("fp", FP)
        return "vmess://" + j.toString().toByteArray(Charsets.UTF_8).toByteString().base64()
    }

    // ---------------------------------------------------------------- server lists

    fun extractBridgeBlocks(text: String?): List<String> {
        val t = text.orEmpty()
        val out = BLOCK_RE.findAll(t).map { it.groupValues[1] }.toMutableList()
        if (out.isEmpty()) {
            val compact = t.replace(Regex("\\s+"), "")
            if (Regex("^eJ[A-Za-z0-9+/=]{60,}$").matches(compact)) out.add(compact)
        }
        return out
    }

    fun decodeBridgeBlock(block: String): Bridge {
        val body = MARKER_RE.replace(block, "").replace(Regex("\\s+"), "")
        require(body.isNotEmpty()) { "بلاک پل خالی است" }
        val outer = JSONObject(String(inflate(b64(body)), Charsets.UTF_8))
        val payload = outer.optString("payload", "").ifEmpty { throw IllegalArgumentException("بلاک پل محتوای معتبری ندارد") }
        require(outer.optInt("version", -1) == 1) { "نسخهٔ این بلاک پل پشتیبانی نمی‌شود" }
        val sigOk = runCatching {
            verifyEcdsa(BRIDGE_SIG_KEY, payload.toByteArray(Charsets.UTF_8), b64(outer.optString("signature", "")))
        }.getOrDefault(false)
        val inner = JSONObject(String(b64(payload), Charsets.UTF_8))
        val host = inner.optString("server", "").ifBlank { inner.optString("hostName", "") }.trim().lowercase(Locale.ROOT)
        require(looksLikeHost(host)) { "نشانی سرور داخل بلاک پل معتبر نیست" }
        val port = inner.optString("port", "").toIntOrNull()?.takeIf { it in 1..65535 } ?: 443
        val proto = if (inner.optString("protocol", "A").uppercase(Locale.ROOT) == "B") "B" else "A"
        return Bridge(host, port, proto, sigOk, inner.optJSONObject("headers")?.let { stringMap(it) })
    }

    /** Domains in free text that may be falcons (one per line, URLs allowed when [urls]). */
    fun extractFalconHosts(text: String?, urls: Boolean = false): List<String> {
        val out = LinkedHashSet<String>()
        text.orEmpty().split(Regex("\\r?\\n")).forEach { line ->
            var g = line.replace(Regex("[\\u200c\\u200f\\u200e\\u202a-\\u202e]"), "").trim()
                .replace(Regex("^[^a-zA-Z0-9]+"), "").replace(Regex("[^a-zA-Z0-9.]+$"), "")
            if (urls) g = g.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").replace(Regex("[/:].*$"), "")
            if (g.isEmpty() || g.any { it.isWhitespace() }) return@forEach
            val h = g.lowercase(Locale.ROOT)
            if (looksLikeHost(h) && !NOT_FALCON.containsMatchIn(h)) out.add(h)
        }
        return out.toList()
    }

    /** `v1.<kid>.<serial>.<issuedSec>.<payload>.<sig>` -- the signed public server list. */
    fun decodeSnowcfg(text: String): Snowcfg {
        val parts = text.trim().split('.', limit = 6)
        require(parts.size == 6 && parts[0] == "v1") { "not a snowcfg envelope" }
        val kid = parts[1]; val serial = parts[2]; val issued = parts[3]; val payload = parts[4]; val sig = parts[5]
        val sigOk = SNOW_KEYS[kid]?.let { key ->
            verifyEcdsa(key, parts.subList(0, 5).joinToString(".").toByteArray(Charsets.UTF_8), b64url(sig))
        } ?: false
        val inverted = b64(payload).map { (it.toInt().inv() and 0xff).toByte() }.toByteArray()
        // 1.2.49 reversed the inverted bytes before inflating; tolerate both orders.
        val plain = runCatching { inflate(inverted.reversedArray()) }.getOrElse { inflate(inverted) }
        val o = JSONObject(String(plain, Charsets.UTF_8))
        return Snowcfg(kid, serial.toLongOrNull() ?: 0L, (issued.toLongOrNull() ?: 0L) * 1000, sigOk,
            o.optJSONObject("parameters") ?: JSONObject())
    }

    fun publicServersOf(params: JSONObject): List<PublicServer> {
        val out = ArrayList<PublicServer>()
        val keyRe = Regex("^servers?_(ir|global)_", RegexOption.IGNORE_CASE)
        params.keys().forEach { k ->
            if (!keyRe.containsMatchIn(k)) return@forEach
            runCatching {
                val v = params.get(k)
                val o = if (v is String) JSONObject(v) else v as JSONObject
                val host = o.optString("server", "").lowercase(Locale.ROOT)
                if (looksLikeHost(host)) {
                    val port = o.optString("port", "").toIntOrNull() ?: 443
                    val profile = o.optString("profile", "").ifBlank { if (k.contains("_ir_", true)) "ir" else "global" }
                    out.add(PublicServer(host, port, profile))
                }
            }
        }
        return out
    }

    /** The official falcon origin list (bit-inverted zlib JSON). */
    fun decodeFalconServers(text: String): List<FalconOrigin> {
        val inverted = b64(text.trim()).map { (it.toInt().inv() and 0xff).toByte() }.toByteArray()
        val arr = JSONArray(String(inflate(inverted), Charsets.UTF_8))
        val out = ArrayList<FalconOrigin>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ip = o.optString("serverIp", "")
            if (ip.isBlank()) continue
            val cc = o.optString("countryCode", "??").ifBlank { "??" }.uppercase(Locale.ROOT)
            val load = o.optDouble("serverLoad", 0.0).let { if (it.isNaN()) 0.0 else it }
            out.add(FalconOrigin(ip, cc, load))
        }
        return out
    }

    fun looksLikeHost(s: String?): Boolean =
        s != null && s.length in 4..253 && HOST_RE.matches(s) && !IPV4_RE.matches(s)

    // ---------------------------------------------------------------- primitives

    fun hkdfExtract(alg: String, salt: ByteArray, ikm: ByteArray): ByteArray = hmac(alg, salt, ikm)

    fun hkdfExpand(alg: String, prk: ByteArray, info: String, len: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < len) {
            t = hmac(alg, prk, t + info.toByteArray(Charsets.UTF_8) + byteArrayOf(i.toByte()))
            out.write(t)
            i++
        }
        return out.toByteArray().copyOf(len)
    }

    fun hmac(alg: String, key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance(alg).apply { init(SecretKeySpec(key, alg)) }.doFinal(data)

    fun verifyEcdsa(spkiB64: String, data: ByteArray, sig: ByteArray): Boolean = try {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(b64(spkiB64)))
        Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(data); verify(sig) }
    } catch (e: Throwable) {
        false
    }

    fun inflate(data: ByteArray, max: Int = 4 * 1024 * 1024): ByteArray {
        val inf = Inflater()
        inf.setInput(data)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        try {
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) throw IllegalArgumentException("truncated zlib stream")
                out.write(buf, 0, n)
                if (out.size() > max) throw IllegalArgumentException("inflated data too large")
            }
        } finally {
            inf.end()
        }
        return out.toByteArray()
    }

    private fun gzip(b: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(b) }
        return bos.toByteArray()
    }

    fun b64(s: String): ByteArray {
        val clean = s.trim().replace(Regex("\\s+"), "")
        val padded = if (clean.length % 4 == 0) clean else clean + "=".repeat(4 - clean.length % 4)
        // okio rather than java.util.Base64 (API 26+; minSdk is 24). It reads both alphabets.
        return padded.decodeBase64()?.toByteArray() ?: throw IllegalArgumentException("bad base64")
    }

    fun b64url(s: String): ByteArray = b64(s.replace('-', '+').replace('_', '/'))
    fun b64NoPad(b: ByteArray): String = b.toByteString().base64().trimEnd('=')

    fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun stringMap(o: JSONObject?): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        o?.keys()?.forEach { k -> m[k] = o.optString(k, "") }
        return m
    }

    /** A compact JSON object in the given key order (the server parses exactly this shape). */
    fun json(vararg pairs: Pair<String, Any?>): String = pairs.joinToString(",", "{", "}") { (k, v) ->
        quote(k) + ":" + when (v) {
            null -> "null"
            is String -> quote(v)
            is Boolean, is Int, is Long -> v.toString()
            is Number -> if (v.toDouble() == Math.floor(v.toDouble()) && !v.toDouble().isInfinite()) v.toLong().toString() else v.toString()
            else -> quote(v.toString())
        }
    }

    private fun quote(s: String): String {
        val sb = StringBuilder("\"")
        for (ch in s) when {
            ch == '"' -> sb.append("\\\"")
            ch == '\\' -> sb.append("\\\\")
            ch == '\n' -> sb.append("\\n")
            ch == '\r' -> sb.append("\\r")
            ch == '\t' -> sb.append("\\t")
            ch < ' ' -> sb.append(String.format("\\u%04x", ch.code))
            else -> sb.append(ch)
        }
        return sb.append('"').toString()
    }
}
