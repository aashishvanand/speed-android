package me.aashishvanand.speed.engine

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadThroughputTests {
    @Test fun transmittedBytesDriveTheUploadSummary() = runBlocking {
        StubServer(upload = StubReply.Respond(200, delayMs = 20)).use { server ->
            val url = server.start()
            val config = stubConfig(url)
            val client = CloudflareClient(config.sanitized(requireHttps = false).httpUrl, concurrency = config.concurrency)
            try {
                val start = System.nanoTime()
                val baseline = 5_000_000L
                // A steady 1 Mbps link, whatever the local stub accepted.
                val sampler: () -> Long = {
                    baseline + ((System.nanoTime() - start) / 1e9 * 125_000.0).toLong()
                }
                val outcome = runUploadPhase(client, config, transmittedBytes = sampler) { _, _ -> }
                assertNull(outcome.failure)
                assertTrue("bytes=${outcome.summary.bytes}", outcome.summary.bytes in 100_000..150_000)
                assertEquals(1.0, outcome.summary.p90Mbps, 0.25)
            } finally {
                client.shutdown()
            }
        }
    }

    @Test fun unavailableSamplerFallsBackToWrittenBytes() = runBlocking {
        StubServer(upload = StubReply.Respond(200, delayMs = 20)).use { server ->
            val url = server.start()
            val config = stubConfig(url)
            val client = CloudflareClient(config.sanitized(requireHttps = false).httpUrl, concurrency = config.concurrency)
            try {
                val outcome = runUploadPhase(client, config, transmittedBytes = { -1L }) { _, _ -> }
                assertNull(outcome.failure)
                assertTrue("bytes=${outcome.summary.bytes}", outcome.summary.bytes > 0)
            } finally {
                client.shutdown()
            }
        }
    }

    /** Feeds a steady link through a counter that only refreshes every [cacheSeconds]. */
    private fun meterOver(mbps: Double, cacheSeconds: Double, seconds: Double = 8.0, sentAt: (Double) -> Double = { it }): Pair<UploadMeter, List<Double?>> {
        var now = 0.0
        var cachedAt = Double.NEGATIVE_INFINITY
        var cached = 0L
        val meter = UploadMeter.start {
            if (now - cachedAt >= cacheSeconds - 1e-9) {
                cachedAt = now
                cached = 7_000_000 + (sentAt(now) * mbps * 125_000).toLong()
            }
            cached
        }!!
        val shown = mutableListOf<Double?>()
        for (i in 0 until Math.round(seconds / 0.2).toInt()) {
            now = (i + 1) * 0.2
            shown += meter.tick(i * 0.2, now, writtenBytes = Long.MAX_VALUE, rejectedBytes = 0)
        }
        return meter to shown
    }

    /** Android 15+ caches the counter for 1 s: the jumps must not read as speed. */
    @Test fun aCachedCounterDoesNotInflateP90() {
        for (cache in listOf(0.0, 1.0, 1.1)) {
            val (meter, shown) = meterOver(mbps = 20.0, cacheSeconds = cache)
            val summary = summarize(meter.bytes, meter.finish(Long.MAX_VALUE, 0), 8.0)
            assertEquals("cache=$cache", 20.0, summary.p90Mbps, 0.1)
            assertEquals("cache=$cache", 20.0, summary.p25Mbps, 0.1)
            assertEquals("cache=$cache", 20.0, shown.filterNotNull().max(), 0.1)
            assertEquals("cache=$cache", 20_000_000.0, meter.bytes.toDouble(), 100_000.0)
        }
    }

    @Test fun aRealStallStillCountsAsZero() {
        val (meter, shown) = meterOver(mbps = 20.0, cacheSeconds = 1.0) { minOf(it, 4.0) }
        assertEquals(0.0, shown.last()!!, 0.0)
        assertEquals(0.0, summarize(meter.bytes, meter.finish(Long.MAX_VALUE, 0), 8.0).p25Mbps, 0.0)
        assertEquals(10_000_000.0, meter.bytes.toDouble(), 100_000.0)
    }

    @Test fun refusedBytesAreTakenOff() {
        var raw = 0L
        val meter = UploadMeter.start { raw }!!
        raw = 1_000_000
        assertEquals(4.0, meter.tick(0.0, 1.0, writtenBytes = 700_000, rejectedBytes = 500_000)!!, 1e-9)
        assertEquals(500_000L, meter.bytes)
    }

    @Test fun retransmitsCannotExceedWhatWasWritten() {
        var raw = 0L
        val meter = UploadMeter.start { raw }!!
        raw = 9_000_000
        assertEquals(8.0, meter.tick(0.0, 1.0, writtenBytes = 1_000_000, rejectedBytes = 0)!!, 1e-9)
        assertEquals(1_000_000L, meter.bytes)
    }

    @Test fun theEstimatedTailCannotExceedWhatWasWritten() {
        var raw = 0L
        val meter = UploadMeter.start { raw }!!
        raw = 1_000_000
        meter.tick(0.0, 1.0, writtenBytes = 1_000_000, rejectedBytes = 0)
        meter.tick(1.0, 1.2, writtenBytes = 1_000_000, rejectedBytes = 0)
        meter.finish(writtenBytes = 1_000_000, rejectedBytes = 0)
        assertEquals(1_000_000L, meter.bytes)
    }

    @Test fun aRefusalAfterTheLastRefreshIsTakenOff() {
        var raw = 0L
        val meter = UploadMeter.start { raw }!!
        raw = 2_000_000
        meter.tick(0.0, 1.0, writtenBytes = 5_000_000, rejectedBytes = 0)
        meter.finish(writtenBytes = 4_000_000, rejectedBytes = 1_000_000)
        assertEquals(1_000_000L, meter.bytes)
    }

    /** A broken counter, or a phase shorter than the OS's cache: not a failed upload. */
    @Test fun aCounterThatNeverMovesFallsBackToWrittenBytes() = runBlocking {
        StubServer(upload = StubReply.Respond(200, delayMs = 20)).use { server ->
            val config = stubConfig(server.start())
            val client = CloudflareClient(config.sanitized(requireHttps = false).httpUrl, concurrency = config.concurrency)
            try {
                val outcome = runUploadPhase(client, config, transmittedBytes = { 42L }) { _, _ -> }
                assertNull(outcome.failure)
                assertTrue("bytes=${outcome.summary.bytes}", outcome.summary.bytes > 0)
                assertTrue("p90=${outcome.summary.p90Mbps}", outcome.summary.p90Mbps > 0)
            } finally {
                client.shutdown()
            }
        }
    }

    /** SYN retries move the OS counter; without a request body that isn't an upload. */
    @Test fun handshakesAloneAreNotThroughput() = runBlocking {
        val url = StubServer().use { it.start() } // Closed again: every connection is refused.
        val config = stubConfig(url)
        val client = CloudflareClient(config.sanitized(requireHttps = false).httpUrl, concurrency = config.concurrency)
        try {
            val start = System.nanoTime()
            val outcome = runUploadPhase(client, config, transmittedBytes = { (System.nanoTime() - start) / 100_000 }) { _, _ -> }
            assertEquals(0L, outcome.summary.bytes)
            assertEquals(0.0, outcome.summary.p90Mbps, 0.0)
        } finally {
            client.shutdown()
        }
    }
}
