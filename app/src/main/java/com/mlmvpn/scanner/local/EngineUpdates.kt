package com.mlmvpn.scanner.local

import android.content.Context
import android.os.Build
import android.util.Log
import com.mlmvpn.scanner.net.DownloadArtifact
import com.mlmvpn.scanner.net.GithubNet
import com.mlmvpn.scanner.net.NetError
import com.mlmvpn.scanner.utils.tr
import com.mlmvpn.scanner.utils.waitUpTo
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * «آپدیت»: newer copies of the engines whose developers publish them, downloaded from the
 * developer's own release and nowhere else -- no MMA server, nothing in between.
 *
 *  * Aether: CluvexStudio/Aether's GitHub release, the `aether-android-<abi>.tar.gz` archive, checked
 *    against the digest the release publishes next to it (and GitHub's own digest of the asset).
 *  * Geph: Geph's own `metadata.yaml`, verified with Geph's minisign key (the key geph5-client itself
 *    hard-codes), which names the sha256 of Geph's Android APK; `lib/<abi>/libgeph.so` is taken out of
 *    that APK only after the APK's hash matched.
 *
 * Android 10+ refuses `exec()` of a file in the app's own data folder, so a downloaded engine is run
 * through the system's dynamic linker instead (`/system/bin/linker64 <file> <args…>`, see
 * [LocalEngines.command]): the linker is a system file, and it maps the program the same way it maps a
 * library. Before a new copy is used it is checked to be an ELF for this phone and position
 * independent, and it is started once with `--version`; a copy that does not start is never used.
 * «برگرداندن» deletes it, and the copy that came with the APK is used again.
 */
object EngineUpdates {

    private const val TAG = "EngineUpdates"

    /** An engine the screen can update. */
    data class Engine(val id: String, val title: String, val lib: String)

    val AETHER = Engine("aether", "Aether", "libaether.so")
    val GEPH = Engine("geph", "Geph", "libgeph.so")
    val UPDATABLE = listOf(AETHER, GEPH)

    /**
     * Every core the app runs, for the read-only part of the screen: whether this APK carries it.
     * The first of each pair is the screen's label, the second the library it lives in.
     */
    val BUNDLED: List<Pair<String, String>> = listOf(
        "Tunnel core (MASQUE · WireGuard · WARP-on-WARP)" to "libtunnelcore.so",
        "Xray" to "libgojni.so",
        "Psiphon" to "libpgjni.so",
        "Hysteria 2" to "libhysteria2.so",
        "AmneziaWG" to "libam-go.so",
        "URnetwork" to "liburnetwork.so",
        "obfs4 / lyrebird (Tor bridges)" to "libobfs4proxy.so",
        "Tor" to "libtor.so",
        "Lantern" to "liblantern.so",
        "tun2proxy" to "libtun2proxy.so",
        "tun2socks" to "libtun2socks.so",
    )

    // ── where a downloaded copy lives ───────────────────────────────────────────────────────────

    private fun dir(context: Context, id: String) = File(context.filesDir, "engines/$id")
    private fun versionFile(context: Context, id: String) = File(dir(context, id), "version")

    /** The downloaded copy in use, or null when the APK's own copy is used. */
    fun activeFile(context: Context, id: String, lib: String): File? {
        // The store's copy (CoreStore) lives in the same folder and has its own rule.
        if (CoreStore.managed(context, id)) return null
        val f = File(dir(context, id), lib)
        if (!(f.isFile && f.length() > 0 && versionFile(context, id).isFile)) return null
        // An app update that brought the same version or a newer one takes over by itself.
        val shipped = shippedVersion(context, id)
        val installed = installedVersion(context, id)
        if (shipped != null && installed != null && compareVersions(installed, shipped) <= 0) return null
        return f
    }

