package com.mlmvpn.scanner.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Hy2Test {
    @Test fun parsesFullLink() {
        val c = Hy2Link.parse("hy2://p%40ss@example.com:443,20000-30000/?sni=a.example.com&obfs=salamander&obfs-password=x&hop-interval=10&upmbps=50#My%20HY2")!!
        assertEquals("hysteria2", c.protocol)
        assertEquals("p@ss", c.uuid)
        assertEquals("example.com", c.address)
        assertEquals(443, c.port)
        assertEquals("443,20000-30000", c.hopPorts)
        assertEquals(10, c.hopInterval)
        assertEquals("salamander", c.obfs)
        assertEquals(50, c.upMbps)
        assertEquals("My HY2", c.name)
    }

    @Test fun mportWins() {
        val c = Hy2Link.parse("hysteria2://pw@1.2.3.4:8443?mport=20000-50000")!!
        assertEquals(8443, c.port)
        assertEquals("20000-50000", c.hopPorts)
    }

    @Test fun ipv6AndDefaults() {
        val c = Hy2Link.parse("hy2://pw@[2001:db8::1]")!!
        assertEquals("2001:db8::1", c.address)
        assertEquals(443, c.port)
        assertTrue(c.hopPorts.isEmpty())
    }

    @Test fun refusesUnknownObfsAndMissingPassword() {
        assertNull(Hy2Link.parse("hy2://pw@h.com:443?obfs=gecko"))
        assertNull(Hy2Link.parse("hy2://pw@h.com:443?obfs=salamander"))
    }

    @Test fun pin() {
        assertEquals("", Hy2Link.pin("abc"))
        assertEquals(64, Hy2Link.pin("AB:".repeat(32)).length)
    }
}
