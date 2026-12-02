package com.mlmvpn.scanner.utils

/**
 * Persian or English, following the language the user picked.
 *
 * MMA: this lived in the store package (store/GithubNet.kt) and nearly a hundred screens imported it
 * from there. The store is gone, so it lives here now.
 */
fun tr(fa: String, en: String): String =
    if (AppLocaleManager.isFarsi()) fa else en
