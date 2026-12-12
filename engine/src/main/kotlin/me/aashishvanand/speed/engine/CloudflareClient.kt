package me.aashishvanand.speed.engine

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.Buffer
import okio.BufferedSink

/**
 * Thin wrapper around Cloudflare's public speed-test endpoints
 * (speed.cloudflare.com/__down, /__up, /meta, /cdn-cgi/trace, /locations).
 * See https://speed.cloudflare.com/about/ for protocol details.
 *
 * One client per run: a fresh connection pool, no cache, no cookie jar and
 * no authenticator, so nothing carries over from an earlier run and a cached
 * reply can never read as a ~0 ms round trip.
 */
internal class CloudflareClient(
    val baseUrl: HttpUrl,
    val measId: String = UUID.randomUUID().toString(),
    concurrency: Int = SpeedTestConfig.DEFAULT.concurrency
) {
    private val dispatcher = Dispatcher().apply {
        maxRequests = 64
        maxRequestsPerHost = maxConnections(concurrency)
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(dispatcher)
        .connectionPool(ConnectionPool(maxConnections(concurrency), 30, TimeUnit.SECONDS))
        .cache(null)
        // Never follow a redirect from HTTPS to cleartext HTTP. Same-scheme
        // redirects still work, but measurement traffic cannot be downgraded.
        .followSslRedirects(false)
        // A speed test measures wall-clock transfer over a fixed duration, so a
        // silent retry would fold the wait into the measurement. Fail fast and
        // let the runner report why instead.
        .retryOnConnectionFailure(false)
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .eventListenerFactory { call -> call.request().tag(ProbeTimer::class.java) ?: EventListener.NONE }
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("Referer", "https://speed.cloudflare.com/")
                    .header("Cache-Control", "no-store")
                    .build()
            )
        }
        .build()

    /** Tears down every connection and in-flight call. A client lives for exactly one run. */
    fun shutdown() {
        dispatcher.cancelAll()
        http.connectionPool.evictAll()
        dispatcher.executorService.shutdown()
    }

    fun downUrl(bytes: Long): HttpUrl = baseUrl.newBuilder()
        .addPathSegment("__down")
        .addQueryParameter("bytes", bytes.toString())
        .addQueryParameter("measId", measId)
        .build()

    fun upUrl(): HttpUrl = baseUrl.newBuilder()
        .addPathSegment("__up")
        .addQueryParameter("measId", measId)
        .build()

    // region Latency

    /**
     * Single round-trip latency probe: GET /__down?bytes=0.
     *
     * Measured the way speed.cloudflare.com measures it: request start to
     * response start, minus the server processing time the edge reports in
     * Server-Timing. Timing from the call's own events excludes DNS, TCP and
     * TLS setup, so the first probe on a new connection isn't inflated by two
     * or three extra round trips. Falls back to wall-clock time if no events
     * arrived.
     *
     * Throws rather than returning null: this is the first request a run
     * makes, so its exception is what tells the runner why a test can't
     * proceed (offline vs. blocked vs. timing out).
     */
    suspend fun probeLatencyMs(timeoutMs: Long = PROBE_TIMEOUT_MS): Double {
        val timer = ProbeTimer()
        val request = Request.Builder().url(downUrl(0)).tag(ProbeTimer::class.java, timer).build()
        val call = http.newCall(request)
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        val started = System.nanoTime()
        val serverTiming = call.awaitResponse { response ->
            // A fast 403 or 429 is not a round trip to a working edge.
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.discardBody()
            // The edge sends Server-Timing as more than one header line (the
            // speed-test entries, then cfL4). header() would return only the
            // last; join them all, as URLSession does.
            response.headers("Server-Timing").joinToString(", ").ifEmpty { null }
        }
        val elapsedNs = System.nanoTime() - started
        val totalMs = timer.requestToResponseNanos?.let { it / 1_000_000.0 } ?: (elapsedNs / 1_000_000.0)
        // The edge spends tens of milliseconds generating each response, often
        // several times the network round trip itself. It reports that time in
        // Server-Timing, and speed.cloudflare.com subtracts it; so do we.
        return maxOf(totalMs - serverProcessingMs(serverTiming), 0.0)
    }

    // endregion

    // region Transfers

    /**
     * One download transfer. Body bytes go into [counter] as they arrive and are
     * discarded at once, never buffered. The status is checked when headers
     * arrive: a non-2xx response is closed before any of its body counts.
     */
    suspend fun download(bytes: Long, counter: ByteCounter, onHeaders: (Response) -> Unit): TransferOutcome {
        val call = http.newCall(Request.Builder().url(downUrl(bytes)).build())
        return call.awaitResponse { response ->
            onHeaders(response)
            if (!response.isSuccessful) return@awaitResponse TransferOutcome(statusCode = response.code)
            val source = response.body.source()
            val sink = Buffer()
            var received = 0L
            while (true) {
                val n = source.read(sink, CHUNK_BYTES)
                if (n == -1L) break
                sink.clear()
                counter.add(n)
                received += n
            }
            TransferOutcome(statusCode = response.code, bytesReceived = received)
        }
    }

    /**
     * One upload transfer of [body]. Each written chunk is counted as it goes
     * out. A rejected response's bytes are reported back so the caller can
     * take them out of the total.
     */
    suspend fun upload(body: ByteArray, counter: ByteCounter): TransferOutcome {
        val requestBody = CountingBody(body, counter)
        val call = http.newCall(Request.Builder().url(upUrl()).post(requestBody).build())
        return call.awaitResponse { response ->
            if (response.isSuccessful) {
                // A 2xx means the server took the whole body; credit anything
                // the write loop didn't get to count.
                val missing = body.size - requestBody.bytesSent
                if (missing > 0) {
                    counter.add(missing)
                    requestBody.bytesSent += missing
                }
                response.discardBody()
            }
            TransferOutcome(statusCode = response.code, bytesSent = requestBody.bytesSent)
        }
    }

    // endregion

    // region Metadata

    /**
     * Fetches a metadata body, or null on any failure: an error status, a body
     * over [MAX_METADATA_BYTES], or [METADATA_TIMEOUT_MS] passing. A real
     * deadline, not a read timeout, which a trickling response can keep
     * resetting indefinitely.
     */
    suspend fun fetchMetadata(path: String): ByteArray? = withTimeoutOrNull(METADATA_TIMEOUT_MS) {
        val url = baseUrl.newBuilder().addPathSegments(path).build()
        val call = http.newCall(Request.Builder().url(url).build())
        call.timeout().timeout(METADATA_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        try {
            call.awaitResponse { response ->
                if (!response.isSuccessful) return@awaitResponse null
                if (response.body.contentLength() > MAX_METADATA_BYTES) return@awaitResponse null
                val source = response.body.source()
                val buffer = Buffer()
                while (true) {
                    val n = source.read(buffer, CHUNK_BYTES)
                    if (n == -1L) break
                    if (buffer.size > MAX_METADATA_BYTES) return@awaitResponse null
                }
                buffer.readByteArray()
            }
        } catch (_: IOException) {
            null
        }
    }

    fun meta(headers: Headers): NetworkMeta {
        var meta = NetworkMeta(
            clientIP = headers["cf-meta-ip"] ?: headers["cf-connecting-ip"],
            colo = headers["cf-meta-colo"],
            city = headers["cf-meta-city"],
            country = headers["cf-meta-country"],
            asn = headers["cf-meta-asn"]
        )
        if (meta.colo == null) {
            val parts = headers["cf-ray"]?.split("-")
            if (parts != null && parts.size > 1) meta = meta.copy(colo = parts[1])
        }
        return meta
    }

    /** GET /cdn-cgi/trace: plain key=value text, fallback source for client IP and colo. */
    suspend fun fetchTrace(): NetworkMeta {
        val text = fetchMetadata("cdn-cgi/trace")?.toString(Charsets.UTF_8) ?: return NetworkMeta()
        var meta = NetworkMeta()
        for (line in text.lineSequence()) {
            val kv = line.split("=", limit = 2)
            if (kv.size != 2) continue
            meta = when (kv[0]) {
                "ip" -> meta.copy(clientIP = kv[1])
                "colo" -> meta.copy(colo = kv[1])
                "loc" -> meta.copy(country = kv[1])
                else -> meta
            }
        }
        return meta
    }

    /** GET /locations: every Cloudflare colo with its IATA code and coordinates, for the map pin. */
    suspend fun fetchLocations(): List<ColoLocation> {
        val data = fetchMetadata("locations") ?: return emptyList()
        return runCatching { json.decodeFromString<List<ColoLocation>>(data.toString(Charsets.UTF_8)) }.getOrDefault(emptyList())
    }

    /**
     * GET /meta: the client's ISP name (not available elsewhere), the colo's own
     * city and coordinates, and Cloudflare's IP-based estimate of the client's city.
     */
    suspend fun fetchMetaInfo(): NetworkMeta {
        val data = fetchMetadata("meta") ?: return NetworkMeta()
        return parseMetaInfo(data.toString(Charsets.UTF_8))
    }

    // endregion

    companion object {
        /** Wall-clock limit on each best-effort metadata call. */
        const val METADATA_TIMEOUT_MS = 8_000L

        /** Largest metadata body read. /locations, the biggest, is tens of KB. */
        const val MAX_METADATA_BYTES = 512L * 1024

        /** Cap on a response body read only to throw away (upload replies). */
        const val MAX_DISCARDED_RESPONSE_BYTES = 64L * 1024

        /** Read and write granularity for transfers, and so for progress counting. */
        const val CHUNK_BYTES = 64L * 1024

        /**
         * Per-host connection limit: one per throughput worker, plus room for the
         * loaded-latency probe and the three metadata calls so they never queue
         * behind transfers.
         */
        fun maxConnections(concurrency: Int): Int = concurrency + 4

        /**
         * Total server-side processing time, in milliseconds, from a
         * Server-Timing header such as `cfSpeedEdge;dur=3, cfSpeedWorker;dur=15`.
         *
         * Sums the `dur` of Cloudflare's speed-test entries (`cfSpeed*`, and the
         * older `cfRequestDuration`). Other entries are ignored: `cfL4`, for
         * example, describes the TCP connection, not time spent on the request.
         * Returns 0 when the header is missing or has no usable entry.
         */
        fun serverProcessingMs(serverTiming: String?): Double {
            if (serverTiming == null) return 0.0
            var total = 0.0
            for (entry in serverTiming.split(",")) {
                val params = entry.split(";").map { it.trim() }
                val name = params.firstOrNull() ?: continue
                if (!(name.startsWith("cfSpeed") || name == "cfRequestDuration")) continue
                for (param in params.drop(1)) {
                    if (!param.startsWith("dur=")) continue
                    val ms = param.substring(4).toDoubleOrNull() ?: continue
                    if (ms.isFinite() && ms >= 0) total += ms
                }
            }
            return total
        }

        private val json = Json { ignoreUnknownKeys = true }

        /** Decodes a /meta body; anything malformed yields an empty [NetworkMeta]. */
        internal fun parseMetaInfo(text: String): NetworkMeta {
            val response = runCatching { json.decodeFromString<MetaResponse>(text) }.getOrNull() ?: return NetworkMeta()
            val clientLat = response.latitude.coordinate(90.0)
            val clientLon = response.longitude.coordinate(180.0)
            // A pin needs both halves; one coordinate alone is useless.
            val hasClientPoint = clientLat != null && clientLon != null
            return NetworkMeta(
                colo = response.colo?.iata,
                city = response.colo?.city,
                country = response.country,
                asn = response.asn?.toString(),
                ispName = response.asOrganization,
                latitude = response.colo?.lat,
                longitude = response.colo?.lon,
                clientCity = response.city?.takeIf { it.isNotBlank() },
                clientRegion = response.region?.takeIf { it.isNotBlank() },
                clientLatitude = clientLat.takeIf { hasClientPoint },
                clientLongitude = clientLon.takeIf { hasClientPoint }
            )
        }

        /** /meta has sent coordinates both as numbers and as strings; accept either, within range. */
        private fun JsonPrimitive?.coordinate(limit: Double): Double? {
            val value = this?.content?.toDoubleOrNull() ?: return null
            return value.takeIf { it.isFinite() && it in -limit..limit }
        }
    }
}

