package com.mlmvpn.scanner.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.telephony.TelephonyManager
import com.mlmvpn.scanner.engines.cfnet.NetworkProfile
import org.json.JSONObject

/**
 * Smart connect with per-network memory (MMA).
 *
 * MLM VPN remembered ONE last working engine for the whole phone ([LastEngine]). In Iran the
 * engine that works on home Wi-Fi is often useless on MCI or Irancell data and the other way
 * around, so a single global "last" made the Quick Settings tile, Quick connect and the home
 * widget replay the wrong thing half the time.
 *
 * This keeps the same record per network:
 *  - Wi-Fi: keyed by the default gateway (the router) -- no location permission needed for SSID.
 *  - Mobile data: keyed by the operator's MCC-MNC (432-11 MCI, 432-35 Irancell, 432-20 RighTel...),
 *    because the cellular gateway changes on every attach.
 * The raw key never leaves the phone and is stored hashed ([NetworkProfile.hashKey]).
 *
 * Every write to [LastEngine] also writes here (see LastEngine.record*), so all four places that
 * record a CONNECTED engine are covered without touching them. Reading: [LastEngineReplay] asks
 * [recall] first and falls back to the global record.
 *
 * The VPN itself is never the key: while connected the active network IS the VPN, so the
 * underlying (non-VPN) network is looked up explicitly.
 */
object NetMemory {

    private const val PREFS = "net_memory"
    private const val KEY_MAP = "map"
    private const val MAX_NETWORKS = 24

    data class Net(val key: String, val kind: String, val label: String)

    /** The physical network the phone is on now (never the VPN), or null with no network. */
    fun current(context: Context): Net? = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        val nets = cm.allNetworks.mapNotNull { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@mapNotNull null
            n to caps
        }
        // Wi-Fi wins over cellular when both are up: Android routes through it.
        val pick = nets.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }
            ?: nets.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }
            ?: nets.firstOrNull { it.second.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) }
        pick?.let { (net, caps) ->
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                    val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                    val mccMnc = tm?.networkOperator.orEmpty()
                    val name = tm?.networkOperatorName.orEmpty()
                    Net(NetworkProfile.hashKey("cell|$mccMnc"), "cell", carrierLabel(mccMnc, name))
                }
                else -> {
                    val link = cm.getLinkProperties(net)
                    val gw = link?.routes?.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress.orEmpty()
                    val kind = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) "wifi" else "lan"
                    Net(NetworkProfile.hashKey("$kind|$gw"), kind, if (kind == "wifi") "Wi-Fi" else "LAN")
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    /** Iranian operators by MCC-MNC; anything else by the name the phone reports. */
    fun carrierLabel(mccMnc: String, fallback: String): String = when (mccMnc) {
        "43211", "43219" -> "همراه اول (MCI)"
        "43235", "43250" -> "ایرانسل (Irancell)"
        "43220" -> "رایتل (RighTel)"
        "43232" -> "تالیا (Taliya)"
        "43270" -> "TCI"
        else -> fallback.ifBlank { "Mobile" }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(context: Context): JSONObject =
        runCatching { JSONObject(prefs(context).getString(KEY_MAP, "{}") ?: "{}") }.getOrDefault(JSONObject())

    private fun save(context: Context, map: JSONObject) {
        // Keep the newest MAX_NETWORKS networks.
        if (map.length() > MAX_NETWORKS) {
            val keys = map.keys().asSequence().toList()
                .sortedBy { map.optJSONObject(it)?.optLong("at") ?: 0L }
            keys.take(map.length() - MAX_NETWORKS).forEach { map.remove(it) }
        }
        prefs(context).edit().putString(KEY_MAP, map.toString()).apply()
    }

    /** Called from [LastEngine] on every record. */
    fun remember(context: Context, record: LastEngine.Record) {
        val net = current(context) ?: return
        val o = JSONObject().put("at", System.currentTimeMillis()).put("kind", net.kind).put("label", net.label)
        when (record) {
            is LastEngine.Record.Xray -> o.put("type", "xray").put("uri", record.uri).put("nodeId", record.nodeId ?: "")
            is LastEngine.Record.Tunnel -> o.put("type", "tunnel").put("transport", record.transportId)
            is LastEngine.Record.OpenVpn -> o.put("type", "openvpn").put("profile", record.profileId).put("account", record.accountId)
        }
        val map = load(context)
        val prev = map.optJSONObject(net.key)
        o.put("count", if (prev != null && sameRecord(prev, o)) prev.optInt("count") + 1 else 1)
        map.put(net.key, o)
        save(context, map)
    }

    private fun sameRecord(a: JSONObject, b: JSONObject) =
        a.optString("type") == b.optString("type") && a.optString("uri") == b.optString("uri") &&
            a.optString("nodeId") == b.optString("nodeId") && a.optString("transport") == b.optString("transport") &&
            a.optString("profile") == b.optString("profile")

    /** What last worked on the network the phone is on now, or null when this network is new. */
    fun recall(context: Context): LastEngine.Record? {
        val net = current(context) ?: return null
        val o = load(context).optJSONObject(net.key) ?: return null
        return when (o.optString("type")) {
            "xray" -> o.optString("uri").takeIf { it.isNotBlank() }?.let { LastEngine.Record.Xray(it, o.optString("nodeId").ifBlank { null }) }
            "tunnel" -> o.optString("transport").takeIf { it.isNotBlank() }?.let { LastEngine.Record.Tunnel(it) }
            "openvpn" -> {
                val p = o.optString("profile"); val a = o.optString("account")
                if (p.isBlank() || a.isBlank()) null else LastEngine.Record.OpenVpn(p, a)
            }
            else -> null
        }
    }

    /** For the UI: label of the current network and a short name of what it remembers. */
    fun describeCurrent(context: Context): Pair<String, String?>? {
        val net = current(context) ?: return null
        val o = load(context).optJSONObject(net.key)
        val what = o?.let {
            when (it.optString("type")) {
                "tunnel" -> it.optString("transport")
                "openvpn" -> "OpenVPN"
                else -> it.optString("nodeId").ifBlank { "config" }
            }
        }
        return net.label to what
    }

    /** Forget the record of the current network (e.g. when it stops working). */
    fun forgetCurrent(context: Context) {
        val net = current(context) ?: return
        val map = load(context)
        map.remove(net.key)
        save(context, map)
    }

    fun clearAll(context: Context) {
        prefs(context).edit().remove(KEY_MAP).apply()
    }

    /** One remembered network, for the Smart Connect page's list. */
    data class Entry(val label: String, val kind: String, val what: String, val count: Int, val at: Long, val current: Boolean)

    /** Every network remembered, newest first. */
    fun entries(context: Context): List<Entry> {
        val map = load(context)
        val cur = current(context)?.key
        return map.keys().asSequence().mapNotNull { k ->
            map.optJSONObject(k)?.let { o ->
                Entry(
                    label = o.optString("label"),
                    kind = o.optString("kind"),
                    what = when (o.optString("type")) {
                        "tunnel" -> o.optString("transport")
                        "openvpn" -> "OpenVPN"
                        else -> o.optString("nodeId").ifBlank { "config" }
                    },
                    count = o.optInt("count", 1),
                    at = o.optLong("at"),
                    current = k == cur,
                )
            }
        }.sortedByDescending { it.at }.toList()
    }
}
