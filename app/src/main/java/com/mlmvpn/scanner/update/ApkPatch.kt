package com.mlmvpn.scanner.update

import android.content.Context
import com.mlmvpn.scanner.utils.tr
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.Inflater

/**
 * An app update without downloading the whole app: the new APK rebuilt on the phone from the APK
 * already installed plus a patch that carries only what changed (tools/store/apkpatch.py makes it).
 *
 * Android keeps the installed APK byte for byte (`applicationInfo.sourceDir`), and a release changes
 * a few of its entries -- the code, the resources, a core or two. Every entry whose bytes are the
 * same is copied from the installed file; only the rest travels. The rebuilt file must come out with
 * exactly the SHA-256 the release publishes for the full APK -- the signature inside it is the
 * release's own, untouched -- and only then does it go to the system installer, the same way a full
 * download does. Anything else and the update falls back to the full APK.
 *
 * Format (all little-endian): "MMAPATCH1\n", old sha256[32], new sha256[32], new size u64, then ops:
 * 1 COPY offset u64 length u64 | 2 RAW length u64 bytes | 3 ZRAW rawlen u64 zlen u64 zlib | 0 END.
 */
object ApkPatch {

    private val MAGIC = "MMAPATCH1\n".toByteArray(Charsets.US_ASCII)

    class BadPatch(message: String) : IOException(message)

    /** The installed APK. Split installs are not this app's case: the base is the whole app. */
    fun installedApk(context: Context): File = File(context.applicationInfo.sourceDir)

    private const val PREFS = "apk_patch"

    /**
     * SHA-256 of the installed APK. Hashing 150+ MB takes a moment, so the answer is kept for as long
     * as the file is the same file (same path, size and time).
     */
    fun installedSha256(context: Context): String? = runCatching {
        val f = installedApk(context)
        val key = "${f.absolutePath}|${f.length()}|${f.lastModified()}"
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getString(key, null)?.let { return it }
        val sha = sha256(f.inputStream())
        prefs.edit().clear().putString(key, sha).apply()
        sha
    }.getOrNull()

    /**
     * Rebuild [out] from [old] and [patch]. Throws [BadPatch] unless the result is exactly the APK
     * the patch names and [expectedSha256] (the release's digest of the full APK) agrees with it.
     */
    fun apply(old: File, patch: File, out: File, expectedSha256: String?, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        DataInputStream(patch.inputStream().buffered(1 shl 16)).use { p ->
            val magic = ByteArray(MAGIC.size)
            p.readFully(magic)
            if (!magic.contentEquals(MAGIC)) throw BadPatch("not an MMA patch")
            val oldSha = ByteArray(32).also { p.readFully(it) }
            val newSha = ByteArray(32).also { p.readFully(it) }
            val newSize = readLong(p)
            if (expectedSha256 != null && hex(newSha) != expectedSha256.lowercase()) {
                throw BadPatch(tr("این تکه برای نسخهٔ دیگری است.", "This patch is for a different version."))
            }
            if (sha256(old.inputStream()) != hex(oldSha)) {
                throw BadPatch(tr("این تکه برای برنامهٔ نصب‌شدهٔ دیگری است.", "This patch is for a different installed app."))
            }
            val md = MessageDigest.getInstance("SHA-256")
            var written = 0L
            val buf = ByteArray(1 shl 16)
            out.parentFile?.mkdirs()
            RandomAccessFile(old, "r").use { src ->
                out.outputStream().buffered(1 shl 16).use { dst ->
                    fun emit(b: ByteArray, n: Int) {
                        dst.write(b, 0, n); md.update(b, 0, n); written += n
                        if (written > newSize) throw BadPatch("longer than announced")
                    }
                    loop@ while (true) {
                        when (p.readUnsignedByte()) {
                            0 -> break@loop
                            1 -> {
                                val off = readLong(p)
                                var len = readLong(p)
                                if (off < 0 || len < 0 || off + len > src.length()) throw BadPatch("copy outside the installed APK")
                                src.seek(off)
                                while (len > 0) {
                                    val n = src.read(buf, 0, minOf(len, buf.size.toLong()).toInt())
                                    if (n <= 0) throw BadPatch("installed APK ended early")
                                    emit(buf, n); len -= n
                                }
                            }
                            2 -> {
                                var len = readLong(p)
                                while (len > 0) {
                                    val n = p.read(buf, 0, minOf(len, buf.size.toLong()).toInt())
                                    if (n <= 0) throw BadPatch("patch ended early")
                                    emit(buf, n); len -= n
                                }
                            }
                            3 -> {
                                val raw = readLong(p)
                                val zlen = readLong(p)
                                if (raw < 0 || raw > (64L shl 20) || zlen < 0 || zlen > (64L shl 20)) throw BadPatch("bad piece")
                                val z = ByteArray(zlen.toInt()).also { p.readFully(it) }
                                val inf = Inflater()
                                try {
                                    inf.setInput(z)
                                    val outBuf = ByteArray(raw.toInt())
                                    var got = 0
                                    while (got < outBuf.size) {
                                        val n = inf.inflate(outBuf, got, outBuf.size - got)
                                        if (n == 0 && (inf.finished() || inf.needsInput())) break
                                        got += n
                                    }
                                    if (got != outBuf.size) throw BadPatch("bad compressed piece")
                                    emit(outBuf, got)
                                } finally {
                                    inf.end()
                                }
                            }
                            else -> throw BadPatch("unknown op")
                        }
                        onProgress(written, newSize)
                    }
                }
            }
            if (written != newSize || !md.digest().contentEquals(newSha)) {
                out.delete()
                throw BadPatch(tr("فایل ساخته‌شده با نسخهٔ منتشرشده نمی‌خواند.", "The rebuilt file does not match the published version."))
            }
        }
    }

    private fun readLong(p: DataInputStream): Long {
        var v = 0L
        for (i in 0 until 8) v = v or ((p.readUnsignedByte().toLong()) shl (8 * i))
        return v
    }

    private fun sha256(input: InputStream): String = input.use {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = it.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        hex(md.digest())
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
}
