package me.aashishvanand.speed.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LatencySummaryTests {
    @Test fun emptySamplesReturnsNull() {
        assertNull(LatencySummary.of(emptyList()))
    }

    @Test fun statsComputedFromSamples() {
        val s = LatencySummary.of(listOf(10.0, 20.0, 30.0))!!
        assertEquals(10.0, s.minMs, 0.0)
        assertEquals(30.0, s.maxMs, 0.0)
        assertEquals(20.0, s.avgMs, 0.0)
        assertEquals(10.0, s.jitterMs!!, 0.0)
    }

    @Test fun evenSampleCountAveragesTheMiddleTwo() {
        assertEquals(25.0, LatencySummary.of(listOf(40.0, 10.0, 20.0, 30.0))!!.medianMs, 0.0)
    }

    @Test fun singleSampleHasNoJitter() {
        val s = LatencySummary.of(listOf(12.0))!!
        assertEquals(12.0, s.medianMs, 0.0)
        assertNull(s.jitterMs)
    }

    @Test fun qualityUnavailableWithoutJitter() {
        assertNull(NetworkQuality.of(download = 500.0, latencyMs = 5.0, jitterMs = null, loadedLatencyIncreaseMs = 5.0))
    }

    @Test fun onlyRecoverableFailuresRetryAutomatically() {
        assertTrue(TestFailure.Offline.allowsAutomaticRetry)
        assertTrue(TestFailure.Interrupted.allowsAutomaticRetry)
        assertFalse(TestFailure.Rejected(429).allowsAutomaticRetry)
        assertFalse(TestFailure.Unreachable().allowsAutomaticRetry)
        assertFalse(TestFailure.DataNotAllowed.allowsAutomaticRetry)
    }
}
