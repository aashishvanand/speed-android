package me.aashishvanand.speed.engine

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigSanitizingTests {
    @Test fun nonHttpsAndMalformedBaseUrlsFallBackToTheDefaultEndpoint() {
        val d = SpeedTestConfig.DEFAULT_BASE_URL
        assertEquals(d, SpeedTestConfig(baseUrl = "http://speed.cloudflare.com").sanitized().baseUrl)
        assertEquals(d, SpeedTestConfig(baseUrl = "file:///tmp/x").sanitized().baseUrl)
        assertEquals(d, SpeedTestConfig(baseUrl = "not a url").sanitized().baseUrl)
        assertEquals("https://example.com", SpeedTestConfig(baseUrl = "https://example.com").sanitized().baseUrl)
    }

    @Test fun degenerateValuesAreClampedIntoARunnableRange() {
        val safe = SpeedTestConfig(
            concurrency = 0,
            sampleIntervalSeconds = 0.0,
            downloadDurationSeconds = -5.0,
            uploadDurationSeconds = Double.NaN,
            idleLatencyProbeCount = 0
        ).sanitized()
        assertEquals(1, safe.concurrency)
        assertTrue(safe.sampleIntervalSeconds > 0)
        assertTrue(safe.downloadDurationSeconds >= 1)
        assertEquals(SpeedTestConfig.DEFAULT.uploadDurationSeconds, safe.uploadDurationSeconds, 0.0)
        assertEquals(1, safe.idleLatencyProbeCount)
    }

    @Test fun oversizedValuesAreCapped() {
        val safe = SpeedTestConfig(concurrency = 64, uploadBytesPerRequest = Int.MAX_VALUE, downloadBytesPerRequest = Int.MAX_VALUE).sanitized()
        assertEquals(SpeedTestConfig.MAX_CONCURRENCY, safe.concurrency)
        assertEquals(SpeedTestConfig.MAX_UPLOAD_BYTES_PER_REQUEST, safe.uploadBytesPerRequest)
        assertEquals(SpeedTestConfig.MAX_DOWNLOAD_BYTES_PER_REQUEST, safe.downloadBytesPerRequest)
        // Workers never use up every connection: probes and metadata need room.
        assertTrue(CloudflareClient.maxConnections(safe.concurrency) > safe.concurrency + 1)
    }

    @Test fun theDefaultConfigPassesThroughUnchanged() {
        assertEquals(SpeedTestConfig.DEFAULT, SpeedTestConfig.DEFAULT.sanitized())
    }

    @Test fun defaultsMatchTheIosEngine() {
        val d = SpeedTestConfig.DEFAULT
        assertEquals("https://speed.cloudflare.com", d.baseUrl)
        assertEquals(6, d.concurrency)
        assertEquals(8.0, d.downloadDurationSeconds, 0.0)
        assertEquals(8.0, d.uploadDurationSeconds, 0.0)
        assertEquals(25_000_000, d.downloadBytesPerRequest)
        assertEquals(5_000_000, d.uploadBytesPerRequest)
        assertEquals(10, d.idleLatencyProbeCount)
        assertEquals(0.2, d.sampleIntervalSeconds, 0.0)
    }
}

class EnginePrimitiveTests {
    @Test fun byteCounterIsExactUnderHeavyConcurrentIncrements() = runBlocking {
        val counter = ByteCounter()
        val jobs = List(8) { launch(Dispatchers.Default) { repeat(10_000) { counter.add(3) } } }
        jobs.forEach { it.join() }
        assertEquals(8L * 10_000 * 3, counter.totalBytes)
    }

    @Test fun oneShotLetsExactlyOneCallerWin() = runBlocking {
        val flag = OneShot()
        val wins = List(50) { async(Dispatchers.Default) { flag.claim() } }.awaitAll().count { it }
        assertEquals(1, wins)
    }

    @Test fun urlBuildersProduceTheExpectedEndpoints() {
        val client = CloudflareClient("https://speed.cloudflare.com".toHttpUrl(), measId = "abc")
        try {
            assertEquals("https://speed.cloudflare.com/__down?bytes=0&measId=abc", client.downUrl(0).toString())
            assertEquals("https://speed.cloudflare.com/__up?measId=abc", client.upUrl().toString())
            assertFalse(client.http.followSslRedirects)
        } finally {
            client.shutdown()
        }
    }

    @Test fun summaryDropsTheRampUpSamples() {
        // 10 s at 1 s ticks: the first 2 s (20%) are slow start and must not count.
        val values = listOf(1.0, 1.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0, 100.0)
        val samples = values.mapIndexed { i, v -> ThroughputSample(i.toDouble(), i + 1.0, v) }
        val summary = summarize(1, samples, 10.0)
        assertEquals(100.0, summary.p25Mbps, 0.0)
        assertEquals(100.0, summary.meanMbps, 0.0)
    }

    @Test fun metadataHeadersFallBackToTheRaySuffix() {
        val client = CloudflareClient("https://speed.cloudflare.com".toHttpUrl())
        try {
            val headers = okhttp3.Headers.headersOf("cf-ray", "8a1b2c3d4e5f-SIN", "cf-meta-ip", "192.0.2.7")
            val meta = client.meta(headers)
            assertEquals("SIN", meta.colo)
            assertEquals("192.0.2.7", meta.clientIP)
        } finally {
            client.shutdown()
        }
    }
}

