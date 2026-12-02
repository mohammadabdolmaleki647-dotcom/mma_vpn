package com.mlmvpn.scanner.lan

/** Parse an HTTP proxy absolute-form target without resolving DNS on the sharing phone. */
internal object HttpProxyTarget {
    data class Target(val host: String, val port: Int, val path: String)

    fun parse(text: String): Target? {
        val uri = runCatching { java.net.URI(text) }.getOrNull() ?: return null
        if (!uri.scheme.equals("http", ignoreCase = true) || uri.userInfo != null || uri.fragment != null) return null
        val host = uri.host?.removePrefix("[")?.removeSuffix("]") ?: return null
        val port = if (uri.port == -1) 80 else uri.port
        if (host.isEmpty() || port !in 1..65535) return null
        val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        return Target(host, port, path)
    }
}
