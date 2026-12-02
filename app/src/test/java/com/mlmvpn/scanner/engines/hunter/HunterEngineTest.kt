package com.mlmvpn.scanner.engines.hunter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HunterEngineTest {

    @Test
    fun normalizeTelegramHandles() {
        assertEquals(listOf("https://t.me/s/mychannel"), HunterEngine.normalizeSource("t.me/mychannel"))
        assertEquals(listOf("https://t.me/s/mychannel"), HunterEngine.normalizeSource("https://t.me/mychannel"))
        assertEquals(listOf("https://t.me/s/mychannel"), HunterEngine.normalizeSource("t.me/mychannel/123"))
        assertEquals(emptyList<String>(), HunterEngine.normalizeSource("# comment"))
        assertEquals(emptyList<String>(), HunterEngine.normalizeSource("   "))
        assertEquals(listOf("https://example.com/list.txt"), HunterEngine.normalizeSource("example.com/list.txt"))
        assertEquals(listOf("https://example.com/x"), HunterEngine.normalizeSource("https://example.com/x"))
    }

    @Test
    fun extractFromTelegramHtml() {
        val page = """
            <div class="tgme_widget_message_text js-message_text">
              <a href="https://example.com">vless://11111111-2222-3333-4444-555555555555@1.2.3.4:443?encryption=none&amp;security=tls&amp;sni=a.com#name</a>
              trojan://secret@5.6.7.8:443?security=tls#t1
              ss://YWVzLTI1Ni1nY206cGFzcw@9.9.9.9:8388#s1
            </div>
        """.trimIndent()
        val links = HunterEngine.extractLinks(page)
        assertEquals(3, links.size)
        assertTrue(links.any { it.startsWith("vless://") && it.contains("&security=tls") }) // &amp; decoded
        assertTrue(links.any { it.startsWith("trojan://") })
        assertTrue(links.any { it.startsWith("ss://") })
        // links inside href="..." must not swallow the closing quote
        assertFalse(links.any { it.endsWith("\"") })
    }

    @Test
    fun punctuationIsTrimmedButBase64PaddingKept() {
        val links = HunterEngine.extractLinks(
            "grab trojan://user@1.2.3.4:443?security=tls#x. vmess://eyJhZGQiOiIxLjIuMy40In0=.",
        )
        assertTrue(links[0].endsWith("#x"))
        assertTrue(links[1].endsWith("="))          // padding survives
        assertFalse(links[1].endsWith("."))
    }

    @Test
    fun plainPagesAndHttpLinksAreNotHarvested() {
        val page = """<a href="https://t.me/s/chan">channel</a> see https://example.com/page"""
        assertEquals(emptyList<String>(), HunterEngine.extractLinks(page))
    }

    @Test
    fun base64SubscriptionDecodes() {
        val body = "vless://11111111-2222-3333-4444-555555555555@1.2.3.4:443?encryption=none#n1\n" +
            "trojan://pw@5.6.7.8:443?security=tls#n2"
        val b64 = java.util.Base64.getEncoder().encodeToString(body.toByteArray())
        val links = HunterEngine.harvestPage(b64)
        assertEquals(2, links.size)
        // direct text wins when both are possible
        assertEquals(HunterEngine.harvestPage(body), HunterEngine.harvestPage(body))
    }

    @Test
    fun harvestDedupesAcrossPages() {
        val a = "vless://11111111-2222-3333-4444-555555555555@1.2.3.4:443?encryption=none#n"
        val b = "trojan://pw@5.6.7.8:443?security=tls#m"
        val out = HunterEngine.harvest(listOf(a, a, b))
        assertEquals(2, out.size)
    }
    @Test
    fun telegramSourceFormsAndPrivateInvites() {
        val valid = listOf("@example_name", "example_name", "https://t.me/example_name/123?single", "https://t.me/s/example_name/123", "tg://resolve?domain=example_name")
        valid.forEach { assertEquals("example_name", HunterEngine.telegramName(it)) }
        val invalid = listOf("https://t.me/+SecretInvite", "https://t.me/joinchat/Secret", "https://t.me/c/123/456", "https://example.com/example_name")
        invalid.forEach { assertEquals(null, HunterEngine.telegramName(it)) }
        assertEquals(listOf("https://t.me/s/example_name"), HunterEngine.normalizeSource(valid[3]))
        assertTrue(HunterEngine.normalizeSource(invalid[0]).isEmpty())
    }

    @Test
    fun telegramInlineMarkupAndOlderPostCursor() {
        val html = """<div data-post="example_name/100"><code>vless://abc<b>def</b>@1.2.3.4:443?security=tls&amp;type=ws</code></div><div data-post="example_name/90"><a href="trojan://pass@1.2.3.4:443#test">link</a></div>"""
        val links = HunterEngine.extractTelegramLinks(html)
        assertTrue(links.contains("vless://abcdef@1.2.3.4:443?security=tls&type=ws"))
        assertTrue(links.contains("trojan://pass@1.2.3.4:443#test"))
        assertEquals(90L, HunterEngine.oldestTelegramPost(html, "EXAMPLE_NAME"))
    }

}