/**
 * Reads and throws away a (tiny) response body, with a cap so a misbehaving
 * server can't make us read without bound.
 */
private fun Response.discardBody() {
    val source = body.source()
    val sink = Buffer()
    var discarded = 0L
    while (discarded <= CloudflareClient.MAX_DISCARDED_RESPONSE_BYTES) {
        val n = source.read(sink, CloudflareClient.CHUNK_BYTES)
        if (n == -1L) break
        sink.clear()
        discarded += n
    }
}

/** How one transfer ended. */
internal data class TransferOutcome(
    val statusCode: Int,
    /** Upload body bytes this request added to the counter. */
    val bytesSent: Long = 0,
    /** Download body bytes this request added to the counter. */
    val bytesReceived: Long = 0
) {
    val rejectedStatus: Int? get() = if (statusCode in 200..299) null else statusCode
}

/**
 * Upload body that writes one shared zero-filled buffer in small chunks and
 * counts each chunk as it goes out. Finer-grained progress than iOS's
 * `didSendBodyData`.
 */
private class CountingBody(private val data: ByteArray, private val counter: ByteCounter) : RequestBody() {
    @Volatile
    var bytesSent = 0L

    override fun contentType() = OCTET_STREAM
    override fun contentLength() = data.size.toLong()

    override fun writeTo(sink: BufferedSink) {
        var offset = 0
        while (offset < data.size) {
            val n = minOf(CloudflareClient.CHUNK_BYTES.toInt(), data.size - offset)
            sink.write(data, offset, n)
            sink.flush()
            offset += n
            bytesSent += n
            counter.add(n.toLong())
        }
    }

