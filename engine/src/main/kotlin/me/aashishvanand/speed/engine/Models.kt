package me.aashishvanand.speed.engine

/**
 * Where a test ran: the client's public address and network, and the
 * Cloudflare data center ("colo") that served it.
 *
 * Assembled from several best-effort sources (response headers,
 * `/cdn-cgi/trace`, `/meta`, `/locations`), so any field may be missing.
 */
data class NetworkMeta(
    val clientIP: String? = null,
    /** IATA-style code of the serving data center, e.g. "SIN". */
    val colo: String? = null,
    /** City of the serving data center. */
    val city: String? = null,
    /** ISO 3166-1 alpha-2 country code. */
    val country: String? = null,
    /** The client's autonomous system number, without the "AS" prefix. */
    val asn: String? = null,
    /** The organization that owns [asn], typically the ISP. */
    val ispName: String? = null,
    /** Coordinates of the serving data center, for the map. */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /**
     * Cloudflare's IP-geolocation estimate of where the client is: city level
     * at best, often only the metro area or the ISP's point of presence. The
     * app never asks for the device's location.
     */
    val clientCity: String? = null,
    val clientRegion: String? = null,
    val clientLatitude: Double? = null,
    val clientLongitude: Double? = null
) {
    val isEmpty: Boolean
        get() = clientIP == null && colo == null && city == null && country == null && asn == null

    /** Fills each missing field from [other]; fields already set win. */
    fun merge(other: NetworkMeta): NetworkMeta = NetworkMeta(
        clientIP = clientIP ?: other.clientIP,
        colo = colo ?: other.colo,
        city = city ?: other.city,
        country = country ?: other.country,
        asn = asn ?: other.asn,
        ispName = ispName ?: other.ispName,
        latitude = latitude ?: other.latitude,
        longitude = longitude ?: other.longitude,
        clientCity = clientCity ?: other.clientCity,
        clientRegion = clientRegion ?: other.clientRegion,
        clientLatitude = clientLatitude ?: other.clientLatitude,
        clientLongitude = clientLongitude ?: other.clientLongitude
    )
}

/** Statistics over a batch of round-trip latency probes, in milliseconds. */
data class LatencySummary(
    /**
     * Mean absolute difference between consecutive samples, in the order they
     * were taken (the definition speed.cloudflare.com uses). `null` with fewer
     * than two samples: one probe says nothing about variation, and 0 ms would
     * read (and score) as a perfectly stable link.
     */
    val jitterMs: Double?,
    val minMs: Double,
    val avgMs: Double,
    val medianMs: Double,
    val maxMs: Double,
    /** Raw samples in the order they were taken. */
    val samples: List<Double>
) {
    companion object {
        /**
         * Summarizes [samples], or returns null when there are none, so callers
         * can't mistake "unmeasured" for a real 0 ms.
         */
        fun of(samples: List<Double>): LatencySummary? {
            if (samples.isEmpty()) return null
            val sorted = samples.sorted()
            val mid = sorted.size / 2
            val median = if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2 else sorted[mid]
            val jitter = if (samples.size > 1) {
                var sum = 0.0
                for (i in 1 until samples.size) sum += kotlin.math.abs(samples[i] - samples[i - 1])
                sum / (samples.size - 1)
            } else {
                null
            }
            return LatencySummary(
                jitterMs = jitter,
                minMs = sorted.first(),
                avgMs = samples.sum() / samples.size,
                medianMs = median,
                maxMs = sorted.last(),
                samples = samples.toList()
            )
        }
    }
}

/**
 * Result of one throughput phase. The percentile figures cover only the
 * steady-state samples, after ramp-up is discarded (see [summarize]). The app
 * reports [p90Mbps] as the headline number, as speed.cloudflare.com does.
 */
data class ThroughputSummary(
    /** Every byte moved during the phase, ramp-up included. */
    val bytes: Long,
    val durationSeconds: Double,
    val meanMbps: Double,
    val medianMbps: Double,
    val p25Mbps: Double,
    val p75Mbps: Double,
    val p90Mbps: Double
) {
    companion object {
        /** A phase that moved nothing. */
        val ZERO = ThroughputSummary(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    }
}

/**
 * Where a run is. A run moves forward through these in order and ends in
 * [Finished] or [Failed]; `cancel()` returns it to [Idle].
 */
sealed interface TestPhase {
    data object Idle : TestPhase

    /** Set synchronously on `start()`, before the first request goes out. */
    data object Connecting : TestPhase
    data object Latency : TestPhase
    data object Download : TestPhase
    data object Upload : TestPhase
    data object Finished : TestPhase
    data class Failed(val failure: TestFailure) : TestPhase
}

/**
 * The network interface a completed test ran over, for display in history.
 *
 * [code] values are stable storage codes, never shown to users: renaming a
 * label must not orphan rows already on disk.
 */
enum class ConnectionType(val code: String) {
    WIFI("wifi"),
    CELLULAR("cellular"),
    ETHERNET("ethernet"),
    OTHER("other"),
    UNKNOWN("unknown")
    ;

    companion object {
        fun fromCode(code: String?): ConnectionType? = entries.firstOrNull { it.code == code }
    }
}

/** Everything a completed run measured. */
data class TestResult(
    /** When the run finished, in epoch milliseconds. */
    val dateMillis: Long = System.currentTimeMillis(),
    val meta: NetworkMeta,
    val idleLatency: LatencySummary,
    val download: ThroughputSummary,
    /** `null` when no probe came back during the phase, distinct from "measured, and it was 0 ms". */
    val downloadLoadedLatency: LatencySummary?,
    val upload: ThroughputSummary,
    val uploadLoadedLatency: LatencySummary?
) {
    /** Every byte the download and upload phases moved, ramp-up included. */
    val bytesTransferred: Long get() = download.bytes + upload.bytes

    /**
     * `null` when a metric the scoring tables need wasn't measured. The UI
     * hides the quality card rather than showing a grade we can't justify.
     */
    val quality: NetworkQuality? by lazy {
        val loadedMedians = listOfNotNull(downloadLoadedLatency?.medianMs, uploadLoadedLatency?.medianMs)
        val increase = loadedMedians.maxOrNull()?.let { maxOf(0.0, it - idleLatency.medianMs) }
        NetworkQuality.of(
            download = download.p90Mbps,
            latencyMs = idleLatency.medianMs,
            jitterMs = idleLatency.jitterMs,
            loadedLatencyIncreaseMs = increase
        )
    }
}
