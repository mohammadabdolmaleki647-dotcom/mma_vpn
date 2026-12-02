package com.mlmvpn.scanner.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.random.Random

/**
 * DNS hijack detection (MMA, "Lab"): asks the SAME name of the phone's own resolver and of a
 * public one and compares the answers.
 *
 * During the shutdown the operator's resolver rewrote answers to a blackhole (10.10.34.34 was
 * the documented one) and ordinary resolvers returned the truth, which is exactly the difference
 * this checks. A clean pair means the local path is honest right now; HIJACK means do not trust
 * the network's DNS for anything (consider a trusted encrypted resolver).
 */
object DnsGuard {

    /** Resolvers of physical networks only; the Lab must not ask its own VPN. */
    fun systemResolvers(ctx: Context): List<String> = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION")
        cm.allNetworks.filter { n ->
            cm.getNetworkCapabilities(n)?.let {
                !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } == true
        }.flatMap { n -> cm.getLinkProperties(n)?.dnsServers.orEmpty() }
            .mapNotNull { it.hostAddress?.substringBefore('%') }
            .distinct()
    }.getOrDefault(emptyList())

    const val PUBLIC_RESOLVER = "8.8.8.8"

    /** Answers that are a rewrite, not an opinion: pointing here is a hijack by definition. */
    val BLACKHOLES = setOf("10.10.34.34")

    enum class Verdict { CLEAN, DIFFERENT, HIJACK, DEAD, NO_NETWORK }

    /** What one resolver answered an A query with. [ips] empty + [answered] = NXDOMAIN/NOERROR-with-no-data. */
    data class Answers(val ips: List<String>, val answered: Boolean, val rttMs: Int = 0)

    /**
     * The verdict from two vantage points. Pure -- the test drives it with crafted answers.
     *  - [system] null: the phone's resolver does not answer at all (DEAD when the public one
     *    does, NO_NETWORK when neither does).
     *  - a blackhole among the system's answers: HIJACK.
     *  - same answer set: CLEAN; anything else: DIFFERENT (not always malicious -- CDNs differ --
     *    but worth showing).
     */
    fun verdict(system: Answers?, public: Answers?): Verdict = when {
        system == null && public == null -> Verdict.NO_NETWORK
        system == null -> Verdict.DEAD
        system.ips.any { it in BLACKHOLES } -> Verdict.HIJACK
        public == null -> Verdict.DIFFERENT
        system.ips.toSet() == public.ips.toSet() -> Verdict.CLEAN
        else -> Verdict.DIFFERENT
    }

    /** A raw A query for [name] to one resolver (`ip` or `ip:port`). Null = no reply in time. */
    fun query(name: String, server: String, timeoutMs: Int = 2000): Answers? {
        val (host, port) = server.split(':', limit = 2).let { it[0] to (it.getOrNull(1)?.toIntOrNull() ?: 53) }
        val txId = Random.nextInt(0, 0x10000)
        val q = buildQuery(name, txId)
        return runCatching {
            DatagramSocket().use { sock ->
                sock.soTimeout = timeoutMs.coerceIn(200, 10_000)
                val target = InetAddress.getByName(host)
                val start = System.currentTimeMillis()
                sock.send(DatagramPacket(q, q.size, target, port))
                val buf = ByteArray(2048)
                val pkt = DatagramPacket(buf, buf.size)
                sock.receive(pkt)
                val rtt = (System.currentTimeMillis() - start).toInt().coerceAtLeast(0)
                parseA(pkt.data.copyOf(pkt.length), txId, name)?.copy(rttMs = rtt)
            }
        }.getOrNull()
    }

    /** The A query bytes (12-byte header + one question), transaction id [txId]. */
    fun buildQuery(name: String, txId: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write((txId ushr 8) and 0xff); out.write(txId and 0xff)
        out.write(0x01); out.write(0x00)          // RD
        out.write(0); out.write(1)                // QDCOUNT
        repeat(6) { out.write(0) }                // AN/NS/AR
        for (l in name.trimEnd('.').lowercase().split('.').filter { it.isNotEmpty() }) {
            val b = l.toByteArray(Charsets.US_ASCII)
            out.write(b.size); out.write(b)
        }
        out.write(0)
        out.write(0); out.write(1)                // type A
        out.write(0); out.write(1)                // IN
        return out.toByteArray()
    }

    private fun u16(b: ByteArray, off: Int) = ((b[off].toInt() and 0xff) shl 8) or (b[off + 1].toInt() and 0xff)

    /** The A records of a response to [buildQuery]; null when it is not an answer to it. */
    fun parseA(resp: ByteArray, txId: Int, name: String): Answers? = runCatching {
        if (resp.size < 12) return null
        if (u16(resp, 0) != txId) return null
        val flags = u16(resp, 2)
        if (flags and 0x8000 == 0) return null
        val rcode = flags and 0xf
        if (rcode == 3) return Answers(emptyList(), answered = false)     // NXDOMAIN
        val an = u16(resp, 6)
        var off = 12
        repeat(u16(resp, 4)) { off = skipName(resp, off) + 4 }
        val ips = mutableListOf<String>()
        repeat(an) {
            off = skipName(resp, off)
            val type = u16(resp, off); off += 2
            off += 2                                                      // class
            off += 4                                                      // ttl
            val rdlen = u16(resp, off); off += 2
            if (type == 1 && rdlen == 4) {
                ips += (0 until 4).joinToString(".") { (resp[off + it].toInt() and 0xff).toString() }
            }
            off += rdlen
        }
        Answers(ips, answered = true)
    }.getOrNull()

    private fun skipName(b: ByteArray, start: Int): Int {
        var off = start
        var guard = 0
        while (guard++ < 128) {
            if (off < 0 || off >= b.size) throw IllegalArgumentException("name overflow")
            val len = b[off].toInt() and 0xff
            if (len == 0) return off + 1
            if (len and 0xc0 == 0xc0) return off + 2
            off += 1 + len
        }
        throw IllegalArgumentException("name loop")
    }
}