    /** Negative, zero or positive as [a] is older than, the same as, or newer than [b]. */
    fun compareVersions(a: String, b: String): Int {
        val x = a.split('.', '-', '+').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.', '-', '+').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun installedVersion(context: Context, id: String): String? =
        if (CoreStore.managed(context, id)) null
        else versionFile(context, id).takeIf { it.isFile }?.readText()?.trim()?.ifBlank { null }

    /** Go back to the copy in the APK. */
    fun remove(context: Context, id: String) {
        dir(context, id).deleteRecursively()
    }

    /** Whether the APK itself carries [lib] for this phone. */
    fun shipped(context: Context, lib: String): Boolean =
        File(context.applicationInfo.nativeLibraryDir, lib).exists()

    /** The version of each engine the APK was built with (assets/engines/versions.json, written by CI). */
    fun shippedVersion(context: Context, id: String): String? =
        // The store catalog the APK was built from is what jniLibs was laid out from (layout_cores.py).
        CoreStore.bundled(context).pkg(id)?.version?.ifBlank { null } ?: runCatching {
            val text = context.assets.open("engines/versions.json").use { it.readBytes().toString(Charsets.UTF_8) }
            JSONObject(text).optString(id).ifBlank { null }
        }.getOrNull()

    /** The version in use right now: the downloaded copy's, else the APK's. */
    fun currentVersion(context: Context, id: String): String? =
        CoreStore.installedVersion(context, id)?.takeIf { CoreStore.activeFile(context, id, libOf(id)) != null }
            ?: installedVersion(context, id)?.takeIf { activeFile(context, id, libOf(id)) != null }
            ?: shippedVersion(context, id)

    private fun libOf(id: String) = UPDATABLE.firstOrNull { it.id == id }?.lib ?: "lib$id.so"

    // ── finding the newest release ──────────────────────────────────────────────────────────────

    /** A newer copy found at the developer's own release. */
    data class Latest(
        val engine: Engine,
        val version: String,
        val artifact: DownloadArtifact,
        /** The engine's path inside the downloaded archive. */
        val inner: String,
    )

    private fun is64(): Boolean = android.os.Process.is64Bit()

    private fun apkAbi(): String = if (is64()) "arm64-v8a" else "armeabi-v7a"

    private fun supportedHere(): Boolean = Build.SUPPORTED_ABIS.any { it.startsWith("arm") }

    /** Blocking; call off the main thread. */
    fun check(context: Context, engine: Engine): Latest {
        if (!supportedHere()) throw NetError(tr("این موتور برای پردازندهٔ این گوشی منتشر نمی‌شود.", "This engine is not published for this phone's processor."))
        return when (engine.id) {
            AETHER.id -> checkAether(context)
            GEPH.id -> checkGeph(context)
            else -> throw NetError("unknown engine ${engine.id}")
        }
    }

    private fun checkAether(context: Context): Latest {
        val rel = GithubNet.latestRelease(context, "CluvexStudio/Aether")
        val name = "aether-android-${if (is64()) "arm64" else "armv7"}.tar.gz"
        val asset = rel.assets.firstOrNull { it.name == name }
            ?: throw NetError(tr("در آخرین انتشار Aether فایل اندروید این گوشی ($name) نیست.", "The latest Aether release has no Android file for this phone ($name)."))
        // The developer publishes the digest next to every archive; GitHub computes its own at upload.
        // Both must agree when both exist, and at least one must exist.
        val published = runCatching {
            GithubNet.getText(context, asset.url + ".sha256", 4096).trim().split(Regex("\\s+")).first().lowercase()
        }.getOrNull()?.takeIf { it.length == 64 }
        if (published != null && asset.sha256 != null && published != asset.sha256) {
            throw NetError(tr("هش منتشرشده با هش گیت‌هاب نمی‌خواند — دانلود نشد.", "The published digest does not match GitHub's — not downloaded."))
        }
        val sha = published ?: asset.sha256
            ?: throw NetError(tr("برای این فایل هشی منتشر نشده؛ بدون آن نصب نمی‌شود.", "No digest is published for this file; it is not installed without one."))
        return Latest(
            AETHER, rel.tag.removePrefix("v"),
            DownloadArtifact(name = name, urls = listOf(asset.url), sha256 = sha, size = asset.size, format = "tar.gz"),
            inner = "aether",
        )
    }

    private val GEPH_MIRRORS = listOf(
        "https://f001.backblazeb2.com/file/geph4-dl/geph-releases",
        "https://sos-ch-dk-2.exo.io/utopia/geph-releases-new",
    )
    /** Geph's minisign key, verbatim from geph5-client's updates.rs. */
    private const val GEPH_KEY = "RWSzEWRCN0AaNpPj+yw0zbOI87jI8PNpnCoITCroKQxRAANAzUawpph7"
    private const val GEPH_TRACK = "android-stable"

    private fun checkGeph(context: Context): Latest {
        var last: Exception? = null
        for (base in GEPH_MIRRORS) {
            try {
                val yaml = GithubNet.getText(context, "$base/metadata.yaml", 1 shl 20)
                val sig = GithubNet.getText(context, "$base/metadata.yaml.minisig", 4096)
                if (!Minisign.verify(yaml.toByteArray(Charsets.UTF_8), sig, GEPH_KEY)) {
                    throw NetError(tr("امضای فهرست انتشار Geph درست نیست — استفاده نشد.", "The signature on Geph's release list does not verify — not used."))
                }
                val entry = SignedManifestYaml.entry(yaml, GEPH_TRACK)
                    ?: throw NetError(tr("در فهرست Geph نسخهٔ اندروید نیست.", "Geph's list has no Android release."))
                return Latest(
                    GEPH, entry.version,
                    DownloadArtifact(
                        name = "geph-${entry.version}.apk",
                        urls = GEPH_MIRRORS.map { "$it/$GEPH_TRACK/${entry.version}/${entry.filename}" },
                        sha256 = entry.sha256, size = 0L, format = "raw",
                    ),
                    inner = "lib/${apkAbi()}/libgeph.so",
                )
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: NetError("no mirror")
    }

    /** Whether [latest] is newer than what is in use. Unknown current version: yes. */
    fun isNewer(context: Context, latest: Latest): Boolean {
        val cur = currentVersion(context, latest.engine.id) ?: return true
        return compareVersions(latest.version, cur) > 0
    }

    // ── installing ──────────────────────────────────────────────────────────────────────────────

    /**
     * Download, verify, check and start [latest] once; only then does it replace what is in use.
     * Blocking; throws with a sentence the screen can show as it is.
     */
    fun install(context: Context, latest: Latest, onProgress: (Long, Long) -> Unit, cancelled: () -> Boolean): String {
        val id = latest.engine.id
        val work = File(context.cacheDir, "engine-dl/$id").apply { mkdirs() }
        val archive = GithubNet.download(context, latest.artifact, File(work, latest.artifact.name), onProgress, cancelled)
        val staged = File(work, latest.engine.lib)
        staged.delete()
        when (latest.artifact.format) {
            "tar.gz" -> GithubNet.extract(archive, "tar.gz", mapOf(latest.inner to latest.engine.lib), work)
            else -> ZipFile(archive).use { zip ->
                val e = zip.getEntry(latest.inner)
                    ?: throw NetError(tr("فایل موتور برای این گوشی در بسته نبود (${latest.inner}).", "The engine for this phone was not in the package (${latest.inner})."))
                zip.getInputStream(e).use { input -> staged.outputStream().use { input.copyTo(it) } }
            }
        }
        checkElf(staged)?.let { staged.delete(); throw NetError(it) }
        staged.setReadable(true, true)
        val probe = probe(staged)
        if (!probe.first) {
            staged.delete()
            throw NetError(tr("نسخهٔ جدید روی این گوشی اجرا نشد؛ همان نسخهٔ قبلی می‌ماند.", "The new copy did not start on this phone; the previous one stays.") +
                probe.second.take(200).let { if (it.isBlank()) "" else "\n$it" })
        }
        // Swap in: the new file first, the version marker last, so a crash in between leaves the old state.
        val dest = dir(context, id).apply { mkdirs() }
        File(dest, "rev").delete()   // from here on this is the developer's copy, not the store's
        versionFile(context, id).delete()
        val target = File(dest, latest.engine.lib)
        target.delete()
        if (!staged.renameTo(target)) {
            staged.copyTo(target, overwrite = true); staged.delete()
        }
        versionFile(context, id).writeText(latest.version)
        archive.delete()
        Log.i(TAG, "$id ${latest.version} installed at ${target.absolutePath}")
        return latest.version
    }

    /** ELF machine numbers of the ABIs this app builds for. */
    private fun machineFor(abi: String): Int? = when (abi) {
        "arm64-v8a" -> 183
        "armeabi-v7a" -> 40
        "x86_64" -> 62
        "x86" -> 3
        else -> null
    }

    /** Null when [file] is a position-independent ELF this process can map; else why not. */
    fun checkElf(file: File): String? {
        val h = ByteArray(64)
        val n = file.inputStream().use { it.read(h) }
        if (n < 64) return tr("فایل ناقص است", "The file is truncated")
        if (h[0] != 0x7f.toByte() || h[1] != 'E'.code.toByte() || h[2] != 'L'.code.toByte() || h[3] != 'F'.code.toByte()) {
            return tr("فایل اجرایی اندروید نیست", "Not an Android executable")
        }
        val type = (h[16].toInt() and 0xff) or ((h[17].toInt() and 0xff) shl 8)
        val machine = (h[18].toInt() and 0xff) or ((h[19].toInt() and 0xff) shl 8)
        if (machine != machineFor(apkAbi())) return tr("برای پردازندهٔ این گوشی ساخته نشده", "Not built for this phone's processor")
        // ET_DYN (3) is what the linker can load; a static ET_EXEC (2) cannot go through it.
        if (type != 3) return tr("این فایل از راه لینکر اجرا نمی‌شود", "This file cannot be run through the linker")
        return null
    }

    /**
     * Start the engine once with `--version` through the linker. It STARTED if it printed something
     * that is not the linker's own complaint, or exited cleanly, or was still running at the end.
     */
    fun probe(file: File, args: List<String> = listOf("--version")): Pair<Boolean, String> = try {
        val p = ProcessBuilder(listOf(LocalEngines.linker(), file.absolutePath) + args)
            .redirectErrorStream(true).start()
        val out = StringBuffer()
        val reader = Thread {
            runCatching { p.inputStream.bufferedReader().forEachLine { if (out.length < 4000) out.append(it).append('\n') } }
        }.apply { isDaemon = true; start() }
        val exited = p.waitUpTo(8, TimeUnit.SECONDS)
        if (!exited) p.destroy()
        reader.join(1000)
        val text = out.toString()
        val linkerFailed = text.contains("CANNOT LINK", true) || text.contains("linker", true) && text.contains("error", true)
        val ok = !linkerFailed && (!exited || p.exitValue() == 0 || text.isNotBlank())
        ok to text
    } catch (e: Exception) {
        false to (e.message ?: "")
    }
}
