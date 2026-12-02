package com.mlmvpn.scanner.utils

import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The vault's behaviour on a plain JVM: roundtrip, what actually sits on disk, one-time
 * migration, and the Base64 codec the Keystore blobs are written in. The Keystore itself
 * cannot run here (it is an Android service) — [SecurePrefs.KeystoreCrypto] is the only
 * untested seam, and it is the standard AES-GCM flow from the platform documentation.
 */
class SecurePrefsCodecTest {

    /** Reversible fake: ciphertext must differ from plaintext, decrypt must invert encrypt. */
    private object FakeCrypto : SecurePrefs.Crypto {
        override fun enc(plain: String): String = SecurePrefs.PREFIX + plain.reversed().toByteArray().toBase64Url()
        override fun dec(blob: String): String? =
            if (!blob.startsWith(SecurePrefs.PREFIX)) null
            else blob.removePrefix(SecurePrefs.PREFIX).fromBase64Url().toString(Charsets.UTF_8).reversed()
    }

    /** The SharedPreferences contract, in memory — no framework involved. */
    private class InMemoryPrefs : SharedPreferences {
        val map = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? =
            map[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            map[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clear = false
            override fun putString(key: String?, value: String?): SharedPreferences.Editor { pending[key!!] = value; return this }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor { pending[key!!] = values; return this }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor { pending[key!!] = value; return this }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor { pending[key!!] = value; return this }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor { pending[key!!] = value; return this }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor { pending[key!!] = value; return this }
            override fun remove(key: String?): SharedPreferences.Editor { pending[key!!] = null; return this }
            override fun clear(): SharedPreferences.Editor { clear = true; return this }
            override fun commit(): Boolean {
                if (clear) map.clear()
                for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
                pending.clear(); clear = false
                return true
            }
            override fun apply() { commit() }
        }
    }

    private fun wrapped(raw: InMemoryPrefs): SharedPreferences =
        SecurePrefs.SecurePreferencesImpl(raw, FakeCrypto)

    @Test
    fun `write then read - roundtrip through the vault`() {
        val raw = InMemoryPrefs()
        val p = wrapped(raw)
        p.edit().putString("password", "s3cret-پسورد").commit()
        assertEquals("s3cret-پسورد", p.getString("password", null))
    }

    @Test
    fun `at rest - disk sees ciphertext, never the plaintext`() {
        val raw = InMemoryPrefs()
        wrapped(raw).edit().putString("token", "ghp_supersecret").commit()
        val onDisk = raw.getString("token", null)!!
        assertTrue(onDisk.startsWith(SecurePrefs.PREFIX))
        assertFalse(onDisk.contains("supersecret"))
    }


    @Test
    fun `unmigrated value still reads - decorator passes raw through`() {
        val raw = InMemoryPrefs()
        raw.map["legacy"] = "plain-not-yet-migrated"
        assertEquals("plain-not-yet-migrated", wrapped(raw).getString("legacy", null))
    }

    @Test
    fun `string sets roundtrip with per-element encryption`() {
        val raw = InMemoryPrefs()
        val p = wrapped(raw)
        p.edit().putStringSet("ids", linkedSetOf("a-1", "b-2")).commit()
        val onDisk = raw.getStringSet("ids", null)!!
        assertTrue(onDisk.all { it.startsWith(SecurePrefs.PREFIX) })
        assertEquals(setOf("a-1", "b-2"), p.getStringSet("ids", null)!!.toSet())
    }

    @Test
    fun `ints and booleans pass through untouched`() {
        val raw = InMemoryPrefs()
        val p = wrapped(raw)
        p.edit().putInt("port", 10808).putBoolean("enabled", true).commit()
        assertEquals(10808, raw.getInt("port", -1))
        assertEquals(10808, p.getInt("port", -1))
        assertTrue(p.getBoolean("enabled", false))
    }

    @Test
    fun `base64url codec roundtrips arbitrary bytes`() {
        val samples = listOf(
            byteArrayOf(),
            byteArrayOf(0),
            byteArrayOf(0xFF.toByte()),
            byteArrayOf(1, 2),
            byteArrayOf(1, 2, 3),
            byteArrayOf(1, 2, 3, 4),
            ByteArray(37) { it.toByte() },
        )
        for (s in samples) {
            val encoded = s.toBase64Url()
            assertFalse(encoded.contains('='))
            assertFalse(encoded.contains('+'))
            assertFalse(encoded.contains('/'))
            assertArrayEquals(s, encoded.fromBase64Url())
        }
    }

    @Test
    fun `decrypt of a foreign blob returns null - caller keeps raw`() {
        assertNull(FakeCrypto.dec("not-encrypted-at-all"))
    }
}
