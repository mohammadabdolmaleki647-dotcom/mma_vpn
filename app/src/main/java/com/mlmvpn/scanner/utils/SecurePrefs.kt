package com.mlmvpn.scanner.utils

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted SharedPreferences for every file that holds credentials (panel tokens, node URIs,
 * engine passwords, subscription links, GST relay keys).
 *
 * ## Why a hand-rolled vault
 *
 * `androidx.security:security-crypto` is deprecated and its replacement (the Credentials API)
 * is not stable for prefs-shaped data; the Keystore AES-GCM primitive underneath is the same
 * either way, so this file IS that primitive: one key, generated in the TEE/StrongBox when the
 * device offers it, never leaving the Keystore, values stored as `enc1:<iv>:<ct>`.
 *
 * ## How a call site changes
 *
 * `context.getSharedPreferences("x", MODE_PRIVATE)` → `SecurePrefs.get(context, "x")`.
 * Reads and writes through the returned object are transparent: strings are decrypted on the
 * way out and encrypted on the way in, non-string values pass untouched. On first access the
 * file is migrated in place — every existing plaintext string is encrypted and a marker flag
 * is written — so no old value is ever left behind on disk.
 *
 * ## Failure behaviour
 *
 * If the Keystore key cannot be created or a value cannot be encrypted (broken keystore,
 * exotic firmware), the raw value is stored instead of throwing: availability wins over
 * secrecy for a VPN app whose whole job is to keep working. Every such fallback is logged.
 */
object SecurePrefs {

    private const val TAG = "SecurePrefs"
    internal const val MARKER = "__secure_prefs_v1"
    internal const val PREFIX = "enc1:"

    /** Open (and on first open, migrate) an encrypted prefs file. */
    fun get(context: Context, name: String): SharedPreferences {
        val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
        val wrapped = SecurePreferencesImpl(prefs, KeystoreCrypto)
        migrate(prefs, KeystoreCrypto)
        return wrapped
    }

    /**
     * Encrypt every plaintext string in [prefs] once. Idempotent: a value already carrying
     * [PREFIX] is skipped, so a second run (or two racing threads) never double-encrypts.
     * Internal so tests can drive it with a fake [Crypto].
     */
    internal fun migrate(prefs: SharedPreferences, crypto: Crypto) {
        if (prefs.getBoolean(MARKER, false)) return
        val edit = prefs.edit()
        var moved = 0
        for ((k, v) in prefs.all) {
            if (k == MARKER) continue
            if (v is String && !v.startsWith(PREFIX)) {
                val enc = crypto.enc(v)
                if (enc != null) {
                    edit.putString(k, enc)
                    moved++
                } else {
                    Log.w(TAG, "encrypt failed for '$k' — value kept plaintext")
                }
            }
        }
        edit.putBoolean(MARKER, true)
        if (!edit.commit()) Log.w(TAG, "migration commit failed for ${prefs}")
        else if (moved > 0) Log.i(TAG, "migrated $moved values in ${prefs.javaClass.simpleName}")
    }

    /** The crypto seam: production is [KeystoreCrypto], tests use a fake. */
    internal interface Crypto {
        /** Encrypt to a `enc1:`-prefixed string, or null if encryption is unavailable. */
        fun enc(plain: String): String?
        /** Decrypt an `enc1:` string; null means "not decryptable" (caller keeps raw). */
        fun dec(blob: String): String?
    }

    /** AES-256-GCM under a non-authentication-required Keystore key (API 23+, we are on 24). */
    internal object KeystoreCrypto : Crypto {
        private const val ALIAS = "mma_secure_prefs"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_LEN = 12
        private const val TAG_BITS = 128

        private val key: SecretKey? by lazy {
            runCatching {
                val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val existing = if (keyStore.containsAlias(ALIAS)) {
                    (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
                } else null
                existing
                    ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                        init(
                            KeyGenParameterSpec.Builder(
                                ALIAS,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                                .setKeySize(256)
                                .build(),
                        )
                        generateKey()
                    }
            }.onFailure { Log.w(TAG, "keystore key unavailable: $it") }.getOrNull()
        }

        override fun enc(plain: String): String? = runCatching {
            val k = key ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, k)
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            PREFIX + iv.toBase64Url() + ":" + ct.toBase64Url()
        }.onFailure { Log.w(TAG, "encrypt failed: $it") }.getOrNull()

