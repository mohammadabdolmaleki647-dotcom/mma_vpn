package com.mlmvpn.scanner.local

import android.content.Context
import android.os.Build
import android.util.Log
import com.mlmvpn.scanner.net.DownloadArtifact
import com.mlmvpn.scanner.net.GithubNet
import com.mlmvpn.scanner.net.NetError
import com.mlmvpn.scanner.utils.tr
import org.json.JSONObject
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * «آپدیت»'s store: every native package of the app -- each engine core -- published and updated on
 * its own, without a new APK.
 *
 * The list is MMA's signed catalog (`store/catalog.json` in the public releases repository, signed
 * with the MMA store key -- minisign, the scheme [Minisign] already checks for Geph). For every
 * package it names a `rev`, and per processor the files with two digests: of the download (.gz) and of
 * the library inside it. The files themselves are assets of that repository's `store` release.
 *
 * The APK carries the catalog it was built from (assets/store/catalog.json -- CI lays jniLibs out from
 * exactly that file, tools/store/layout_cores.py), so the phone always knows which rev it already has:
 *
 *  * a package is offered only when the signed catalog's rev is higher than both the APK's and the
 *    copy already downloaded;
 *  * a downloaded copy is used only while its rev is higher than the APK's -- once an app update
 *    brings the same core or a newer one, the APK's copy wins by itself and nothing is left stale.
 *
 * Before a downloaded copy is used, every file is checked against both digests and to be an ELF
 * for this phone; a program is started once (`--version` or the like) through the linker. A copy that
 * fails any of that is never used. «برگرداندن» deletes it.
 *
 * Free and server-less: the catalog and the files are plain GitHub files; nothing is sent anywhere.
 */
object CoreStore {

    private const val TAG = "CoreStore"

    /** The MMA store key (public half). Its secret half never enters a repository. */
    const val PUBLIC_KEY = "RWTLh5B34uRo5ZlS5m3y0aBIi0e/3SmTdlMsODCkt66HFJnsoto92ijJ"

    // The signed engine catalog remains on the established store. The APK release feed is
    // configured separately so this public source repository can publish app updates.
    private const val REPO = "mahdima7999/mma-releases"

    /** Three ways to the same two files: one being filtered is not the end of it. */
    private fun urls(file: String) = listOf(
        "https://raw.githubusercontent.com/$REPO/main/store/$file",
        "https://github.com/$REPO/raw/main/store/$file",
        "https://cdn.jsdelivr.net/gh/$REPO@main/store/$file",
    )

    data class LibFile(
        val lib: String,
        val url: String,
        val gzSha256: String,
        val gzSize: Long,
        val sha256: String,
        val size: Long,
    )

    data class Pkg(
        val id: String,
        val titleFa: String,
        val titleEn: String,
        /** exec | jni | lib */
        val kind: String,
        val updatable: Boolean,
        val version: String,
        val rev: Int,
        val minApp: Int,
        val minSdk: Int,
        val probe: List<String>,
        val source: String,
        val published: String,
        val abis: Map<String, List<LibFile>>,
        /** Not in any APK: downloaded from the store only when the user asks for it (the big cores). */
        val onDemand: Boolean = false,
    ) {
        val title: String get() = tr(titleFa, titleEn)

        /** This phone's files, or null when the package is not published for its processor. */
        fun filesHere(): List<LibFile>? = abis[abi()]

        /** Download size on this phone. */
        fun downloadSize(): Long = filesHere()?.sumOf { it.gzSize } ?: 0L
    }

    data class Catalog(val sequence: Long, val issued: String, val packages: List<Pkg>) {
        fun pkg(id: String) = packages.firstOrNull { it.id == id }
    }

    /** The ABI of this process's libraries (what nativeLibraryDir holds). */
    fun abi(): String = if (android.os.Process.is64Bit()) "arm64-v8a" else "armeabi-v7a"

    // ── the catalog ─────────────────────────────────────────────────────────────────────────────

