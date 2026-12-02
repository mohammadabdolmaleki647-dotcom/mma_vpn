package com.mlmvpn.scanner.lan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HttpProxyTargetTest {
    @Test fun keepsRootQueryAndEncodedPath() {
        assertEquals(HttpProxyTarget.Target("example.com", 80, "/?q=a%2Fb"), HttpProxyTarget.parse("http://example.com?q=a%2Fb"))
        assertEquals(HttpProxyTarget.Target("example.com", 8080, "/a%2Fb?k=v"), HttpProxyTarget.parse("http://example.com:8080/a%2Fb?k=v"))
    }
    @Test fun ipv6AndInvalidTargets() {
        assertEquals(HttpProxyTarget.Target("2001:db8::1", 80, "/"), HttpProxyTarget.parse("http://[2001:db8::1]/"))
        assertNull(HttpProxyTarget.parse("http://example.com:99999/"))
        assertNull(HttpProxyTarget.parse("http://user:pass@example.com/"))
        assertNull(HttpProxyTarget.parse("https://example.com/"))
    }
}
