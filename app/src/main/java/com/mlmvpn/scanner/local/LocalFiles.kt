package com.mlmvpn.scanner.local

import android.content.Context
import java.io.InputStream

/**
 * The files the app ships: worker scripts, geo data, seed lists — all under `assets/`.
 *
 * MMA: these calls used to go through the store (StoreFiles), which preferred a copy it had
 * downloaded from the original developer's signed channel or from upstream GitHub. MMA has no
 * store: what is in the APK is what runs. To update a worker or a data file, replace it in
 * `app/src/main/assets/` and build again.
 */
object LocalFiles {

    fun open(context: Context, asset: String): InputStream = context.assets.open(asset)

    fun readText(context: Context, asset: String): String =
        open(context, asset).bufferedReader().use { it.readText() }
}
