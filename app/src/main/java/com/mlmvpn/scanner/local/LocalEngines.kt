package com.mlmvpn.scanner.local

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import java.io.File

/**
 * Running the engines: the APK's copy, or a newer one the «آپدیت» screen downloaded.
 *
 * Android 10+ refuses `exec()` of any file in an app's own data folder (W^X, targetSdk >= 29), so
 * every engine binary is packaged as `lib<name>.so` under `app/src/main/jniLibs/<abi>/` and lands in
 * nativeLibraryDir, the one place the system lets an app execute from.
 *
 * A newer copy comes from one of two places, and the first that applies wins:
 *  1. [CoreStore] -- MMA's signed store catalog; used while its rev is above the APK's.
 *  2. [EngineUpdates] -- Aether and Geph straight from their developers; used while its version is
 *     above the APK's.
 * A downloaded program is run through the system's dynamic linker (`linker64 <file> <args…>`); a
 * downloaded library is loaded with System.load from the app's files.
 */
object LocalEngines {

    private const val TAG = "LocalEngines"

    @SuppressLint("StaticFieldLeak") // the application context, never an activity
    @Volatile private var app: Context? = null

    /** Called once per process from MlmApp.onCreate. */
    fun init(context: Context) {
        app = context.applicationContext
    }

    /** The system's dynamic linker for this process: what a downloaded engine is run through. */
    fun linker(): String =
        if (android.os.Process.is64Bit()) "/system/bin/linker64" else "/system/bin/linker"

    /** The downloaded copy of [lib] in use, or null when the APK's own copy is used. */
    fun downloaded(context: Context, id: String, lib: String): File? =
        CoreStore.activeFile(context, id, lib) ?: EngineUpdates.activeFile(context, id, lib)

    /** The file that runs: the downloaded copy, else the APK's (which may not exist). */
    fun resolve(context: Context, id: String, lib: String): File =
        downloaded(context, id, lib) ?: file(context, lib)

    /**
     * The command that starts an EXEC engine (a PIE executable shipped as lib*.so): the copy the
     * «آپدیت» screen downloaded, through the linker, or the APK's own.
     */
    fun command(context: Context, id: String, lib: String): List<String> {
        downloaded(context, id, lib)?.let { return listOf(linker(), it.absolutePath) }
        return listOf(file(context, lib).absolutePath)
    }

    /** Whether an engine can be started at all on this phone: a downloaded copy or the APK's. */
    fun available(context: Context, id: String, lib: String): Boolean =
        CoreStore.tooOld(context, id) == null && (downloaded(context, id, lib) != null || file(context, lib).exists())

    /**
     * Load one JNI library by its short name (`mhrv_rs` for libmhrv_rs.so): the store's newer copy
     * when there is one, else the APK's.
     */
    fun loadLibrary(id: String, name: String) {
        val ctx = app
        val f = ctx?.let { downloaded(it, id, "lib$name.so") }
        if (f != null) {
            try {
                System.load(f.absolutePath)
                return
            } catch (e: Throwable) {
                // A downloaded copy that cannot be loaded must not take the engine down with it.
                Log.w(TAG, "downloaded lib$name.so did not load, using the APK's: ${e.message}")
            }
        }
        System.loadLibrary(name)
    }

    /**
     * Succeeds when the engine can run here, otherwise fails with a sentence the screen can show as
     * it is.
     */
    fun require(context: Context, id: String, lib: String) {
        CoreStore.tooOld(context, id)?.let { throw MissingEngine(id, lib, it) }
        if (!available(context, id, lib)) throw MissingEngine(id, lib)
    }

    class MissingEngine(val id: String, val lib: String, why: String? = null) : IllegalStateException(
        if (why != null) "«$id»: $why" else com.mlmvpn.scanner.utils.tr(
            "موتور «$id» روی این گوشی نیست ($lib). فهرست هسته‌ها و نصبشان در صفحهٔ «آپدیت» است.",
            "The «$id» engine is not on this phone ($lib). The «Update» screen lists the cores and installs them.",
        )
    )

    private fun file(context: Context, lib: String) = File(context.applicationInfo.nativeLibraryDir, lib)
}