class ConnectionLossStatusTests {
    @Test fun healthyProgressDoesNotQueryTheOsNetworkStatus() {
        var queries = 0
        val failure = connectionLoss(
            ByteCounter(),
            LossWatch(networkStatus = {
                queries++
                NetworkStatus(isConnected = false)
            }),
            movedBytes = true,
            lastProgressNanos = System.nanoTime()
        )
        assertNull(failure)
        assertEquals(0, queries)
    }

    @Test fun noProgressStillDetectsADisconnectedNetwork() {
        var queries = 0
        val failure = connectionLoss(
            ByteCounter(),
            LossWatch(networkStatus = {
                queries++
                NetworkStatus(isConnected = false)
            }),
            movedBytes = false,
            lastProgressNanos = System.nanoTime()
        )
        assertEquals(TestFailure.Interrupted, failure)
        assertEquals(1, queries)
    }

    @Test fun aNewTransportErrorStillChecksTheOsNetworkStatus() {
        val counter = ByteCounter()
        val lastProgress = System.nanoTime()
        counter.recordTransportError(IOException("reset"))
        var queries = 0
        connectionLoss(
            counter,
            LossWatch(networkStatus = {
                queries++
                NetworkStatus(isConnected = true)
            }),
            movedBytes = true,
            lastProgressNanos = lastProgress
        )
        assertEquals(1, queries)
    }
}

class MetaParsingTests {
    @Test fun readsTheClientsApproximateLocationWithStringCoordinates() {
        val meta = CloudflareClient.parseMetaInfo(
            """{"asn":13335,"asOrganization":"Stub ISP","country":"US","city":"Palo Alto","region":"California",
            "latitude":"37.4419","longitude":"-122.1430","colo":{"iata":"SJC","lat":37.36,"lon":-121.93,"city":"San Jose"}}"""
        )
        assertEquals("Palo Alto", meta.clientCity)
        assertEquals("California", meta.clientRegion)
        assertEquals(37.4419, meta.clientLatitude!!, 1e-9)
        assertEquals(-122.1430, meta.clientLongitude!!, 1e-9)
        assertEquals("San Jose", meta.city)
        assertEquals(37.36, meta.latitude!!, 1e-9)
    }

    @Test fun acceptsNumericCoordinates() {
        val meta = CloudflareClient.parseMetaInfo("""{"latitude":1.29,"longitude":103.85}""")
        assertEquals(1.29, meta.clientLatitude!!, 1e-9)
        assertEquals(103.85, meta.clientLongitude!!, 1e-9)
    }

    @Test fun dropsOutOfRangeOrHalfMissingCoordinates() {
        val outOfRange = CloudflareClient.parseMetaInfo("""{"latitude":"95","longitude":"10"}""")
        assertNull(outOfRange.clientLatitude)
        assertNull(outOfRange.clientLongitude)
        val halfMissing = CloudflareClient.parseMetaInfo("""{"latitude":"12.5","city":""}""")
        assertNull(halfMissing.clientLatitude)
        assertNull(halfMissing.clientCity)
    }

    @Test fun malformedBodiesYieldNothing() {
        assertEquals(NetworkMeta(), CloudflareClient.parseMetaInfo("not json"))
    }
}

class HistoryCodeTests {
    @Test fun connectionTypesPersistAsStableCodesNotDisplayLabels() {
        assertEquals("wifi", ConnectionType.WIFI.code)
        assertEquals("ethernet", ConnectionType.ETHERNET.code)
        assertEquals(ConnectionType.CELLULAR, ConnectionType.fromCode("cellular"))
        assertNull(ConnectionType.fromCode("Wi-Fi"))
    }
}

class ServerTimingTests {
    @Test fun sumsCloudflaresSpeedTestEntries() {
        assertEquals(18.0, CloudflareClient.serverProcessingMs("cfSpeedEdge;dur=3, cfSpeedWorker;dur=15"), 0.0)
    }

    @Test fun ignoresTheConnectionLevelCfL4Entry() {
        val header = """cfSpeedEdge;dur=3, cfSpeedWorker;dur=20, cfL4;desc="?proto=TCP&rtt=4022&min_rtt=4009""""
        assertEquals(23.0, CloudflareClient.serverProcessingMs(header), 0.0)
    }

    @Test fun understandsTheOlderCfRequestDurationEntry() {
        assertEquals(12.5, CloudflareClient.serverProcessingMs("cfRequestDuration;dur=12.5"), 0.0)
    }

    @Test fun missingUnrelatedOrMalformedHeadersCountAsZero() {
        assertEquals(0.0, CloudflareClient.serverProcessingMs(null), 0.0)
        assertEquals(0.0, CloudflareClient.serverProcessingMs(""), 0.0)
        assertEquals(0.0, CloudflareClient.serverProcessingMs("db;dur=50, app;dur=10"), 0.0)
        assertEquals(0.0, CloudflareClient.serverProcessingMs("cfSpeedEdge;dur=abc, cfSpeedWorker;dur=-4"), 0.0)
        assertEquals(0.0, CloudflareClient.serverProcessingMs("cfSpeedEdge;dur=Infinity"), 0.0)
    }
}
