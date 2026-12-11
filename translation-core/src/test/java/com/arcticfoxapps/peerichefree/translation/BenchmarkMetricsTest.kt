package com.arcticfoxapps.peerichefree.translation
import org.junit.Assert.*
import org.junit.Test

class BenchmarkMetricsTest {
    @Test fun percentileUsesTheSlowTailEvenWithFewBatches() {
        val result = summarizeLatencies((1L..30L).toList().reversed())
        assertEquals(465L, result.totalMs); assertEquals(15L, result.medianMs)
        assertEquals(29L, result.p95Ms); assertEquals(30L, result.maxMs)
    }
    @Test fun oneBatchHasConsistentPercentiles() {
        assertEquals(LatencySummary(12,12,12,12), summarizeLatencies(listOf(12L)))
    }
    @Test fun computesRateFromWallTime() { assertEquals(5.0, throughputPerSecond(20,4000),0.0001) }
    @Test fun zeroTimeIsNotInfiniteRate() { assertEquals(0.0, throughputPerSecond(20,0),0.0) }
    @Test(expected=IllegalArgumentException::class) fun rejectsEmptyRun() { summarizeLatencies(emptyList()) }
    @Test(expected=IllegalArgumentException::class) fun rejectsNegativeLatency() { summarizeLatencies(listOf(-1L)) }
}