        override fun dec(blob: String): String? = runCatching {
            if (!blob.startsWith(PREFIX)) return null
            val body = blob.removePrefix(PREFIX)
            val ivPart = body.substringBefore(':')
            val ctPart = body.substringAfter(':', "")
            if (ivPart.isEmpty() || ctPart.isEmpty()) return null
            val k = key ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(TAG_BITS, ivPart.fromBase64Url()))
            String(cipher.doFinal(ctPart.fromBase64Url()), Charsets.UTF_8)
        }.onFailure { Log.w(TAG, "decrypt failed: $it") }.getOrNull()
    }

    /**
     * A SharedPreferences whose string values are ciphertext at rest. Non-string values
     * (booleans, ints — never secrets in our files) pass through untouched, and the
     * listener API is forwarded so existing observers keep working.
     */
    internal class SecurePreferencesImpl(
        private val delegate: SharedPreferences,
        private val crypto: Crypto,
    ) : SharedPreferences {

        override fun getAll(): MutableMap<String, *> =
            HashMap(delegate.all).apply {
                for ((k, v) in this) {
                    if (v is String && v.startsWith(PREFIX)) {
                        crypto.dec(v)?.let { put(k, it) }
                    }
                }
            }

        override fun getString(key: String?, defValue: String?): String? {
            val v = delegate.getString(key, defValue) ?: return null
            return if (v.startsWith(PREFIX)) crypto.dec(v) ?: v else v
        }

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            val v = delegate.getStringSet(key, defValues) ?: return null
            return v.mapTo(LinkedHashSet()) { s ->
                if (s.startsWith(PREFIX)) crypto.dec(s) ?: s else s
            }
        }

        override fun getInt(key: String?, defValue: Int): Int = delegate.getInt(key, defValue)
        override fun getLong(key: String?, defValue: Long): Long = delegate.getLong(key, defValue)
        override fun getFloat(key: String?, defValue: Float): Float = delegate.getFloat(key, defValue)
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = delegate.getBoolean(key, defValue)
        override fun contains(key: String?): Boolean = delegate.contains(key)

        override fun edit(): SharedPreferences.Editor = SecureEditor(delegate.edit())

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            delegate.registerOnSharedPreferenceChangeListener(listener)
        }

        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {
            delegate.unregisterOnSharedPreferenceChangeListener(listener)
        }

        internal inner class SecureEditor(private val delegate: SharedPreferences.Editor) : SharedPreferences.Editor {
            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (value == null) { delegate.remove(key); return this }
                val enc = crypto.enc(value)
                if (enc == null) {
                    Log.w(TAG, "encrypt failed for '$key' — stored plaintext")
                    delegate.putString(key, value)
                } else delegate.putString(key, enc)
                return this
            }

            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor {
                if (values == null) { delegate.remove(key); return this }
                delegate.putStringSet(key, values.mapTo(LinkedHashSet()) { v ->
                    crypto.enc(v) ?: v
                })
                return this
            }

            override fun putInt(key: String?, value: Int) = delegate.putInt(key, value)
            override fun putLong(key: String?, value: Long) = delegate.putLong(key, value)
            override fun putFloat(key: String?, value: Float) = delegate.putFloat(key, value)
            override fun putBoolean(key: String?, value: Boolean) = delegate.putBoolean(key, value)
            override fun remove(key: String?) = delegate.remove(key)
            override fun clear() = delegate.clear()
            override fun commit(): Boolean = delegate.commit()
            override fun apply() = delegate.apply()
        }
    }
}

/** URL-safe Base64 without padding (no java.util.Base64: that is API 26, we are on 24). */
internal fun ByteArray.toBase64Url(): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    val out = StringBuilder(size * 4 / 3 + 4)
    var i = 0
    while (i + 2 < size) {
        val n = ((this[i].toInt() and 0xFF) shl 16) or ((this[i + 1].toInt() and 0xFF) shl 8) or (this[i + 2].toInt() and 0xFF)
        out.append(alphabet[(n shr 18) and 63]).append(alphabet[(n shr 12) and 63]).append(alphabet[(n shr 6) and 63]).append(alphabet[n and 63])
        i += 3
    }
    val rem = size - i
    if (rem == 1) {
        val n = (this[i].toInt() and 0xFF) shl 16
        out.append(alphabet[(n shr 18) and 63]).append(alphabet[(n shr 12) and 63])
    } else if (rem == 2) {
        val n = ((this[i].toInt() and 0xFF) shl 16) or ((this[i + 1].toInt() and 0xFF) shl 8)
        out.append(alphabet[(n shr 18) and 63]).append(alphabet[(n shr 12) and 63]).append(alphabet[(n shr 6) and 63])
    }
    return out.toString()
}

internal fun String.fromBase64Url(): ByteArray {
    val table = IntArray(128) { -1 }
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".forEachIndexed { i, c -> table[c.code] = i }
    val clean = filter { it != '=' && it.code < 128 && table[it.code] >= 0 }
    val out = ByteArray(clean.length * 3 / 4)
    var bits = 0
    var acc = 0
    var o = 0
    for (c in clean) {
        acc = (acc shl 6) or table[c.code]
        bits += 6
        if (bits >= 8) {
            bits -= 8
            out[o++] = ((acc shr bits) and 0xFF).toByte()
        }
    }
    return out.copyOf(o)
}