    /**
     * Packages whose engine left the app (1.4.5: the ones that only worked with a server address or a
     * config the user had to type in). Published catalogs still list them for older versions; this
     * build neither shows nor downloads them.
     */
    val RETIRED: Set<String> = setOf(
        "direct", "singbox", "hysteria1", "tuic", "juicity", "mieru", "shadowtls", "anytls", "brook", "bale", "ssh",
    )

    fun parse(text: String): Catalog {
        val o = JSONObject(text)
        if (o.optString("format") != "mma-store-1") throw NetError(tr("فهرست استور شناخته نشد.", "The store list is not recognised."))
        val list = o.getJSONArray("packages")
        val pkgs = (0 until list.length()).map { i ->
            val p = list.getJSONObject(i)
            val abis = mutableMapOf<String, List<LibFile>>()
            p.optJSONObject("abis")?.let { a ->
                for (abi in a.keys()) {
                    val files = a.getJSONArray(abi)
                    abis[abi] = (0 until files.length()).map { j ->
                        val f = files.getJSONObject(j)
                        LibFile(
                            f.getString("lib"), f.getString("url"), f.getString("gz_sha256").lowercase(), f.optLong("gz_size"),
                            f.getString("sha256").lowercase(), f.optLong("size"),
                        )
                    }
                }
            }
            val probe = p.optJSONArray("probe")
            Pkg(
                id = p.getString("id"),
                titleFa = p.optString("title_fa", p.getString("id")),
                titleEn = p.optString("title_en", p.getString("id")),
                kind = p.optString("kind", "exec"),
                updatable = p.optBoolean("updatable", true),
                version = p.optString("version"),
                rev = p.optInt("rev"),
                minApp = p.optInt("min_app"),
                minSdk = p.optInt("min_sdk"),
                probe = if (probe == null) emptyList() else (0 until probe.length()).map { probe.getString(it) },
                source = p.optString("source"),
                published = p.optString("published"),
                abis = abis,
                onDemand = p.optBoolean("on_demand", false),
            )
        }.filter { it.id !in RETIRED }
        return Catalog(o.optLong("sequence"), o.optString("issued"), pkgs)
    }

    @Volatile private var bundledCache: Catalog? = null

    /** The catalog this APK was built from. */
    fun bundled(context: Context): Catalog = bundledCache ?: runCatching {
        parse(context.assets.open("store/catalog.json").use { it.readBytes().toString(Charsets.UTF_8) })
    }.getOrElse { Catalog(0, "", emptyList()) }.also { bundledCache = it }

    fun bundledRev(context: Context, id: String): Int = bundled(context).pkg(id)?.takeIf { !it.onDemand }?.rev ?: 0

    /** An on-demand package this phone has not downloaded: offered as a download, not as an update. */
    fun notDownloaded(context: Context, pkg: Pkg): Boolean = pkg.onDemand && installedRev(context, pkg.id) == null

    /** The catalog entry for [id], freshest first: the last fetched list, else the APK's. */
    fun known(context: Context, id: String): Pkg? = cached(context)?.pkg(id) ?: bundled(context).pkg(id)

    private fun storeDir(context: Context) = File(context.filesDir, "store").apply { mkdirs() }
    private fun cacheFile(context: Context) = File(storeDir(context), "catalog.json")
    private fun cacheSig(context: Context) = File(storeDir(context), "catalog.json.minisig")

    /** The last signed catalog fetched, checked again as it is read; null when there is none. */
    @Volatile private var cachedMemo: Pair<Long, Catalog?>? = null

    /** The last fetched list, checked once per file version (screens ask for it on every frame). */
    fun cached(context: Context): Catalog? {
        val f = cacheFile(context)
        val stamp = if (f.isFile) f.lastModified() xor f.length() else -1L
        cachedMemo?.let { if (it.first == stamp) return it.second }
        val cat = if (stamp == -1L) null else runCatching {
            val text = f.readText()
            if (!Minisign.verify(text.toByteArray(Charsets.UTF_8), cacheSig(context).readText(), PUBLIC_KEY)) null
            else parse(text)
        }.getOrNull()
        cachedMemo = stamp to cat
        return cat
    }

