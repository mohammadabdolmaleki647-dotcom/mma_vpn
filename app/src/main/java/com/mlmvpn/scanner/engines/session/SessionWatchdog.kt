package com.mlmvpn.scanner.engines.session

import android.content.Context
import com.mlmvpn.scanner.data.LastEngine
import com.mlmvpn.scanner.data.LastEngineReplay
import com.mlmvpn.scanner.engines.mma.MmaXray
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The session watchdog (MMA): one rule for every engine that can go quiet without failing --
 * the tunnel says "connected" but nothing passes. A probe through the tunnel every minute,
 * two misses in a row is a failover (replay the engine, which rebuilds its config), anything
 * less is just a bad second.
 *
 * The rule is pure ([step]) and unit-tested; the loop below is thin on purpose.
 */
object SessionWatchdog {

    const val THRESHOLD = 2
    const val INTERVAL_MS = 60_000L
    const val PROBE_TIMEOUT_MS = 15_000

    enum class Action { NONE, COUNT_MISS, FAILOVER }

    data class State(val misses: Int = 0, val failovers: Int = 0)

    /** Feed one probe result; returns the new state and what to do about it. Pure. */
    fun step(state: State, probeOk: Boolean, threshold: Int = THRESHOLD): Pair<State, Action> = when {
        probeOk -> if (state.misses == 0) state to Action.NONE else State(0, state.failovers) to Action.NONE
        state.misses + 1 >= threshold -> State(0, state.failovers + 1) to Action.FAILOVER
        else -> State(state.misses + 1, state.failovers) to Action.COUNT_MISS
    }

    // ---- the loop ------------------------------------------------------------

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var app: Context? = null
    private val _status = MutableStateFlow(State())
    /** Misses/failovers since the watchdog last found nothing to watch (the Lab shows it). */
    val status: StateFlow<State> = _status

    /** The engines whose sessions this watchdog watches (their markers). */
    // Argo left this list in Round 37: it keeps its own session (keep-alive, a probe through two
    // hosts, re-auth on the same server -- see ArgoEngine.startWatch). Replaying it from here tore
    // down working sessions after two slow probes.
    private val MARKERS = listOf(
        LastEngine.DIRECT_MARKER,
        LastEngine.SARAB_MARKER,
    )

    fun start(context: Context) {
        if (job?.isActive == true) return
        app = context.applicationContext
        job = scope.launch {
            var st = State()
            while (true) {
                delay(INTERVAL_MS)
                val a = app ?: continue
                val ours = MARKERS.any { MmaXray.isOurs(it) }
                if (!ours) {
                    // Nothing of ours is running: the state resets so a later session starts clean.
                    st = State()
                    _status.value = st
                    continue
                }
                // A second host before it counts as a miss: one blocked or slow probe target is not
                // a dead tunnel.
                val adaptive = com.mlmvpn.scanner.engines.direct.DirectEngine.isAdaptiveSession()
                if (adaptive && com.mlmvpn.scanner.engines.direct.DirectEngine.state.value is
                    com.mlmvpn.scanner.engines.direct.DirectEngine.State.Connecting) continue
                val ok = if (adaptive) {
                    MmaXray.probe(a, url = "https://www.instagram.com/favicon.ico", timeoutMs = PROBE_TIMEOUT_MS) ||
                        MmaXray.probe(a, url = "https://web.telegram.org/favicon.ico", timeoutMs = PROBE_TIMEOUT_MS)
                } else {
                    MmaXray.probe(a, timeoutMs = PROBE_TIMEOUT_MS) ||
                        MmaXray.probe(a, url = "http://www.gstatic.com/generate_204", timeoutMs = PROBE_TIMEOUT_MS)
                }
                val (next, action) = step(st, ok)
                st = next
                _status.value = next
                if (action == Action.FAILOVER) {
                    // Replay reconnects the recorded engine for this network, rebuilding its
                    // config -- a fresh SNI/technique/resolver is exactly what a dead session needs.
                    runCatching { LastEngineReplay.replay(a) }
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
