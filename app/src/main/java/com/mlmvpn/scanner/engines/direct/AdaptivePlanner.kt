package com.mlmvpn.scanner.engines.direct

/** Pure selection logic for the experimental serverless mode. No network access here. */
internal object AdaptivePlanner {
    data class Sample(val technique: String, val latencyMs: List<Long?>)
    data class Plan(val fallback: String, val perSite: List<String?>)

    /** Highest coverage wins fallback; the fastest successful technique wins each site. */
    fun choose(samples: List<Sample>, siteCount: Int): Plan? {
        if (siteCount <= 0) return null
        val eligible = samples.filter { sample -> sample.latencyMs.take(siteCount).any { it != null && it >= 0 } }
        if (eligible.isEmpty()) return null
        val fallback = eligible.sortedWith(
            compareByDescending<Sample> { it.latencyMs.take(siteCount).count { ms -> ms != null && ms >= 0 } }
                .thenBy { it.latencyMs.take(siteCount).filterNotNull().filter { ms -> ms >= 0 }.sum() }
        ).first().technique
        val sites = (0 until siteCount).map { i ->
            eligible.mapNotNull { sample ->
                sample.latencyMs.getOrNull(i)?.takeIf { it >= 0 }?.let { sample.technique to it }
            }.minByOrNull { it.second }?.first
        }
        return Plan(fallback, sites)
    }
}
