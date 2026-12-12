package me.aashishvanand.speed.engine

import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RunnerLifecycleTests {
    private val servers = mutableListOf<StubServer>()
    private val runners = mutableListOf<SpeedTestRunner>()

    @Before fun resetCache() = SpeedTestRunner.clearLocationCache()

    @After fun tearDown() {
        runners.forEach { it.close() }
        servers.forEach { it.close() }
    }

    private fun makeRunner(server: StubServer = StubServer()): SpeedTestRunner {
        servers += server
        return stubRunner(server.start()).also { runners += it }
    }

    @Test fun aNormalRunFinishesWithAResultAndMetadata() = runBlocking {
        val runner = makeRunner()
        runner.start()
        assertTrue(waitUntil { runner.state.value.phase == TestPhase.Finished })
        val result = runner.state.value.result!!
        assertTrue(result.download.bytes > 0)
        assertTrue(result.upload.bytes > 0)
        assertEquals("SFO", result.meta.colo)
        assertEquals("Stub ISP", result.meta.ispName)
        assertTrue(runner.state.value.downloadSamples.size <= SpeedTestRunner.MAX_GRAPH_POINTS)
    }

    @Test fun locationsFillInTheColoCoordinates() = runBlocking {
        val server = StubServer(
            meta = StubReply.Respond(200, text = """{"asOrganization":"Stub ISP","colo":{"iata":"SFO"}}"""),
            locations = StubReply.Respond(200, text = """[{"iata":"SFO","lat":37.6,"lon":-122.4,"cca2":"US","city":"San Francisco"}]""")
        )
        val runner = makeRunner(server)
        runner.start()
        assertTrue(waitUntil { runner.state.value.phase == TestPhase.Finished })
        val meta = runner.state.value.result!!.meta
        assertEquals("San Francisco", meta.city)
        assertEquals(37.6, meta.latitude!!, 0.0)
    }

    @Test fun cancellingImmediatelyReturnsToIdleAndStaysThere() = runBlocking {
        val runner = makeRunner()
        runner.start()
        runner.cancel()
        assertEquals(TestPhase.Idle, runner.state.value.phase)
        // Give the cancelled job every chance to (wrongly) write a phase.
        delay(500)
        assertEquals(TestPhase.Idle, runner.state.value.phase)
        assertFalse(runner.state.value.isRunning)
        assertNull(runner.state.value.result)
    }

    @Test fun cancellingMidLatencyReturnsToIdleAndStaysThere() = runBlocking {
        val runner = makeRunner(StubServer(probe = StubReply.Respond(200, delayMs = 200)))
        runner.start()
        assertTrue(waitUntil { runner.state.value.phase == TestPhase.Latency })
        runner.cancel()
        delay(800)
        assertEquals(TestPhase.Idle, runner.state.value.phase)
    }

    @Test fun startingTwiceRunsOnceAndTheStaleRunCantClobberTheNewOne() = runBlocking {
        val server = StubServer(
            meta = StubReply.Respond(200, text = """{"asOrganization":"Second Run ISP","colo":{"iata":"AAA"}}""", delayMs = 200),
            trace = StubReply.Respond(404)
        )
        val runner = makeRunner(server)
        runner.start()
        runner.start()
        assertTrue(runner.state.value.isRunning)
        assertTrue(waitUntil { runner.state.value.phase == TestPhase.Finished })
        assertEquals("Second Run ISP", runner.state.value.result?.meta?.ispName)
        val result = runner.state.value.result
        delay(300)
        assertEquals(result, runner.state.value.result)
        assertEquals(TestPhase.Finished, runner.state.value.phase)
    }

    @Test fun stalledMetadataDoesntHoldUpTheResult() = runBlocking {
        val runner = makeRunner(StubServer(meta = StubReply.Stall, trace = StubReply.Stall, locations = StubReply.Stall))
        val started = System.nanoTime()
        runner.start()
        assertTrue(waitUntil(8_000) { runner.state.value.phase == TestPhase.Finished })
        val elapsed = elapsedSeconds(started)
        // 1 s + 1 s of transfer, a few probes and the 0.3 s grace: nowhere near
        // the 8 s metadata timeout.
        assertTrue("took ${elapsed}s", elapsed < 4.5)
        // Header metadata from the download still made it.
        assertEquals("SFO", runner.state.value.result?.meta?.colo)
    }

    @Test fun noNetworkAtFailureTimeFailsAsOffline() = runBlocking {
        // Nothing listens on a closed server's port, so every probe is refused.
        val server = StubServer()
        val url = server.start()
        server.close()
        val runner = stubRunner(url) { NetworkStatus(isConnected = false) }.also { runners += it }
        val started = System.nanoTime()
        runner.start()
        assertTrue(waitUntil { !runner.state.value.isRunning })
        assertEquals(TestPhase.Failed(TestFailure.Offline), runner.state.value.phase)
        // Offline is terminal: one probe, not three.
        assertTrue(elapsedSeconds(started) < 2)
    }
}

