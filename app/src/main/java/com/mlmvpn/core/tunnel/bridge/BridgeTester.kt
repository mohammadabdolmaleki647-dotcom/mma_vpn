package com.mlmvpn.core.tunnel.bridge

import android.content.Context
import com.mlmvpn.scanner.local.LocalEngines
import com.mlmvpn.scanner.utils.waitUpTo
import com.mlmvpn.scanner.utils.killHard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** A fresh, isolated Tor instance with exactly one bridge, not a TCP or TLS reachability probe.
 * A TCP dial time is measured only after bootstrap, NOT an ICMP or gameplay ping. */
internal object BridgeTester {
    enum class Outcome { OK, FAILED, NEEDS_IPV6, UNAVAILABLE }
    data class Result(val outcome: Outcome, val rttMs: Long?)

    // Full bootstraps consume bandwidth and processes; never start hundreds simultaneously.
    private const val TIMEOUT_SECONDS = 120L
    private fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    suspend fun testAll(context: Context, bridges: List<TorBridge>, ipv6: Boolean,
                        onEach: (TorBridge, Result) -> Unit) = coroutineScope {
        val gate = Semaphore(2)
        bridges.map { b -> async(Dispatchers.IO) { gate.withPermit {
            val result = test(context, b, ipv6)
            onEach(b, result)
        } } }.awaitAll()
    }

    suspend fun test(context: Context, b: TorBridge, ipv6: Boolean): Result = withContext(Dispatchers.IO) {
        if (b.transport == BridgeTransport.VANILLA || b.transport == BridgeTransport.OBFS4) {
            if (b.family == IpFamily.V6 && !ipv6) return@withContext Result(Outcome.NEEDS_IPV6, null)
        }
        if (!LocalEngines.available(context, "tor", "libtor.so") ||
            (b.transport.wire != null && !LocalEngines.available(context, "lyrebird", "libobfs4proxy.so"))) {
            return@withContext Result(Outcome.UNAVAILABLE, null)
        }
        val base = File(context.cacheDir, "bridge-validation").apply { mkdirs() }
        val dir = runCatching { File.createTempFile("probe-", "", base).also { it.delete(); check(it.mkdir()) } }.getOrNull()
            ?: return@withContext Result(Outcome.UNAVAILABLE, null)
        var process: Process? = null
        try {
            val torrc = File(dir, "torrc")
            val ptCommand = LocalEngines.command(context, "lyrebird", "libobfs4proxy.so")
            torrc.writeText(buildString {
                appendLine("DataDirectory ${quote(dir.absolutePath)}")
                appendLine("ClientOnly 1")
                appendLine("SocksPort auto")
                appendLine("Log notice stdout")
                appendLine("SafeLogging 1")
                appendLine("UseBridges 1")
                b.transport.wire?.let { transport ->
                    appendLine("ClientTransportPlugin $transport exec ${ptCommand.joinToString(" ") { quote(it) }}")
                }
                appendLine("Bridge ${b.line}")
            })
            val builder = ProcessBuilder(LocalEngines.command(context, "tor", "libtor.so") + listOf("-f", torrc.absolutePath))
            builder.redirectErrorStream(true)
            builder.environment()["HOME"] = dir.absolutePath
            val child = builder.start()
            process = child
            val done = CountDownLatch(1)
            val success = AtomicBoolean(false)
            Thread({
                try {
                    child.inputStream.bufferedReader().useLines { lines -> lines.forEach { line ->
                        if (line.contains("Bootstrapped 100%")) { success.set(true); done.countDown() }
                    } }
                } catch (_: Exception) {
                } finally { done.countDown() }
            }, "bridge-validation-output").apply { isDaemon = true; start() }
            runInterruptible { done.await(TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            if (success.get()) Result(Outcome.OK, tcpLatency(b))
            else Result(Outcome.FAILED, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            Result(Outcome.UNAVAILABLE, null)
        } finally {
            process?.let { p ->
                runCatching { p.destroy(); if (!p.waitUpTo(2, TimeUnit.SECONDS)) p.killHard() }
            }
            runCatching { dir.deleteRecursively() }
        }
    }
    private fun tcpLatency(b: TorBridge): Long? = try {
        java.net.Socket().use { socket ->
            val destination = java.net.InetSocketAddress(b.dialHost, b.dialPort)
            val start = System.nanoTime()
            socket.connect(destination, 3000)
            (System.nanoTime() - start) / 1_000_000
        }
    } catch (_: Exception) { null }

}
