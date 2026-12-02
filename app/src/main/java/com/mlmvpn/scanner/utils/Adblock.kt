package com.mlmvpn.scanner.utils

import android.content.Context

/**
 * The bundled ad/tracker name list, read once and answered from memory. Every name becomes a
 * `domain:` hosts entry in the configs the app builds, so those lookups answer 0.0.0.0 from the
 * app's own DNS -- no third party has to be reachable, and nothing leaves the phone.
 *
 * [enabledDomains] is what the config generator is handed: the empty list when the switch in
 * VPN settings is off, so an off switch costs one boolean and no file read.
 */
object Adblock {
    @Volatile private var cached: List<String>? = null

    fun domains(context: Context): List<String> {
        cached?.let { return it }
        val list = runCatching {
            context.assets.open("adblock_domains.txt").bufferedReader().use { r ->
                r.readLines()
                    .map { it.trim().lowercase() }
                    .filter { it.isNotEmpty() && !it.startsWith("#") }
            }
        }.getOrDefault(emptyList())
        cached = list
        return list
    }

    fun enabledDomains(context: Context): List<String> =
        if (NetworkSettings.dnsAdblock(context)) domains(context) else emptyList()
}
