package com.mlmvpn.core.firewall

import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetAddress
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/** Best-effort, in-memory metadata sampling of blocked packets, never forwarding or recording payload. */
internal object BlockedPacketObserver {
    data class Entry(val destination: String, val protocol: String, val port: Int?, val size: Int)
    data class Snapshot(val enabled: Boolean = false, val available: Boolean = false, val entries: List<Entry> = emptyList())
    private val generation = AtomicLong()
    private val mutable = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = mutable

    @Synchronized
    fun start(pfd: ParcelFileDescriptor) {
        val duplicate = ParcelFileDescriptor.dup(pfd.fileDescriptor)
        val session = generation.incrementAndGet()
        mutable.value = Snapshot(enabled = true, available = true)
        Thread({
            val fd = duplicate.fileDescriptor
            val poll = StructPollfd().apply { this.fd = fd; events = OsConstants.POLLIN.toShort() }
            val packets = ArrayDeque<Entry>()
            val buffer = ByteArray(65535)
            var lastEmit = 0L
            var lastSample = 0L
            var dirty = false
            try {
                while (generation.get() == session) {
                    poll.revents = 0
                    val ready = Os.poll(arrayOf(poll), 500)
                    if (generation.get() != session) break
                    if (ready <= 0) {
                        if (dirty && SystemClock.elapsedRealtime() - lastEmit >= 500) {
                            publish(session, Snapshot(true, true, packets.toList().asReversed()))
                            lastEmit = SystemClock.elapsedRealtime(); dirty = false
                        }
                        continue
                    }
                    if ((poll.revents.toInt() and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) != 0) error("tun unavailable")
                    if ((poll.revents.toInt() and OsConstants.POLLIN) == 0) continue
                    val count = Os.read(fd, buffer, 0, buffer.size)
                    if (count <= 0) break
                    val now = SystemClock.elapsedRealtime()
                    // Drain all packets but retain at most one sample every 50 ms.
                    if (now - lastSample < 50) continue
                    lastSample = now
                    val item = parse(buffer, count) ?: continue
                    if (packets.size == 100) packets.removeFirst()
                    packets.addLast(item)
                    dirty = true
                    if (now - lastEmit >= 500) {
                        publish(session, Snapshot(true, true, packets.toList().asReversed()))
                        lastEmit = now; dirty = false
                    }
                }
            } catch (_: Exception) {
                publish(session, Snapshot(enabled = true, available = false))
            } finally {
                // Erase the working buffer, which transiently contained packet bytes.
                buffer.fill(0)
                runCatching { duplicate.close() }
            }
        }, "mma-blocked-packet-observer").apply { isDaemon = true; start() }
    }

    @Synchronized
    fun stop() { generation.incrementAndGet(); mutable.value = Snapshot() }

    @Synchronized
    private fun publish(session: Long, value: Snapshot) { if (generation.get() == session) mutable.value = value }

    /** No DNS resolution or payload decoding. Fragmented and extension-header ports are omitted. */
    private fun parse(b: ByteArray, n: Int): Entry? {
        if (n < 1) return null
        fun u(i: Int) = b[i].toInt() and 255
        val version = u(0) ushr 4
        val protocol: Int
        val offset: Int
        val destination: String
        val portsAllowed: Boolean
        when (version) {
            4 -> {
                if (n < 20) return null
                offset = (u(0) and 15) * 4
                if (offset < 20 || offset > n) return null
                protocol = u(9)
                destination = InetAddress.getByAddress(b.copyOfRange(16, 20)).hostAddress ?: return null
                // Later fragments do not contain a transport header.
                portsAllowed = ((u(6) and 0x1f) == 0 && u(7) == 0)
            }
            6 -> {
                if (n < 40) return null
                offset = 40
                protocol = u(6)
                destination = InetAddress.getByAddress(b.copyOfRange(24, 40)).hostAddress ?: return null
                // Only decode ports when TCP/UDP is the immediate next header.
                portsAllowed = true
            }
            else -> return null
        }
        val label = when (protocol) { 6 -> "TCP"; 17 -> "UDP"; 1 -> "ICMP"; 58 -> "ICMPv6"; else -> "IP/$protocol" }
        val port = if (portsAllowed && (protocol == 6 || protocol == 17) && offset + 4 <= n) (u(offset + 2) shl 8) or u(offset + 3) else null
        return Entry(destination, label, port, n)
    }
}