class HttpErrorTests {
    private fun run(server: StubServer): TestPhase = runBlocking {
        server.use {
            val runner = stubRunner(it.start())
            try {
                runner.start()
                waitUntil { !runner.state.value.isRunning }
                assertNull(runner.state.value.result)
                runner.state.value.phase
            } finally {
                runner.close()
            }
        }
    }

    @Test fun rejectedLatencyProbesFailTheRunWithTheStatus() {
        for (status in listOf(403, 429, 500)) {
            assertEquals(TestPhase.Failed(TestFailure.Rejected(status)), run(StubServer(probe = StubReply.Respond(status))))
        }
    }

    @Test fun rejectedDownloadsFailTheRunInsteadOfReportingZeroMbps() {
        for (status in listOf(403, 429, 500)) {
            val server = StubServer(download = StubReply.Respond(status, bodyBytes = 4096, delayMs = 10))
            assertEquals(TestPhase.Failed(TestFailure.Rejected(status)), run(server))
        }
    }

    @Test fun rejectedUploadsFailTheRunInsteadOfReportingZeroMbps() {
        for (status in listOf(403, 429, 500)) {
            assertEquals(TestPhase.Failed(TestFailure.Rejected(status)), run(StubServer(upload = StubReply.Respond(status, delayMs = 10))))
        }
    }

    @Test fun slowRefusalsStillInFlightAtTheDeadlineDontCountAsThroughput() {
        // Refusals arrive late, so retries are mid-request when the phase ends:
        // their bytes are counted but never confirmed or refused.
        assertEquals(TestPhase.Failed(TestFailure.Rejected(403)), run(StubServer(upload = StubReply.Respond(403, delayMs = 600))))
    }
}

/**
 * A connection lost partway through a phase ends the run as "Connection Lost"
 * instead of a result built from the seconds before the cut, as
 * speed.cloudflare.com and Speedtest by Ookla do.
 */
class ConnectionLossTests {
    private val servers = mutableListOf<StubServer>()
    private val runners = mutableListOf<SpeedTestRunner>()

    @After fun tearDown() {
        runners.forEach { it.close() }
        servers.forEach { it.close() }
    }

    /** 3 s phases, so there's time to cut the link partway. */
    private fun makeRunner(server: StubServer, networkStatus: () -> NetworkStatus? = { null }): SpeedTestRunner {
        servers += server
        val url = server.start()
        val config = stubConfig(url).copy(downloadDurationSeconds = 3.0, uploadDurationSeconds = 3.0)
        return stubRunner(url, config, networkStatus).also { runners += it }
    }

