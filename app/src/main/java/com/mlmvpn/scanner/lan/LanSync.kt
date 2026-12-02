package com.mlmvpn.scanner.lan

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// =================================================================================================
// Keeping the share in step when nobody is looking at the Local Network screen.
//
// The relay, the setup server and the shade notification were only ever started by that
// screen's poll -- so switching sharing on from Settings or the Quick Settings tile, or simply
// connecting a tunnel with the default on, published a proxy port with no setup page behind it
// and no address in the shade: the feature worked only for someone who had opened its screen
// at least once, which is the one user this feature exists for.
//
// This is the same three syncs the screen runs, on their own modest clock. They are idempotent
// by construction ([LanRelay.sync] rebinds only when its facts changed, [LanSetupServer.sync]
// only when the port moved), so running beside the screen's own loop is harmless -- this just
// means the screen is no longer the only thing that can.
// =================================================================================================

object LanSync {

    /** Off-screen cadence of the screen's own loop, used here too: facts at human speed. */
    private const val INTERVAL_MS = 10_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    /** Start the keeper if it is not already running. Safe to call from any entry point. */
    fun ensure(context: Context) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            while (isActive) {
                runCatching {
                    val fresh = LanShare.status(app)
                    val relayPort = LanRelay.sync(app, fresh)
                    val shared = fresh.copy(relayPort = relayPort)
                    LanSetupServer.sync(app, shared)
                    LanNotification.sync(app, shared)
                }
                delay(INTERVAL_MS)
            }
        }
    }

    /** Stop the keeper. The listeners themselves are torn down by the next sync or by [LanSetupServer.shutdown]. */
    fun stop() {
        job?.cancel()
        job = null
    }
}
