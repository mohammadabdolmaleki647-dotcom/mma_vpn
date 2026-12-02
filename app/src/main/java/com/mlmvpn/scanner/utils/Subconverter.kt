package com.mlmvpn.scanner.utils

import android.content.Context
import java.net.URLEncoder

/**
 * Optional subconverter in front of every subscription fetch.
 *
 * A raw subscription can be anything -- Clash YAML, a base64 blob of another format -- and this
 * app only reads v2ray-family links and whole-config JSON. When a base URL is set here,
 * [com.mlmvpn.scanner.data.SubscriptionManager] fetches
 * `<base>?target=v2ray&url=<the subscription, encoded>` instead of the link itself, the standard
 * subconverter API, and parses the answer it already knows how to parse. Empty (the default)
 * means every subscription is fetched directly, untouched.
 */
object Subconverter {
    private const val PREFS = "subconverter"
    private const val KEY_BASE = "base"

    fun base(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_BASE, "") ?: ""

    fun setBase(context: Context, value: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BASE, value.trim().trimEnd('/'))
            .apply()
    }

    /** The URL to actually request for [subUrl]: through the converter when one is set. */
    fun wrap(context: Context, subUrl: String): String {
        val b = base(context)
        if (b.isEmpty()) return subUrl
        val enc = URLEncoder.encode(subUrl, "UTF-8")
        return if (b.contains('?')) "$b&target=v2ray&url=$enc" else "$b?target=v2ray&url=$enc"
    }
}
