package com.mlmvpn.scanner.engines.configs

/** Do not mistake an already recorded measurement for a new item, even if its delay is missing. */
internal object UntestedPolicy {
    fun eligible(delay: Int, testedAt: Long): Boolean = delay == 0 && testedAt == 0L
}