    /**
     * Fetch the signed catalog. Blocking; throws with a sentence the screen can show as it is.
     * A catalog older than one already seen is refused, so an old list cannot be replayed to bring
     * back a core that was replaced.
     */
    fun fetch(context: Context): Catalog {
        var last: Exception? = null
        val floor = maxOf(cached(context)?.sequence ?: 0L, bundled(context).sequence)
        for ((textUrl, sigUrl) in urls("catalog.json").zip(urls("catalog.json.minisig"))) {
            try {
                val text = GithubNet.getText(context, textUrl, 2 shl 20)
                val sig = GithubNet.getText(context, sigUrl, 4096)
                if (!Minisign.verify(text.toByteArray(Charsets.UTF_8), sig, PUBLIC_KEY)) {
                    throw NetError(tr("امضای فهرست استور درست نیست — استفاده نشد.", "The store list's signature does not verify — not used."))
                }
                val cat = parse(text)
                if (cat.sequence < floor) {
                    throw NetError(tr("این فهرست از فهرستی که قبلاً دیده شده قدیمی‌تر است.", "This list is older than one already seen."))
                }
                cacheFile(context).writeText(text)
                cacheSig(context).writeText(sig)
                cachedMemo = null
                return cat
            } catch (e: Exception) {
                Log.d(TAG, "catalog from $textUrl: ${e.message}")
                last = e
            }
        }
        throw last ?: NetError("no catalog")
    }

    // ── what is in use ──────────────────────────────────────────────────────────────────────────

    private fun dir(context: Context, id: String) = File(context.filesDir, "engines/$id")
    private fun revFile(context: Context, id: String) = File(dir(context, id), "rev")
    private fun versionFile(context: Context, id: String) = File(dir(context, id), "version")

    /** Whether the downloaded copy of [id], if any, came from this store (and not from its developer). */
    fun managed(context: Context, id: String): Boolean = revFile(context, id).isFile

    fun installedRev(context: Context, id: String): Int? =
        revFile(context, id).takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()

    fun installedVersion(context: Context, id: String): String? =
        if (managed(context, id)) versionFile(context, id).takeIf { it.isFile }?.readText()?.trim() else null

    /**
     * The store's downloaded copy of [lib] in use, or null. Only while its rev is above the APK's:
     * an app update that carries the same rev or a newer one takes over by itself.
     */
    fun activeFile(context: Context, id: String, lib: String): File? {
        val rev = installedRev(context, id) ?: return null
        if (rev <= bundledRev(context, id)) return null
        val f = File(dir(context, id), lib)
        return if (f.isFile && f.length() > 0) f else null
    }

    /** Whether this phone can run [pkg] at all. Null when it can; else why not. */
    fun unsupported(pkg: Pkg): String? = when {
        Build.VERSION.SDK_INT < pkg.minSdk -> tr(
            "به اندروید ${androidName(pkg.minSdk)} یا بالاتر نیاز دارد.",
            "Needs Android ${androidName(pkg.minSdk)} or newer.",
        )
        pkg.filesHere() == null -> tr("برای پردازندهٔ این گوشی منتشر نشده.", "Not published for this phone's processor.")
        else -> null
    }

    /** The lowest Android version a bundled package needs, when this phone is below it; else null. */
    fun tooOld(context: Context, id: String): String? {
        val p = bundled(context).pkg(id) ?: cached(context)?.pkg(id) ?: return null
        return if (Build.VERSION.SDK_INT < p.minSdk) unsupported(p) else null
    }

    fun androidName(sdk: Int): String = when (sdk) {
        21, 22 -> "5"; 23 -> "6"; 24, 25 -> "7"; 26, 27 -> "8"; 28 -> "9"; 29 -> "10"; 30 -> "11"
        31, 32 -> "12"; 33 -> "13"; 34 -> "14"; 35 -> "15"; else -> "API $sdk"
    }

