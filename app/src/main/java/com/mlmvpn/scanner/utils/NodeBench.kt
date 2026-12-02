package com.mlmvpn.scanner.utils

import java.net.InetSocketAddress
import java.net.Socket

/**
 * Node benchmark (MMA, "Lab"): TCP connect latency to a list of endpoints, ranked, with the
 * dead and the slow pruned. Deliberately transport-level -- no protocol handshake -- so it works
 * on any host:port before a config is even built, and it never leaves a connection open.
 */
object NodeBench {

    data class Target(val host: String, val port: Int) {
        override fun toString() = "$host:$port"
    }

    data class Result(val target: Target, val rttMs: Int?, val error: String? = null) {
        val ok get() = rttMs != null
    }

    /** `host:port`, `[v6]:port`, or a bare host (443). Blank/garbage -> null. */
    fun parseTarget(raw: String): Target? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("[")) {
            val host = s.substringAfter('[').substringBefore(']').takeIf { it.isNotEmpty() } ?: return null
            val port = s.substringAfterLast(']').removePrefix(":").toIntOrNull() ?: 443
            return Target(host, port.coerceIn(1, 65535))
        }
        val colon = s.lastIndexOf(':')
        if (colon > 0 && s.indexOf(':') == colon) {                       // one colon: host:port
            val port = s.substring(colon + 1).toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return Target(s.substring(0, colon), port)
        }
        if (s.contains(':')) return null                                 // bare v6 without brackets: no port
        return Target(s, 443)
    }

    fun parseTargets(text: String): List<Target> =
        text.split(Regex("[\\s,;\\n]+")).mapNotNull { parseTarget(it) }.distinct()

    /** One TCP connect, measuring the handshake. Null on refused/timeout/unreachable. */
    fun tcpLatency(target: Target, timeoutMs: Int = 4000): Int? = runCatching {
        Socket().use { s ->
            val start = System.currentTimeMillis()
            s.connect(InetSocketAddress(target.host, target.port), timeoutMs)
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(0)
        }
    }.getOrNull()

    /** Alive first (fastest first), then the failures grouped at the end. Pure. */
    fun rank(results: List<Result>): List<Result> = results.sortedWith(
        compareByDescending<Result> { it.ok }.thenBy { it.rttMs ?: Int.MAX_VALUE },
    )

    /**
     * Keep the alive ones under [maxRttMs], at most [keep] of them, in rank order; failures are
     * dropped entirely. Pure -- this is the "prune the dead nodes" rule.
     */
    fun prune(results: List<Result>, maxRttMs: Int = 800, keep: Int = 20): List<Result> =
        rank(results).filter { it.ok && (it.rttMs ?: Int.MAX_VALUE) <= maxRttMs }.take(keep)

    /** Measure every target (sequentially; callers run this off the main thread). */
    fun run(targets: List<Target>, timeoutMs: Int = 4000): List<Result> =
        targets.map { t -> Result(t, tcpLatency(t, timeoutMs)) }
}