    @Test fun theServerDroppingEveryConnectionMidDownloadFailsAsConnectionLost() = runBlocking {
        val server = StubServer()
        val runner = makeRunner(server)
        runner.start()
        assertTrue(waitUntil { runner.state.value.downloadSamples.size >= 3 })
        val cut = System.nanoTime()
        server.download = StubReply.Drop
        server.probe = StubReply.Drop
        assertTrue(waitUntil { !runner.state.value.isRunning })
        assertEquals(TestPhase.Failed(TestFailure.Interrupted), runner.state.value.phase)
        assertNull(runner.state.value.result)
        // Ends soon after the stall window, not at the end of the phase and
        // the upload after it.
        assertTrue("took ${elapsedSeconds(cut)}s", elapsedSeconds(cut) < 2.0)
    }

    @Test fun theOsReportingNoNetworkMidUploadFailsAsConnectionLostAtOnce() = runBlocking {
        val connected = java.util.concurrent.atomic.AtomicBoolean(true)
        val server = StubServer()
        val runner = makeRunner(server) { NetworkStatus(isConnected = connected.get()) }
        runner.start()
        assertTrue(waitUntil { runner.state.value.uploadSamples.size >= 3 })
        val cut = System.nanoTime()
        // Requests hang rather than fail, as on a link that just went quiet.
        server.upload = StubReply.Stall
        server.probe = StubReply.Stall
        connected.set(false)
        assertTrue(waitUntil { !runner.state.value.isRunning })
        assertEquals(TestPhase.Failed(TestFailure.Interrupted), runner.state.value.phase)
        assertNull(runner.state.value.result)
        assertTrue("took ${elapsedSeconds(cut)}s", elapsedSeconds(cut) < 1.5)
    }

    @Test fun oneDroppedRequestOnALinkThatKeepsWorkingStillFinishes() = runBlocking {
        val server = StubServer()
        val runner = makeRunner(server)
        runner.start()
        assertTrue(waitUntil { runner.state.value.downloadSamples.size >= 3 })
        val before = server.downloadCount
        server.dropNextDownloads.set(1)
        assertTrue(waitUntil(15_000) { !runner.state.value.isRunning })
        assertTrue("the drop was never served", server.downloadCount > before + 1)
        assertEquals(TestPhase.Finished, runner.state.value.phase)
        assertNotNull(runner.state.value.result)
    }
}

class LatencyDeadlineTests {
    @Test fun aStalledIdleProbeCantRunPastTheBatchBudget() = runBlocking {
        StubServer(probe = StubReply.Stall).use { server ->
            val client = stubClient(server.start())
            try {
                val started = System.nanoTime()
                val result = runLatencyProbes(client, count = 10, budgetMs = 1_000) {}
                val elapsed = elapsedSeconds(started)
                // Without the budget each stalled probe would wait the 5 s timeout.
                assertTrue("took ${elapsed}s", elapsed < 3.5)
                assertNull(result.summary)
                assertEquals(TestFailure.Unreachable(), result.failure)
            } finally {
                client.shutdown()
            }
        }
    }

    @Test fun theIdleBatchDoesntSleepAfterItsFinalProbe() = runBlocking {
        StubServer().use { server ->
            val client = stubClient(server.start())
            try {
                val lastSample = AtomicLong(0)
                val result = runLatencyProbes(client, count = 1, budgetMs = 5_000) { lastSample.set(System.nanoTime()) }
                val returned = System.nanoTime()
                assertEquals(1, result.summary?.samples?.size)
                val tail = (returned - lastSample.get()) / 1e9
                assertTrue("returned ${tail}s after the last sample", tail < 0.08)
            } finally {
                client.shutdown()
            }
        }
    }

    @Test fun threeConsecutiveFailuresEndTheBatch() = runBlocking {
        StubServer(probe = StubReply.Respond(500)).use { server ->
            val client = stubClient(server.start())
            try {
                val result = runLatencyProbes(client, count = 10, budgetMs = 5_000) {}
                assertNull(result.summary)
                assertEquals(TestFailure.Rejected(500), result.failure)
                assertEquals(MAX_CONSECUTIVE_PROBE_FAILURES, server.probeCount)
            } finally {
                client.shutdown()
            }
        }
    }

