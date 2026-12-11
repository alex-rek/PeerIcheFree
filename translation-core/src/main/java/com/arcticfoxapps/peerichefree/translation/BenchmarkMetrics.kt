package com.arcticfoxapps.peerichefree.translation

import kotlin.math.ceil

data class LatencySummary(val totalMs: Long, val medianMs: Long, val p95Ms: Long, val maxMs: Long)
/** Nearest-rank percentiles; totals include each completed batch exactly once. */
fun summarizeLatencies(values: List<Long>): LatencySummary {
    require(values.isNotEmpty() && values.all { it >= 0 })
    val sorted = values.sorted()
    fun percentile(p: Double) = sorted[(ceil(p * sorted.size).toInt() - 1).coerceAtLeast(0)]
    return LatencySummary(values.sum(), percentile(0.5), percentile(0.95), sorted.last())
}
fun throughputPerSecond(items: Int, elapsedMs: Long): Double {
    require(items >= 0 && elapsedMs >= 0)
    return if (elapsedMs == 0L) 0.0 else items * 1000.0 / elapsedMs
}
