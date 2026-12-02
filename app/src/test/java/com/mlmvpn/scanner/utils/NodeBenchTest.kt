package com.mlmvpn.scanner.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataOutputStream
import java.net.ServerSocket

class NodeBenchTest {

    private fun t(host: String, port: Int) = NodeBench.Target(host, port)
    private fun ok(target: NodeBench.Target, rtt: Int) = NodeBench.Result(target, rtt)
    private fun dead(target: NodeBench.Target) = NodeBench.Result(target, null, "timeout")

    @Test
    fun parseTargetForms() {
        assertEquals(t("1.2.3.4", 443), NodeBench.parseTarget("1.2.3.4"))
        assertEquals(t("example.com", 8443), NodeBench.parseTarget("  example.com:8443  "))
        assertEquals(t("::1", 8080), NodeBench.parseTarget("[::1]:8080"))
        assertEquals(t("::1", 443), NodeBench.parseTarget("[::1]"))
        assertEquals(t("bare-host", 443), NodeBench.parseTarget("bare-host"))
        assertNull(NodeBench.parseTarget("example.com:99999"))
        assertNull(NodeBench.parseTarget("example.com:0"))
        assertNull(NodeBench.parseTarget("host:port"))   // port not a number
        assertNull(NodeBench.parseTarget(""))
        assertNull(NodeBench.parseTarget("1.2.3.4:80:443")) // two colons, not bracketed v6
    }

    @Test
    fun parseTargetsSplitsAndDistincts() {
        val list = NodeBench.parseTargets("a.com\nx:99999\nb.com:8080, a.com")
        assertEquals(listOf(t("a.com", 443), t("b.com", 8080)), list)
    }

    @Test
    fun rankPutsAliveFirstSortedByRttThenFailures() {
        val rows = listOf(
            dead(t("dead", 443)),
            ok(t("slow", 443), 900),
            ok(t("fast", 443), 50),
            ok(t("mid", 443), 200),
        )
        val ranked = NodeBench.rank(rows)
        assertEquals(listOf("fast", "mid", "slow", "dead"), ranked.map { it.target.host })
    }

    @Test
    fun pruneDropsFailuresAndTheSlowest() {
        val rows = (1..20).map { NodeBench.Result(t("t$it", 443), if (it == 3) null else it * 10, if (it == 3) "x" else null) }
        val kept = NodeBench.prune(rows, maxRttMs = 800, keep = 20)
        assertEquals(19, kept.size)
        assertTrue(kept.none { it.target.host == "t3" })

        val over = (1..5).map { ok(t("s$it", 443), 1000 + it) } + ok(t("ok", 443), 100)
        val kept2 = NodeBench.prune(over, maxRttMs = 800, keep = 20)
        assertEquals(listOf("ok"), kept2.map { it.target.host })
    }

    @Test
    fun pruneHonoursTheKeepLimitInRankOrder() {
        val rows = (1..5).map { ok(t("t$it", 443), it * 10) }
        val kept = NodeBench.prune(rows, maxRttMs = 800, keep = 2)
        assertEquals(listOf("t1", "t2"), kept.map { it.target.host })
    }

    @Test
    fun tcpLatencyMeasuresLocalListenerAndFailsClosed() {
        val server = ServerSocket(0)
        val port = server.localPort
        Thread {
            try {
                val s = server.accept()
                DataOutputStream(s.getOutputStream()).apply {
                    write(byteArrayOf(0x16, 0x03, 0x01, 0x00, 0x04, 0x00, 0x00, 0x00, 0x00)); flush()
                }
                s.close()
            } catch (_: Exception) {}
        }.start()
        try {
            val rtt = NodeBench.tcpLatency(t("127.0.0.1", port), timeoutMs = 3000)
            assertTrue("rtt=$rtt", rtt != null && rtt >= 0 && rtt < 3000)
        } finally {
            server.close()
        }
        val deadPort = ServerSocket(0).let { s -> s.localPort.also { s.close() } }
        assertNull(NodeBench.tcpLatency(t("127.0.0.1", deadPort), timeoutMs = 1500))
    }

    @Test
    fun runMeasuresEveryTarget() {
        val server = ServerSocket(0)
        val port = server.localPort
        Thread {
            try { server.accept().close() } catch (_: Exception) {}
        }.start()
        try {
            val results = NodeBench.run(listOf(t("127.0.0.1", port), t("127.0.0.1", 1)), timeoutMs = 1500)
            assertEquals(2, results.size)
            assertTrue(results[0].ok)
        } finally {
            server.close()
        }
    }
}
