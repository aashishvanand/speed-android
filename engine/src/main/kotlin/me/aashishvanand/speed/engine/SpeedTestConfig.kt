package me.aashishvanand.speed.engine

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Tunables for a run. [DEFAULT] matches what the apps ship with; every value
 * is clamped by [sanitized] before use.
 */
data class SpeedTestConfig(
    /** Must be HTTPS; anything else falls back to speed.cloudflare.com. */
    val baseUrl: String = DEFAULT_BASE_URL,
    /** Parallel transfer workers per throughput phase. */
    val concurrency: Int = 6,
    /**
     * Phases are fixed-duration, not fixed-size, so a run takes the same time
     * on a 10 Mbps link as on a 10 Gbps one.
     */
    val downloadDurationSeconds: Double = 8.0,
    val uploadDurationSeconds: Double = 8.0,
    /**
     * Size each worker requests per download. Large enough that a worker spends
     * its time transferring rather than starting requests; a transfer still
     * running at the deadline is cancelled mid-stream.
     */
    val downloadBytesPerRequest: Int = 25_000_000,
    val uploadBytesPerRequest: Int = 5_000_000,
    /** Sequential probes in the unloaded (idle) latency batch. */
    val idleLatencyProbeCount: Int = 10,
    /** How often throughput is sampled; also the live graph's tick rate. */
    val sampleIntervalSeconds: Double = 0.2
) {
    /**
     * A copy safe to run: values clamped into ranges the engine can handle (a
     * zero sample interval would divide by zero; zero workers would measure
     * nothing), and the base URL forced to HTTPS. Measurement traffic never
     * goes out in clear, and a malformed URL falls back to the default
     * endpoint rather than crashing.
     */
    fun sanitized(): SpeedTestConfig = sanitized(requireHttps = true)

    /** [requireHttps] is false only for tests against a local plain-HTTP server. */
    internal fun sanitized(requireHttps: Boolean): SpeedTestConfig {
        val url = baseUrl.toHttpUrlOrNull()
        val safeUrl = if (url == null || url.host.isEmpty() || (requireHttps && !url.isHttps)) DEFAULT_BASE_URL else baseUrl
        return copy(
            baseUrl = safeUrl,
            concurrency = concurrency.coerceIn(1, MAX_CONCURRENCY),
            sampleIntervalSeconds = sampleIntervalSeconds.finiteOr(DEFAULT.sampleIntervalSeconds).coerceIn(0.05, 2.0),
            downloadDurationSeconds = downloadDurationSeconds.finiteOr(DEFAULT.downloadDurationSeconds).coerceIn(1.0, 60.0),
            uploadDurationSeconds = uploadDurationSeconds.finiteOr(DEFAULT.uploadDurationSeconds).coerceIn(1.0, 60.0),
            downloadBytesPerRequest = downloadBytesPerRequest.coerceIn(1, MAX_DOWNLOAD_BYTES_PER_REQUEST),
            uploadBytesPerRequest = uploadBytesPerRequest.coerceIn(1, MAX_UPLOAD_BYTES_PER_REQUEST),
            idleLatencyProbeCount = idleLatencyProbeCount.coerceIn(1, 50)
        )
    }

    internal val httpUrl: HttpUrl get() = baseUrl.toHttpUrlOrNull() ?: DEFAULT_BASE_URL.toHttpUrlOrNull()!!

    companion object {
        const val DEFAULT_BASE_URL = "https://speed.cloudflare.com"

        val DEFAULT = SpeedTestConfig()

        /**
         * Most throughput workers a run will use. Leaves room under the client's
         * per-host connection limit ([CloudflareClient.maxConnections]) for the
         * loaded-latency probe and metadata requests, which would otherwise queue
         * behind transfers and read as extra latency.
         */
        const val MAX_CONCURRENCY = 8

        /** Largest upload body per request. Every worker shares one buffer, which lives for the whole phase. */
        const val MAX_UPLOAD_BYTES_PER_REQUEST = 50_000_000

        /** Largest download size requested per transfer. */
        const val MAX_DOWNLOAD_BYTES_PER_REQUEST = 1_000_000_000

        private fun Double.finiteOr(fallback: Double) = if (isFinite()) this else fallback
    }
}
