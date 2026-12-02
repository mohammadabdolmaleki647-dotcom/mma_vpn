package com.mlmvpn.scanner.engines.cfdoctor

import android.content.Context

/** Local, user-initiated observations inspired by web-connectivity tests, not OONI measurements.
 * No control network, submission, block-page database, or censorship verdict is provided. */
object WebConnectivityProbe {
    data class Target(val name: String, val host: String, val path: String)
    val targets = listOf(
        Target("Example", "example.com", "/"),
        Target("YouTube", "www.youtube.com", "/generate_204"),
        Target("Instagram", "www.instagram.com", "/"),
        Target("Telegram", "web.telegram.org", "/"),
        Target("X", "x.com", "/"),
    )

    enum class State { PASSED, FAILED, NOT_RUN, RESPONSE, UNKNOWN }
    data class Observation(val dns: State, val tcp: State, val tls: State, val http: State, val status: Int?, val code: String, val ms: Long)

    /** Only a completed phase gets a green result. A non-2xx HTTP response is a response, not success. */
    fun interpret(e: Evidence): Observation {
        val dns = "dns_ms" in e.numbers && e.code != "dns_bogon"
        val tcp = "tcp_ms" in e.numbers
        val tls = e.numbers["tls"] == 1L
        val http = e.http in 100..599
        val indeterminate = e.code in setOf("internal_error", "probe_busy", "dns_unavailable")
        return Observation(
            dns = when { dns -> State.PASSED; indeterminate -> State.UNKNOWN; else -> State.FAILED },
            tcp = when { tcp -> State.PASSED; dns && indeterminate -> State.UNKNOWN; dns -> State.FAILED; else -> State.NOT_RUN },
            tls = when { tls -> State.PASSED; tcp && indeterminate -> State.UNKNOWN; tcp -> State.FAILED; else -> State.NOT_RUN },
            http = when { http -> State.RESPONSE; tls && indeterminate -> State.UNKNOWN; tls -> State.FAILED; else -> State.NOT_RUN },
            status = e.http.takeIf { http }, code = e.code, ms = e.elapsedMs,
        )
    }

    /** Explicitly binds to a physical network; this intentionally bypasses an active VPN. */
    suspend fun run(context: Context, target: Target): Observation {
        require(target in targets)
        val env = AndroidNetEnv(context.applicationContext)
        if (env.picked == null) return interpret(Evidence("web", "physical", "dns_unavailable"))
        val probe = NetProbes(env, DataBudget(64 * 1024))
        return interpret(probe.run(ProbeSpec(id = "web", host = target.host, path = target.path,
            route = "physical", kind = "http", maxBody = 4096), timeout = 8000))
    }
}
