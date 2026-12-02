package com.mlmvpn.scanner.engines.flux

import android.util.Log

/**
 * FLUX's logcat trail, all under one tag (`adb logcat -s FLUX`), detailed enough to rebuild a
 * failed connect from a user's log: every step, every candidate and why it passed or failed.
 *
 * Never a credential: candidates print through [com.mlmvpn.scanner.engines.flux.core.model.FluxNode.redacted]
 * (protocol, transport, security and a hashed id). Server addresses are public and are printed.
 */
internal object FluxLog {
    const val TAG = "FLUX"

    private val entries = ArrayDeque<String>()
    @Synchronized private fun record(message: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        if (entries.size >= 150) entries.removeFirst()
        entries.addLast("$stamp  " + com.mlmvpn.scanner.utils.SecretRedactor.redact(message))
    }
    @Synchronized fun snapshot(): List<String> = entries.toList()

    fun i(msg: String) { record(msg); runCatching { Log.i(TAG, msg) } }
    fun w(msg: String, e: Throwable? = null) {
        val line = if (e == null) msg else "$msg: ${e.javaClass.simpleName}: ${e.message?.take(200)}"
        record(line)
        runCatching { Log.w(TAG, line) }
    }
}