    @Test fun loadedProbesEndWithTheirPhaseEvenMidProbe() = runBlocking {
        StubServer(probe = StubReply.Stall).use { server ->
            val client = stubClient(server.start())
            try {
                val started = System.nanoTime()
                val summary = runLoadedLatencyProbes(client, durationMs = 1_000) {}
                val elapsed = elapsedSeconds(started)
                assertNull(summary)
                assertTrue("took ${elapsed}s", elapsed < 3.5)
            } finally {
                client.shutdown()
            }
        }
    }

    @Test fun probesSubtractServerTiming() = runBlocking {
        StubServer(probe = StubReply.Respond(200, delayMs = 120, serverTiming = "cfSpeedEdge;dur=100")).use { server ->
            val client = stubClient(server.start())
            try {
                val ms = client.probeLatencyMs()
                // ~120 ms of server delay, of which the server claims 100 ms.
                assertTrue("measured $ms ms", ms in 0.0..90.0)
            } finally {
                client.shutdown()
            }
        }
    }
}

class SamplingTests {
    @Test fun onTimeTicksAdvanceByOneInterval() {
        assertEquals(0.6, nextTickOffset(0.4, 0.41, 0.2, 8.0), 1e-9)
    }

    @Test fun aLateWakeupSkipsToTheNextTickStillInTheFuture() {
        val next = nextTickOffset(0.4, 1.05, 0.2, 8.0)
        assertEquals(1.2, next, 1e-9)
        assertTrue(next > 1.05)
    }

    @Test fun ticksNeverPassTheEndOfThePhase() {
        assertEquals(8.0, nextTickOffset(7.9, 7.95, 0.2, 8.0), 0.0)
        assertEquals(8.0, nextTickOffset(7.0, 9.0, 0.2, 8.0), 0.0)
    }

    @Test fun rampUpIsAtLeastOneSecondTwentyPercentOfLongPhasesAndAtMostHalf() {
        assertEquals(1.0, rampUpSeconds(3.0), 0.0)
        assertEquals(1.6, rampUpSeconds(8.0), 1e-12)
        assertEquals(0.5, rampUpSeconds(1.0), 0.0)
    }

    @Test fun aShortPhaseDropsAFullSecondOfSlowStart() {
        val samples = (0 until 15).map { i -> ThroughputSample(i * 0.2, (i + 1) * 0.2, if (i < 5) 1.0 else 100.0) }
        val summary = summarize(1, samples, 3.0)
        assertEquals(100.0, summary.p25Mbps, 0.0)
        assertEquals(100.0, summary.meanMbps, 0.0)
    }

    @Test fun rampUpFollowsTimestampsNotSampleCounts() {
        val samples = listOf(
            ThroughputSample(0.0, 0.2, 1.0),
            ThroughputSample(0.2, 1.4, 5.0),
            ThroughputSample(1.4, 1.6, 100.0),
            ThroughputSample(1.6, 1.8, 100.0)
        )
        assertEquals(100.0, summarize(1, samples, 3.0).meanMbps, 0.0)
    }

    @Test fun noSteadySamplesFallsBackToBytesOverTime() {
        // 1,000,000 bytes in 1 s is 8 Mbps.
        assertEquals(8.0, summarize(1_000_000, emptyList(), 1.0).p90Mbps, 1e-9)
    }
}

class SpeedFormatTests {
    @Test fun precisionScalesWithMagnitude() {
        val cases = listOf(
            0.0 to "0.00 Mbps",
            0.42 to "0.42 Mbps",
            0.996 to "1.0 Mbps",
            4.24 to "4.2 Mbps",
            42.4 to "42 Mbps",
            420.0 to "420 Mbps",
            999.4 to "999 Mbps",
            999.7 to "1.00 Gbps",
            1234.0 to "1.23 Gbps",
            12_345.0 to "12.3 Gbps",
            -3.0 to "0.00 Mbps"
        )
        for ((mbps, expected) in cases) assertEquals(expected, SpeedFormat.text(mbps, Locale.US))
    }