    companion object {
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}

/**
 * Captures one probe's request-start to response-start interval: the OkHttp
 * counterpart of iOS URLSessionTaskMetrics.
 */
internal class ProbeTimer : EventListener() {
    @Volatile private var requestStart = 0L

    @Volatile private var responseStart = 0L

    override fun requestHeadersStart(call: Call) {
        requestStart = System.nanoTime()
    }

    override fun responseHeadersStart(call: Call) {
        responseStart = System.nanoTime()
    }

    /** Null when no usable timestamps were recorded. */
    val requestToResponseNanos: Long?
        get() {
            val start = requestStart
            val end = responseStart
            return if (start != 0L && end >= start) end - start else null
        }
}

/**
 * Enqueues the call and runs [block] on OkHttp's thread once headers arrive,
 * resuming with its result. Coroutine cancellation cancels the call
 * mid-stream, so a phase ends on its clock even when a body would take far
 * longer.
 */
internal suspend fun <T> Call.awaitResponse(block: (Response) -> T): T = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                cont.resumeIfActive { throw e }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { r -> cont.resumeIfActive { block(r) } }
            }
        }
    )
}

private inline fun <T> CancellableContinuation<T>.resumeIfActive(block: () -> T) {
    val result = runCatching(block)
    if (!isActive) return
    result.fold(onSuccess = { resume(it) }, onFailure = { resumeWithException(it) })
}

@Serializable
internal data class ColoLocation(
    val iata: String,
    val lat: Double,
    val lon: Double,
    val cca2: String,
    val city: String
)

@Serializable
private data class MetaResponse(
    val asn: Int? = null,
    val asOrganization: String? = null,
    val country: String? = null,
    val colo: MetaColo? = null,
    /** The client's IP-geolocated city and region. */
    val city: String? = null,
    val region: String? = null,
    val latitude: JsonPrimitive? = null,
    val longitude: JsonPrimitive? = null
)

@Serializable
private data class MetaColo(
    val iata: String? = null,
    val lat: Double? = null,
    val lon: Double? = null,
    val city: String? = null
)
