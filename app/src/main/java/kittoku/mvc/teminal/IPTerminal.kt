package kittoku.mvc.teminal

import android.os.ParcelFileDescriptor
import kittoku.mvc.SharedBridge
import kittoku.mvc.extension.move
import kittoku.mvc.extension.toInetAddress
import kittoku.mvc.unit.ETHERNET_HEADER_SIZE
import kittoku.mvc.unit.ETHER_TYPE_IPv4
import kittoku.mvc.unit.IPv4_VERSION_AND_HEADER_LENGTH
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer


internal class IPTerminal(private val bridge: SharedBridge) {
    private var fd: ParcelFileDescriptor? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null

    private val mutex = Mutex()

    internal fun initializeBuilder() {
        val builder = bridge.service.Builder()

        val prefixLength = bridge.subnetMask.let {
            val buffer = ByteBuffer.wrap(it)
            buffer.int.countOneBits()
        }

        builder.addAddress(bridge.assignedIpAddress.toInetAddress(), prefixLength)
        builder.addRoute("0.0.0.0", 0)

        bridge.dnsServerIpAddress?.also {
            builder.addDnsServer(it.toInetAddress())
        }

        builder.setBlocking(true)
        builder.setMtu(bridge.internalEthernetMTU)
        applySplitTunnel(builder)

        fd = builder.establish()
        inputStream = FileInputStream(fd!!.fileDescriptor)
        outputStream = FileOutputStream(fd!!.fileDescriptor)
    }
    
    /**
     * The app-wide split tunnel (Settings > Advanced VPN), as every other engine applies it. This
     * app stays inside, as on the AmneziaWG path: its own sockets to the server are protected, and
     * the connection check asks through the tunnel.
     */
    private fun applySplitTunnel(builder: android.net.VpnService.Builder) {
        val service = bridge.service
        // Layer 2 (address exclusions) stays here — it depends on how this terminal builds
        // its routes. Layer 1 (apps) is one policy for every engine, see SplitTunnel; this
        // path keeps itself inside on purpose (protected server sockets + the check rides
        // the tunnel).
        com.mlmvpn.core.tunnel.SmartIranRoute.excludeIranRoutes(service, builder)
        com.mlmvpn.core.tunnel.SplitTunnel.applyAppLayer(service, builder, selfInside = true)
    }

    internal suspend fun retrievePacket(buffer: ByteBuffer) {
        while (true) {
            yield()

            buffer.clear()
            buffer.put(bridge.defaultGatewayMacAddress)
            buffer.put(bridge.clientMacAddress)
            buffer.putShort(ETHER_TYPE_IPv4)
            val readLength = inputStream!!.read(buffer.array(), buffer.position(), bridge.internalEthernetMTU)
            buffer.move(readLength)
            buffer.flip()

            if (buffer.get(ETHERNET_HEADER_SIZE) == IPv4_VERSION_AND_HEADER_LENGTH) break // send only IPv4 packet
        }
    }

    internal suspend fun writePacket(start: Int, size: Int, src: ByteArray) { // packets are discarded until VPN has been established
        mutex.withLock {
            outputStream?.write(src, start, size)
        }
    }

    internal fun close() {
        fd?.close()
    }
}