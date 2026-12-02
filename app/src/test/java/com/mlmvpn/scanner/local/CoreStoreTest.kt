package com.mlmvpn.scanner.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The store list as phones get it: the real catalog #1 and its signature, made by
 * tools/store/publish_cores.py with the MMA store key and checked here with the app's own verifier.
 */
class CoreStoreTest {

    private fun fixture(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("store/$name")!!.use { it.readBytes() }

    @Test
    fun theCatalogSignatureVerifiesWithTheAppsKey() {
        val text = fixture("catalog.json")
        val sig = String(fixture("catalog.json.minisig"), Charsets.UTF_8)
        assertTrue(Minisign.verify(text, sig, CoreStore.PUBLIC_KEY))
        val tampered = text.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        assertFalse(Minisign.verify(tampered, sig, CoreStore.PUBLIC_KEY))
    }

    @Test
    fun parsesEveryPackageWithBothDigests() {
        val cat = CoreStore.parse(String(fixture("catalog.json"), Charsets.UTF_8))
        assertEquals(1L, cat.sequence)
        val tor = cat.pkg("tor")
        assertNotNull(tor)
        assertEquals("0.4.9.11", tor!!.version)
        assertEquals(26, tor.minSdk)
        val arm64 = tor.abis["arm64-v8a"]!!.single()
        assertEquals("libtor.so", arm64.lib)
        assertEquals("6da94506f49438222a67908c6bab410c02c77ac34e71a2548d6c43efbd35b6da", arm64.sha256)
        assertEquals(64, arm64.gzSha256.length)
        assertEquals(listOf("libtunnelcore.so", "libtunneljni.so"), cat.pkg("tunnelcore")!!.abis["armeabi-v7a"]!!.map { it.lib })
        for (p in cat.packages) {
            assertTrue(p.id, p.rev >= 1)
            assertTrue(p.id, p.abis.isNotEmpty())
            if (p.kind == "lib") assertFalse(p.id, p.updatable)
        }
    }
}