    /** The release number without the per-ABI offset build.gradle adds to split APKs. */
    private fun appCode(): Int = com.mlmvpn.scanner.BuildConfig.VERSION_CODE

    /** The rev this phone uses now: the downloaded copy's when it is active, else the APK's. */
    fun currentRev(context: Context, id: String): Int {
        val b = bundledRev(context, id)
        val i = installedRev(context, id) ?: 0
        return maxOf(b, i)
    }

    /** Whether [pkg] (from the signed catalog) is newer than what this phone uses, and can be taken here. */
    fun isUpdate(context: Context, pkg: Pkg): Boolean =
        pkg.updatable && pkg.rev > currentRev(context, pkg.id) && unsupported(pkg) == null &&
            pkg.minApp <= appCode()

    /** Back to the APK's copy. */
    fun remove(context: Context, id: String) {
        dir(context, id).deleteRecursively()
    }

    // ── installing ──────────────────────────────────────────────────────────────────────────────

    /** Download, verify, check and (for a program) start [pkg] once; only then is it used. Blocking. */
    fun install(context: Context, pkg: Pkg, onProgress: (Long, Long) -> Unit, cancelled: () -> Boolean = { false }): String {
        unsupported(pkg)?.let { throw NetError(it) }
        val files = pkg.filesHere()!!
        val work = File(context.cacheDir, "store-dl/${pkg.id}").apply { deleteRecursively(); mkdirs() }
        val total = files.sumOf { it.gzSize }
        var before = 0L
        val staged = mutableListOf<Pair<LibFile, File>>()
        try {
            for (f in files) {
                val gz = GithubNet.download(
                    context,
                    DownloadArtifact(name = "${pkg.id}-r${pkg.rev}-${f.lib}.gz", urls = listOf(f.url), sha256 = f.gzSha256, size = f.gzSize, format = "raw"),
                    File(work, "${f.lib}.gz"),
                    { got, _ -> onProgress(before + got, total) },
                    cancelled,
                )
                before += f.gzSize
                val out = File(work, f.lib)
                GZIPInputStream(gz.inputStream().buffered()).use { input -> out.outputStream().use { input.copyTo(it) } }
                gz.delete()
                if (out.length() != f.size || GithubNet.sha256(out) != f.sha256) {
                    throw NetError(tr("فایل «${f.lib}» با فهرست امضاشده نمی‌خواند — نصب نشد.", "«${f.lib}» does not match the signed list — not installed."))
                }
                EngineUpdates.checkElf(out)?.let { throw NetError("${f.lib}: $it") }
                staged += f to out
            }
            if (pkg.kind == "exec") {
                val (_, main) = staged.first()
                val probe = EngineUpdates.probe(main, pkg.probe.ifEmpty { listOf("--version") })
                if (!probe.first) {
                    throw NetError(
                        tr("نسخهٔ جدید روی این گوشی اجرا نشد؛ همان نسخهٔ قبلی می‌ماند.", "The new copy did not start on this phone; the previous one stays.") +
                            probe.second.take(200).let { if (it.isBlank()) "" else "\n$it" },
                    )
                }
            }
            // Swap in: the files first, the rev marker last, so a crash in between leaves the old state.
            val dest = dir(context, pkg.id)
            dest.deleteRecursively()
            dest.mkdirs()
            for ((f, file) in staged) {
                val target = File(dest, f.lib)
                if (!file.renameTo(target)) file.copyTo(target, overwrite = true)
                target.setReadable(true, true)
            }
            versionFile(context, pkg.id).writeText(pkg.version)
            revFile(context, pkg.id).writeText(pkg.rev.toString())
            Log.i(TAG, "${pkg.id} r${pkg.rev} (${pkg.version}) installed")
            return pkg.version
        } finally {
            work.deleteRecursively()
        }
    }
}
