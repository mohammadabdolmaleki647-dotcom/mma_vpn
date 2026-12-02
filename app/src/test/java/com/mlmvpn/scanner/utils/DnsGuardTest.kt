package com.mlmvpn.scanner.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The DNS guard's verdict: two vantage points on the same name, and the two shapes an
 * intercepting resolver produces (the documented blacklist IP, or a mismatched answer set).
 */
class DnsGuardTest {

    private fun a(ips: List<String>, answered: Boolean = true) = DnsGuard.Answers(ips, answered)

    // -- verdict (pure) --------------------------------------------------------

    @Test
    fun sameAnswersAreClean() {
        val sys = a(listOf("1.2.3.4", "5.6.7.8"))
        val pub = a(listOf("5.6.7.8", "1.2.3.4"))   // order must not matter
        assertEquals(DnsGuard.Verdict.CLEAN, DnsGuard.verdict(sys, pub))
    }

    @Test
    fun blackholeIsHijackEvenWhenPublicAgrees() {
        val sys = a(listOf("10.10.34.34"))
        val pub = a(listOf("10.10.34.34"))
        assertEquals(DnsGuard.Verdict.HIJACK, DnsGuard.verdict(sys, pub))
    }

    @Test
    fun differentAnswerSetsAreDifferent() {
        assertEquals(DnsGuard.Verdict.DIFFERENT, DnsGuard.verdict(a(listOf("1.1.1.1")), a(listOf("2.2.2.2"))))
        assertEquals(DnsGuard.Verdict.DIFFERENT, DnsGuard.verdict(a(listOf("1.1.1.1")), a(listOf("1.1.1.1", "2.2.2.2"))))
    }

    @Test
    fun missingSidesHaveTheirOwnVerdicts() {
        assertEquals(DnsGuard.Verdict.NO_NETWORK, DnsGuard.verdict(null, null))
        assertEquals(DnsGuard.Verdict.DEAD, DnsGuard.verdict(null, a(listOf("1.1.1.1"))))
        assertEquals(DnsGuard.Verdict.DIFFERENT, DnsGuard.verdict(a(listOf("1.1.1.1")), null))
    }

    // -- wire format -----------------------------------------------------------

    @Test
    fun buildQueryHasA12ByteHeaderAndTheRightId() {
        val q = DnsGuard.buildQuery("example.com", 0x1234)
        assertTrue(q.size > 16)
        assertEquals(0x12, q[0].toInt() and 0xff)
        assertEquals(0x34, q[1].toInt() and 0xff)
        assertEquals(1, q[5].toInt())          // QDCOUNT = 1
        assertEquals(0, q[6].toInt())          // ANCOUNT = 0
        // ends with type A + class IN
        assertEquals(0, q[q.size - 4].toInt())
        assertEquals(1, q[q.size - 3].toInt())
        assertEquals(0, q[q.size - 2].toInt())
        assertEquals(1, q[q.size - 1].toInt())
    }

    private fun dnsHeader(txId: Int, flags: Int, qd: Int, an: Int): ByteArray {
        val b = ByteArray(12)
        b[0] = (txId shr 8).toByte(); b[1] = txId.toByte()
        b[2] = (flags shr 8).toByte(); b[3] = flags.toByte()
        b[4] = (qd shr 8).toByte(); b[5] = qd.toByte()
        b[6] = (an shr 8).toByte(); b[7] = an.toByte()
        return b
    }

    private fun question(name: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (l in name.split('.').filter { it.isNotEmpty() }) {
            out.write(l.length); out.write(l.toByteArray(Charsets.US_ASCII))
        }
        out.write(0); out.write(0); out.write(1); out.write(0); out.write(1)
        return out.toByteArray()
    }

    private fun answerA(ip: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(0xC0); out.write(0x0C)                       // pointer to the question name
        out.write(0); out.write(1)                             // type A
        out.write(0); out.write(1)                             // class IN
        repeat(4) { out.write(0) }                             // ttl
        out.write(0); out.write(4)                             // rdlength
        ip.split('.').forEach { out.write(it.toInt()) }
        return out.toByteArray()
    }

    @Test
    fun parseAReadsTheAddresses() {
        val resp = dnsHeader(0x4321, 0x8180, 1, 1) + question("example.com") + answerA("104.16.1.2")
        val parsed = DnsGuard.parseA(resp, 0x4321, "example.com")
        assertTrue(parsed != null && parsed.answered)
        assertEquals(listOf("104.16.1.2"), parsed!!.ips)
    }

    @Test
    fun parseARejectsWrongIdAndNonAnswers() {
        val resp = dnsHeader(0x4321, 0x8180, 1, 1) + question("example.com") + answerA("1.2.3.4")
        assertNull(DnsGuard.parseA(resp, 0x9999, "example.com"))         // wrong transaction id
        val query = dnsHeader(0x4321, 0x0100, 1, 0) + question("example.com")
        assertNull(DnsGuard.parseA(query, 0x4321, "example.com"))        // a question, not an answer
        assertNull(DnsGuard.parseA(ByteArray(4), 0x4321, "example.com")) // short packet
    }

    @Test
    fun parseANxdomainIsAnAnswerWithoutAddresses() {
        val resp = dnsHeader(7, 0x8183, 1, 0) + question("nope.example.com")
        val parsed = DnsGuard.parseA(resp, 7, "nope.example.com")
        assertTrue(parsed != null && !parsed.answered && parsed.ips.isEmpty())
    }

    @Test
    fun parseAZeroAnswersIsEmptyButAnswered() {
        val resp = dnsHeader(8, 0x8180, 1, 0) + question("example.com")
        val parsed = DnsGuard.parseA(resp, 8, "example.com")
        assertTrue(parsed != null && parsed.answered && parsed.ips.isEmpty())
    }
}
