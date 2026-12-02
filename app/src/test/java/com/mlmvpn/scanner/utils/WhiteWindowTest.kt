package com.mlmvpn.scanner.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhiteWindowTest {

    @Test
    fun parseCandidatesTakesIpSniAndOptionalNote() {
        val list = WhiteWindow.parseCandidates(
            """
            1.2.3.4 example.com the usual window
            # a comment line

            5.6.7.8 svc.internal
            not-an-ip example.com
            9.9.9.9
            10.0.0.1 no-dot-sni
            """.trimIndent(),
        )
        assertEquals(2, list.size)
        assertEquals(WhiteWindow.Candidate("1.2.3.4", "example.com", "the usual window"), list[0])
        assertEquals(WhiteWindow.Candidate("5.6.7.8", "svc.internal", ""), list[1])
    }

    @Test
    fun wellKnownWindowIsDocumented() {
        assertEquals(1, WhiteWindow.WELL_KNOWN.size)
        assertEquals("104.19.229.21", WhiteWindow.WELL_KNOWN[0].ip)
        assertEquals("hcaptcha.com", WhiteWindow.WELL_KNOWN[0].sni)
    }

    @Test
    fun openWindowsKeepsOnlyTheOpen() {
        val a = WhiteWindow.Candidate("1.2.3.4", "a.com")
        val b = WhiteWindow.Candidate("5.6.7.8", "b.com")
        val c = WhiteWindow.Candidate("9.9.9.9", "c.com")
        val open = WhiteWindow.openWindows(
            listOf(a to WhiteWindow.Verdict.OPEN, b to WhiteWindow.Verdict.TIMEOUT, c to WhiteWindow.Verdict.REFUSED),
        )
        assertEquals(listOf(a), open)
    }

    @Test
    fun summarizeCountsAndEmptyIsADash() {
        assertEquals("—", WhiteWindow.summarize(emptyList()))
        val a = WhiteWindow.Candidate("1.2.3.4", "a.com")
        val b = WhiteWindow.Candidate("5.6.7.8", "b.com")
        val c = WhiteWindow.Candidate("9.9.9.9", "c.com")
        val text = WhiteWindow.summarize(
            listOf(a to WhiteWindow.Verdict.OPEN, b to WhiteWindow.Verdict.REFUSED, c to WhiteWindow.Verdict.TIMEOUT),
        )
        assertTrue(text, text.contains("باز: 1"))
        assertTrue(text, text.contains("بسته: 1"))
        assertTrue(text, text.contains("سکوت: 1"))
    }

    @Test
    fun probeRefusesAClosedPortOnLoopback() {
        // Nothing listens on 127.0.0.1:443 in the test environment; the probe must report the
        // refusal rather than throw. (If a stray TLS server were there, the handshake would fail
        // and the probe maps that to REFUSED too.)
        val verdict = WhiteWindow.probe(WhiteWindow.Candidate("127.0.0.1", "localhost.example"), timeoutMs = 2000)
        assertEquals(WhiteWindow.Verdict.REFUSED, verdict)
    }
}
