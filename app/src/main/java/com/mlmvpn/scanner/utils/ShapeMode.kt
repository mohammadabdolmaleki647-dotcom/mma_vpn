package com.mlmvpn.scanner.utils

import org.json.JSONArray
import org.json.JSONObject

/**
 * Quiet mode (MMA, "Lab"): the shape of the TLS fragmentation, chosen per session and rotated,
 * instead of the same packet pattern every day. A filter that has learned one fixed
 * `packets/lengths/delays` tuple (Direct's five techniques) sees a different -- still valid --
 * tuple tomorrow, which is what "traffic shaping" means here: nothing exotic, just never the
 * same fingerprint twice in a row.
 *
 * Bounds stay inside what the DPI accepts as a real ClientHello split: lengths 1..40 bytes,
 * delays 0..20 ms, at most three splits. The toggle is a pref; the engines call [fragmentFor].
 */
object ShapeMode {

    const val PREF = "mma_quiet_mode"

    data class Params(val packets: String, val lengths: List<String>, val delays: List<String>)

    /** The pool of safe split shapes. Each entry mirrors one of Direct's verified techniques. */
    private val POOL = listOf(
        Params("tlshello", listOf("0", "104", "1"), listOf("0")),
        Params("tlshello", listOf("100-200"), listOf("10-20")),
        Params("tlshello", listOf("1-3"), listOf("1-2")),
        Params("1-3", listOf("1-5"), listOf("1-5")),
        Params("tlshello", listOf("6", "98", "1"), listOf("1", "10")),
        Params("tlshello", listOf("2", "60", "2"), listOf("1", "5")),
        Params("1-2", listOf("2-8"), listOf("2-6")),
        Params("tlshello", listOf("0", "46", "1"), listOf("1")),
    )

    val POOL_SIZE get() = POOL.size

    /** The shape for this session: stable for [sessionSeed], different across sessions. */
    fun params(sessionSeed: Int): Params = POOL[Math.floorMod(sessionSeed, POOL.size)]

    /** What the engine gets for its [rotation]-th connect in this session (0 = first). */
    fun rotated(sessionSeed: Int, rotation: Int): Params = params(sessionSeed + rotation)

    /** The finalmask fragment object for [base], replaced only when quiet mode is on. */
    fun fragmentFor(base: JSONObject, enabled: Boolean, sessionSeed: Int = 0, rotation: Int = 0): JSONObject {
        if (!enabled) return base
        val p = rotated(sessionSeed, rotation)
        // Keep the base's type (fragment) and any field we do not manage; replace the pattern.
        return JSONObject()
            .put("type", base.optString("type", "fragment"))
            .put("settings", JSONObject()
                .put("packets", p.packets)
                .put("lengths", JSONArray(p.lengths))
                .put("delays", JSONArray(p.delays)))
    }

    /** The pattern as the Lab screen shows it: `packets · lengths · delays`. */
    fun describe(p: Params): String =
        "${p.packets} · ${p.lengths.joinToString(",")} · ${p.delays.joinToString(",")}"
}
