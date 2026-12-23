package me.aashishvanand.speed.engine

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer

/** How the stub answers one request. */
sealed interface StubReply {
    data class Respond(
        val status: Int,
        val bodyBytes: Int = 0,
        val text: String? = null,
        val delayMs: Long = 0,
        val serverTiming: String? = null
    ) : StubReply

    /** Never answers, until the request is cancelled. */
    data object Stall : StubReply

    /** Closes the socket before answering: the client sees the connection drop. */
    data object Drop : StubReply
}

/**
 * A fake speed.cloudflare.com on a local MockWebServer, one per test: the
 * counterpart of the iOS `StubServer`. No traffic leaves the machine.
 */
class StubServer(
    var probe: StubReply = StubReply.Respond(200, delayMs = 5),
    var download: StubReply = StubReply.Respond(200, bodyBytes = 64 * 1024, delayMs = 20),
    var upload: StubReply = StubReply.Respond(200, delayMs = 20),
    var meta: StubReply = StubReply.Respond(
        200,
        text = """{"asn":13335,"asOrganization":"Stub ISP","country":"US","colo":{"iata":"SFO","lat":37.6,"lon":-122.4,"city":"San Francisco"}}"""
    ),
    var trace: StubReply = StubReply.Respond(200, text = "ip=192.0.2.1\ncolo=SFO\nloc=US\n"),
    var locations: StubReply = StubReply.Respond(404)
) : AutoCloseable {
    private val server = MockWebServer()
    private val probes = java.util.concurrent.atomic.AtomicInteger()

    /** This many upcoming downloads are dropped, then [download] applies again. */
    val dropNextDownloads = java.util.concurrent.atomic.AtomicInteger()

    /** Downloads (not probes) received so far. */
    val downloadCount: Int get() = downloads.get()
    private val downloads = java.util.concurrent.atomic.AtomicInteger()

    /** Latency probes (`/__down?bytes=0`) received so far. */
    val probeCount: Int get() = probes.get()

    fun start(): String {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = respond(reply(request))
        }
        server.start()
        return server.url("/").toString().removeSuffix("/")
    }

    private fun reply(request: RecordedRequest): StubReply = when (request.url.encodedPath) {
        "/__down" -> when {
            request.url.queryParameter("bytes") == "0" -> probe.also { probes.incrementAndGet() }
            dropNextDownloads.getAndUpdate { if (it > 0) it - 1 else 0 } > 0 -> StubReply.Drop.also { downloads.incrementAndGet() }
            else -> download.also { downloads.incrementAndGet() }
        }

        "/__up" -> upload

        "/meta" -> meta

        "/cdn-cgi/trace" -> trace

        "/locations" -> locations

        else -> StubReply.Respond(404)
    }

    private fun respond(reply: StubReply): MockResponse = when (reply) {
        StubReply.Stall -> MockResponse.Builder().onResponseStart(SocketEffect.Stall).build()

        StubReply.Drop -> MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()

        is StubReply.Respond -> {
            val builder = MockResponse.Builder()
                .code(reply.status)
                .addHeader("cf-meta-colo", "SFO")
                .headersDelay(reply.delayMs, TimeUnit.MILLISECONDS)
            reply.serverTiming?.let {
                builder.addHeader("Server-Timing", it)
                // The real edge adds a second Server-Timing line after the speed entries.
                builder.addHeader("Server-Timing", "cfL4;desc=\"?proto=TCP&rtt=3062\"")
            }
            when {
                reply.text != null -> builder.body(reply.text)
                reply.bodyBytes > 0 -> builder.body(Buffer().write(ByteArray(reply.bodyBytes)))
                else -> builder.body("")
            }
            builder.build()
        }
    }

    override fun close() {
        try {
            server.close()
        } catch (_: Exception) {
            // Test teardown: nothing useful to report.
        }
    }
}

/** Short phases and small bodies, pointed at a stub server. */
fun stubConfig(baseUrl: String) = SpeedTestConfig(
    baseUrl = baseUrl,
    concurrency = 2,
    downloadDurationSeconds = 1.0,
    uploadDurationSeconds = 1.0,
    downloadBytesPerRequest = 64 * 1024,
    uploadBytesPerRequest = 64 * 1024,
    idleLatencyProbeCount = 3,
    sampleIntervalSeconds = 0.1
)

internal val stubTiming = SpeedTestRunner.Timing(idleLatencyBudgetMs = 5_000, metadataGraceMs = 300, stallSeconds = 0.5)

internal fun stubRunner(
    baseUrl: String,
    config: SpeedTestConfig = stubConfig(baseUrl),
    networkStatus: () -> NetworkStatus? = { null }
) = SpeedTestRunner(
    config = config,
    timing = stubTiming,
    networkStatus = networkStatus,
    fetchLocations = true,
    scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    requireHttps = false
)

internal fun stubClient(baseUrl: String) = CloudflareClient(stubConfig(baseUrl).sanitized(requireHttps = false).httpUrl)

/** Polls [condition] until it holds or [timeoutMs] passes. */
suspend fun waitUntil(timeoutMs: Long = 10_000, condition: () -> Boolean): Boolean {
    val deadline = System.nanoTime() + timeoutMs * 1_000_000
    while (System.nanoTime() < deadline) {
        if (condition()) return true
        delay(20)
    }
    return condition()
}

fun elapsedSeconds(startNanos: Long) = (System.nanoTime() - startNanos) / 1e9
