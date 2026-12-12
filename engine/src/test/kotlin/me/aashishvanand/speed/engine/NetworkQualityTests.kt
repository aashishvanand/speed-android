package me.aashishvanand.speed.engine

import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkQualityTests {
    /**
     * Regression: the scoring tables are all ascending "lower is better", so an
     * unmeasured loaded-latency increase passed as 0 scored as the best bucket.
     */
    @Test fun noGradeWhenLoadedLatencyWasNeverMeasured() {
        assertNull(NetworkQuality.of(download = 45.0, latencyMs = 25.0, jitterMs = 1.0, loadedLatencyIncreaseMs = null))
    }

    @Test fun aRunThatLostItsConnectionMidTransferCarriesNoGrade() {
        val result = TestResult(
            meta = NetworkMeta(),
            idleLatency = LatencySummary.of(listOf(24.0, 26.0, 25.0))!!,
            download = ThroughputSummary(40_000_000, 8.0, 22.0, 20.0, 8.0, 40.0, 45.0),
            downloadLoadedLatency = null,
            upload = ThroughputSummary.ZERO,
            uploadLoadedLatency = null
        )
        assertNull(result.quality)
    }

    @Test fun aFullyMeasuredFastConnectionStillGradesGreat() {
        val q = NetworkQuality.of(download = 420.0, latencyMs = 12.0, jitterMs = 1.0, loadedLatencyIncreaseMs = 9.0)!!
        assertEquals(QualityGrade.GREAT, q.videoStreaming)
        assertEquals(QualityGrade.GREAT, q.onlineGaming)
        assertEquals(QualityGrade.GREAT, q.videoChatting)
    }

    @Test fun aSlowHighLatencyConnectionGradesBadly() {
        val q = NetworkQuality.of(download = 0.5, latencyMs = 600.0, jitterMs = 550.0, loadedLatencyIncreaseMs = 600.0)!!
        assertEquals(QualityGrade.BAD, q.videoStreaming)
        assertEquals(QualityGrade.BAD, q.onlineGaming)
        assertEquals(QualityGrade.BAD, q.videoChatting)
    }

    @Test fun loadedIncreaseUsesTheWorseLoadedMedianAndNeverGoesNegative() {
        val idle = LatencySummary.of(listOf(30.0, 30.0))!!
        val faster = LatencySummary.of(listOf(10.0, 10.0))!!
        val result = TestResult(
            meta = NetworkMeta(),
            idleLatency = idle,
            download = ThroughputSummary(1, 8.0, 500.0, 500.0, 500.0, 500.0, 500.0),
            downloadLoadedLatency = faster,
            upload = ThroughputSummary(1, 8.0, 100.0, 100.0, 100.0, 100.0, 100.0),
            uploadLoadedLatency = faster
        )
        // Increase is clamped to 0 (best bucket), latency 30 ms (5 points).
        val q = result.quality!!
        assertEquals(QualityGrade.GREAT, q.videoStreaming) // 5 + 10 + 30 + 20 = 65
        assertEquals(QualityGrade.GREAT, q.onlineGaming) // 5 + 10 + 20 = 35
    }
}

class TestFailureTests {
    private val online = NetworkStatus(isConnected = true)

    @Test fun exceptionsMapToTheRightFailure() {
        val cases = listOf<Pair<Throwable, TestFailure>>(
            UnknownHostException("speed.cloudflare.com") to TestFailure.Unreachable(),
            ConnectException("refused") to TestFailure.Unreachable(),
            SocketTimeoutException("timeout") to TestFailure.Unreachable(),
            SSLHandshakeException("bad cert") to TestFailure.Unreachable(),
            SocketException("Connection reset") to TestFailure.Interrupted,
            EOFException("eof") to TestFailure.Interrupted,
            HttpStatusException(429) to TestFailure.Rejected(429)
        )
        for ((error, expected) in cases) {
            assertEquals(error.toString(), expected, TestFailure.classify(error, online))
        }
    }

    @Test fun noNetworkAtFailureTimeIsOffline() {
        assertEquals(TestFailure.Offline, TestFailure.classify(UnknownHostException(), NetworkStatus(isConnected = false)))
    }

    @Test fun aBlockedAppIsDataNotAllowed() {
        assertEquals(TestFailure.DataNotAllowed, TestFailure.classify(ConnectException(), NetworkStatus(isConnected = true, isBlocked = true)))
    }

    @Test fun aCaptivePortalIsUnreachableWithItsOwnWording() {
        val failure = TestFailure.classify(SSLHandshakeException("x"), NetworkStatus(isConnected = true, isCaptivePortal = true))
        assertEquals(TestFailure.Unreachable(captivePortal = true), failure)
    }

    @Test fun anHttpStatusWinsOverTheNetworkState() {
        assertEquals(TestFailure.Rejected(403), TestFailure.classify(HttpStatusException(403), NetworkStatus(isConnected = false)))
    }

    /** Only states that can't change within a run should short-circuit the probe loop. */
    @Test fun onlyUnrecoverableStatesStopTheProbeLoopEarly() {
        assertTrue(TestFailure.Offline.isTerminal)
        assertTrue(TestFailure.DataNotAllowed.isTerminal)
        assertFalse(TestFailure.Unreachable().isTerminal)
        assertFalse(TestFailure.Interrupted.isTerminal)
        assertFalse(TestFailure.Unknown("boom").isTerminal)
    }

    @Test fun unknownFailuresSurfaceTheUnderlyingDescription() {
        assertEquals(TestFailure.Unknown("weird"), TestFailure.classify(IOException("weird"), online))
    }
}