    @Test fun followsTheRegionDecimalSeparator() {
        assertEquals("4,2 Mbps", SpeedFormat.text(4.24, Locale.GERMANY))
        assertEquals("1,23 Gbps", SpeedFormat.text(1234.0, Locale.GERMANY))
        assertEquals("1,6 ms", SpeedFormat.milliseconds(1.64, 1, Locale.GERMANY))
    }

    @Test fun roundsHalfAwayFromZero() {
        assertEquals("2.5 ms", SpeedFormat.milliseconds(2.45, 1, Locale.US))
        assertEquals("3 ms", SpeedFormat.milliseconds(2.5, 0, Locale.US))
    }

    @Test fun byteCountsUseDecimalUnits() {
        assertEquals("452 MB", SpeedFormat.bytes(452_000_000, Locale.US))
        assertEquals("1.90 GB", SpeedFormat.bytes(1_900_000_000, Locale.US))
        assertEquals("512 bytes", SpeedFormat.bytes(512, Locale.US))
    }
}

class DownloadRequestSizeTests {
    private val floor = 25_000_000L

    @Test fun growsToAboutOneSecondOfTransfer() {
        assertEquals(250_000_000L, nextDownloadRequestSize(floor, 25_000_000, 0.1, floor))
    }

    @Test fun neverDropsBelowTheConfiguredSize() {
        assertEquals(floor, nextDownloadRequestSize(floor, 25_000_000, 5.0, floor))
    }

    @Test fun shrinksBackWhenTheLinkSlows() {
        assertEquals(50_000_000L, nextDownloadRequestSize(250_000_000, 250_000_000, 5.0, floor))
    }

    @Test fun capsAtTheMaximum() {
        assertEquals(SpeedTestConfig.MAX_DOWNLOAD_BYTES_PER_REQUEST.toLong(), nextDownloadRequestSize(floor, 25_000_000, 0.000_001, floor))
    }

    @Test fun ignoresAShortBody() {
        assertEquals(floor, nextDownloadRequestSize(floor, 64 * 1024, 0.001, floor))
    }
}

class LiveIntegrationTest {
    /** Hits the real speed.cloudflare.com. Opt-in only: CF_SPEEDTEST_LIVE=1. */
    @Test fun runnerCompletesAgainstTheRealEndpoint() = runBlocking {
        org.junit.Assume.assumeTrue("set CF_SPEEDTEST_LIVE=1 to run", System.getenv("CF_SPEEDTEST_LIVE") == "1")
        val runner = SpeedTestRunner(
            SpeedTestConfig(
                concurrency = 4,
                downloadDurationSeconds = 3.0,
                uploadDurationSeconds = 3.0,
                downloadBytesPerRequest = 10_000_000,
                uploadBytesPerRequest = 2_000_000,
                idleLatencyProbeCount = 5
            )
        )
        try {
            val started = System.nanoTime()
            runner.start()
            assertTrue(waitUntil(30_000) { !runner.state.value.isRunning })
            val result = runner.state.value.result
            assertNotNull("phase: ${runner.state.value.phase}", result)
            result!!
            val total = elapsedSeconds(started)
            // Phases must end on their clock, not when the slowest request does.
            assertTrue("run took ${total}s", total < 15)
            assertNotNull(result.meta.colo)
            assertTrue(result.download.meanMbps > 0)
            assertTrue(result.upload.meanMbps > 0)
            assertTrue(result.idleLatency.avgMs > 0)
            println(
                "Download ${result.download.p90Mbps} Mbps, upload ${result.upload.p90Mbps} Mbps, latency ${result.idleLatency.medianMs} ms, colo ${result.meta.colo}, ISP ${result.meta.ispName}"
            )
        } finally {
            runner.close()
        }
    }
}
