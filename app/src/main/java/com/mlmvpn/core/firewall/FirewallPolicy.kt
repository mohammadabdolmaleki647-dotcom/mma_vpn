package com.mlmvpn.core.firewall

/** Pure preparation of the exact app allowlist, never an all-device fallback. */
internal object FirewallPolicy {
    fun selected(packages: Set<String>, ownPackage: String): List<String> =
        packages.asSequence().filter { it.isNotBlank() && it != ownPackage }.sorted().toList()
}
