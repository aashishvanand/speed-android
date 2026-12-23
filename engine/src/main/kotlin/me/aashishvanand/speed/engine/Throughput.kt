package me.aashishvanand.speed.engine

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Response

/** What a throughput phase produced, plus why it may have produced nothing. */
internal data class PhaseOutcome(
    val summary: ThroughputSummary,
    /** The last non-2xx status the server answered with. When a phase moved no bytes, this is the reason to report. */
    val lastRejectedStatus: Int?,
    /** Requests the server answered with a 2xx (counted for uploads). */
    val acceptedRequests: Long = 0,
    /** Set when the phase was cut short because the connection was lost; its numbers don't stand. */
    val failure: TestFailure? = null
)

/**
 * How a phase notices that the connection went away mid-measurement, which
 * ends the run with an error rather than a result built from the seconds
 * before the cut (what speed.cloudflare.com and Speedtest by Ookla do).
 */
internal data class LossWatch(
    /** The OS's view of the default network, or null when unknown. */
    val networkStatus: () -> NetworkStatus? = { null },
    /**
     * After a transport error, this long with no bytes moving means the link
     * died even though the OS hasn't noticed. Only counted after an error: a
     * slow uplink can legitimately go a few seconds between 64 KB chunks.
     */
    val stallSeconds: Double = 3.0
) {
    companion object {
        val DEFAULT = LossWatch()
    }
}

/** One throughput sample: Mbps over `start until end`, in seconds since the phase began. */
internal data class ThroughputSample(val start: Double, val end: Double, val mbps: Double)

/** Pause after a failed transfer before the worker retries. */
private const val RETRY_BACKOFF_MS = 100L

/**
 * Runs `concurrency` parallel download workers against /__down for the phase
 * duration, sampling cumulative bytes every sample interval and emitting
 * instantaneous Mbps via [onTick]. Fixed-duration (not fixed-bytes) phases,
 * ramp-up discarded from the final summary.
 */
internal suspend fun runDownloadPhase(
    client: CloudflareClient,
    config: SpeedTestConfig,
    onMeta: (NetworkMeta) -> Unit,
    lossWatch: LossWatch = LossWatch.DEFAULT,
    onTick: (Double, Long) -> Unit
): PhaseOutcome {
    val metaCaptured = OneShot()
    return measureThroughput(
        concurrency = config.concurrency,
        durationSeconds = config.downloadDurationSeconds,
        sampleIntervalSeconds = config.sampleIntervalSeconds,
        lossWatch = lossWatch,
        onTick = onTick
    ) { counter ->
        var requestBytes = config.downloadBytesPerRequest.toLong()
        while (isActive) {
            val started = System.nanoTime()
            try {
                val outcome = client.download(requestBytes, counter) { response: Response ->
                    // Only a real answer's headers describe the edge we're testing.
                    if (response.isSuccessful && metaCaptured.claim()) onMeta(client.meta(response.headers))
                }
                val rejected = outcome.rejectedStatus
                when {
                    rejected != null -> {
                        counter.recordRejection(rejected)
                        delay(RETRY_BACKOFF_MS)
                    }

                    outcome.bytesReceived == 0L -> {
                        // A 2xx with no body (a proxy answering for the edge)
                        // returns at once; without a pause the workers would
                        // spin on it for the whole phase.
                        counter.recordError()
                        delay(RETRY_BACKOFF_MS)
                    }

                    else -> requestBytes = nextDownloadRequestSize(
                        requested = requestBytes,
                        received = outcome.bytesReceived,
                        elapsedSeconds = (System.nanoTime() - started) / 1e9,
                        floor = config.downloadBytesPerRequest.toLong()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                counter.recordTransportError(e)
                delay(RETRY_BACKOFF_MS)
            }
        }
    }
}

/**
 * How long a download request should ideally last. Long enough that starting
 * the next request is a small share of a worker's time, short enough that one
 * request is a small share of the phase.
 */
internal const val TARGET_DOWNLOAD_REQUEST_SECONDS = 1.0

/**
 * Size of a worker's next download request. On a fast link a fixed size
 * finishes in a fraction of a second, so per-request setup eats into the
 * measurement; the size grows to what the last request's rate would move in
 * [TARGET_DOWNLOAD_REQUEST_SECONDS].
 *
 * Grows only from a request that delivered its whole body: a short body says
 * nothing about the link's rate. Never drops below [floor] or rises past
 * [SpeedTestConfig.MAX_DOWNLOAD_BYTES_PER_REQUEST].
 */
internal fun nextDownloadRequestSize(requested: Long, received: Long, elapsedSeconds: Double, floor: Long): Long {
    if (received < requested || elapsedSeconds <= 0 || !elapsedSeconds.isFinite()) return requested
    val target = received / elapsedSeconds * TARGET_DOWNLOAD_REQUEST_SECONDS
    val ceiling = SpeedTestConfig.MAX_DOWNLOAD_BYTES_PER_REQUEST.toLong()
    if (!target.isFinite()) return ceiling
    return minOf(target, ceiling.toDouble()).toLong().coerceIn(floor, ceiling)
}

/** Runs `concurrency` parallel upload workers against /__up for the phase duration. */
internal suspend fun runUploadPhase(
    client: CloudflareClient,
    config: SpeedTestConfig,
    lossWatch: LossWatch = LossWatch.DEFAULT,
    transmittedBytes: (() -> Long?)? = null,
    onTick: (Double, Long) -> Unit
): PhaseOutcome {
    // One zero-filled buffer shared by every request.
    val body = ByteArray(config.uploadBytesPerRequest)
    val outcome = measureThroughput(
        concurrency = config.concurrency,
        durationSeconds = config.uploadDurationSeconds,
        sampleIntervalSeconds = config.sampleIntervalSeconds,
        lossWatch = lossWatch,
        transmittedBytes = transmittedBytes,
        onTick = onTick
    ) { counter ->
        while (isActive) {
            try {
                val outcome = client.upload(body, counter)
                val rejected = outcome.rejectedStatus
                if (rejected != null) {
                    // The server refused the body, so what we sent wasn't
                    // throughput. Take it back out of the total.
                    counter.subtract(outcome.bytesSent)
                    counter.recordRejection(rejected)
                    delay(RETRY_BACKOFF_MS)
                } else {
                    counter.recordAccepted()
                }
            } catch (e: CancellationException) {
                // Cut short by the phase deadline: those bytes really went out
                // over the link, so they stay counted.
                throw e
            } catch (e: IOException) {
                counter.recordTransportError(e)
                delay(RETRY_BACKOFF_MS)
            }
        }
    }
    // Every answer was a refusal, but a refused request still in flight at the
    // deadline is cancelled before its status arrives, and its bytes stay
    // counted. Without a single accepted upload those bytes aren't throughput:
    // report the refusal rather than a near-zero speed.
    if (outcome.failure == null && outcome.acceptedRequests == 0L && outcome.lastRejectedStatus != null) {
        return outcome.copy(summary = ThroughputSummary.ZERO.copy(durationSeconds = outcome.summary.durationSeconds))
    }
    return outcome
}

/**
 * The next sampling tick, as seconds since the phase began.
 *
 * Normally one [interval] after [previous]. After a late wakeup it skips
 * straight to the first tick still in the future: firing every overdue tick
 * back-to-back would produce samples over a near-zero Δt that read as
 * absurdly high or as 0. Never past [end].
 */
internal fun nextTickOffset(previous: Double, now: Double, interval: Double, end: Double): Double {
    var next = previous + interval
    if (next <= now) {
        val skipped = kotlin.math.floor((now - previous) / interval)
        next = previous + (skipped + 1) * interval
    }
    return minOf(next, end)
}

/**
 * Shared phase driver: starts `concurrency` copies of [worker], samples the
 * shared byte counter on a fixed schedule for the duration, then cancels every
 * worker, tearing in-flight transfers down mid-stream so the phase ends when
 * its duration does, not when the slowest request finishes.
 *
 * Ticks are scheduled against absolute deadlines on a monotonic clock, so
 * scheduling jitter never accumulates into drift, and each tick's Mbps comes
 * from the measured time since the previous snapshot, not the nominal interval.
 */
private suspend fun measureThroughput(
    concurrency: Int,
    durationSeconds: Double,
    sampleIntervalSeconds: Double,
    lossWatch: LossWatch,
    transmittedBytes: (() -> Long?)? = null,
    onTick: (Double, Long) -> Unit,
    worker: suspend kotlinx.coroutines.CoroutineScope.(ByteCounter) -> Unit
): PhaseOutcome = coroutineScope {
    val counter = ByteCounter()
    val meter = transmittedBytes?.let { UploadMeter.start(it) }
    val samples = mutableListOf<ThroughputSample>()
    val workers = List(concurrency) { launch(Dispatchers.IO) { worker(counter) } }

    val start = System.nanoTime()
    fun elapsed() = (System.nanoTime() - start) / 1e9
    var tick = 0.0
    var lastOffset = 0.0
    var lastBytes = 0L
    var lastProgressNanos = start
    var failure: TestFailure? = null
    try {
        while (lastOffset < durationSeconds) {
            tick = nextTickOffset(tick, elapsed(), sampleIntervalSeconds, durationSeconds)
            // Rounded up: delay() has millisecond granularity, and a tick that
            // lands a hair late is harmless where an early one isn't.
            val waitMs = kotlin.math.ceil((tick - elapsed()) * 1000).toLong()
            if (waitMs > 0) delay(waitMs)
            val offset = elapsed()
            val bytes = counter.totalBytes
            val dt = offset - lastOffset
            if (dt <= 0) continue
            val delta = if (bytes >= lastBytes) bytes - lastBytes else 0
            val writtenMbps = delta * 8.0 / dt / 1_000_000.0
            samples += ThroughputSample(lastOffset, offset, writtenMbps)
            val metered = meter?.tick(lastOffset, offset, writtenBytes = bytes, rejectedBytes = counter.rejectedBytes)
            val useWritten = meter == null || (meter.neverMoved && bytes > 0 && offset > UploadMeter.MAX_CACHE_SECONDS)
            val mbps = if (useWritten) writtenMbps else metered
            lastBytes = bytes
            lastOffset = offset
            // Loss detection always follows the workers' own count: on a dead
            // link the OS counter keeps creeping up with retransmits and SYNs.
            if (delta > 0) lastProgressNanos = System.nanoTime()
            failure = connectionLoss(counter, lossWatch, movedBytes = delta > 0, lastProgressNanos)
            if (failure != null) break
            if (mbps != null) onTick(mbps, if (useWritten) bytes else meter.bytes)
        }
    } finally {
        workers.forEach { it.cancel() }
    }
    workers.forEach { it.cancelAndJoin() }

    val duration = if (lastOffset > 0) lastOffset else durationSeconds
    PhaseOutcome(
        summary = when {
            // Bodies were written but the OS counter stood still throughout:
            // it's broken, or the phase was shorter than its cache.
            meter == null || (meter.neverMoved && counter.totalBytes > 0) -> summarize(counter.totalBytes, samples, duration)

            // No request body ever went out, so all the OS saw was handshakes.
            counter.totalBytes == 0L -> ThroughputSummary.ZERO.copy(durationSeconds = duration)

            else -> meter.finish(counter.totalBytes, counter.rejectedBytes).let { summarize(meter.bytes, it, duration) }
        },
        lastRejectedStatus = counter.lastRejectedStatus,
        acceptedRequests = counter.acceptedCount,
        failure = failure
    )
}

/**
 * Turns the OS's cumulative transmit counter into throughput samples.
 *
 * Android 15 and later caches the counter for a second, so at a 200 ms tick it
 * stands still for several reads and then jumps by a whole second's bytes. Read
 * naively that is a run of zeros and a spike several times the real speed,
 * which is exactly what p90 would report. So ticks where the counter hasn't
 * moved are held, and the next jump is spread evenly over all of them. Every
 * tick still gives one sample, which keeps percentiles weighted by time.
 */
internal class UploadMeter private constructor(private val read: () -> Long?, private val base: Long) {
    private val samples = mutableListOf<ThroughputSample>()
    private val held = mutableListOf<ThroughputSample>()
    private var lastRaw = base
    private var lastMbps: Double? = null

    /** Bytes sent since the phase began, less those of refused requests. */
    var bytes = 0L
        private set

    /**
     * The counter hasn't changed since the phase began. Even a stalled upload
     * sends something first, so past the cache time this means it's unusable.
     */
    val neverMoved: Boolean get() = lastRaw == base

    /**
     * Records the tick from [start] to [end] and returns the speed to show for
     * it, or null while there is nothing to go on yet.
     *
     * The OS counts a retransmitted packet every time it's sent, so on a lossy
     * link its figure can run past what was uploaded. [writtenBytes], what the
     * workers have written (refused requests already taken off), caps it.
     */
    fun tick(start: Double, end: Double, writtenBytes: Long, rejectedBytes: Long): Double? {
        held += ThroughputSample(start, end, 0.0)
        val raw = read()
        if (raw == null || raw <= lastRaw) {
            return if (heldSeconds() > MAX_CACHE_SECONDS) 0.0 else lastMbps
        }
        lastRaw = raw
        val now = (raw - base - rejectedBytes).coerceIn(0L, maxOf(0L, writtenBytes))
        val mbps = maxOf(0L, now - bytes) * 8.0 / heldSeconds() / 1_000_000.0
        bytes = now
        samples += held.map { it.copy(mbps = mbps) }
        held.clear()
        lastMbps = mbps
        return mbps
    }

    /**
     * Settles the ticks since the counter last moved. A short tail is only the
     * cache: its speed is unknown, so it gives no samples, and its bytes are
     * estimated at the last known speed. A longer one is a real stall.
     *
     * Takes the workers' final counts, since a refusal can arrive after the
     * counter last moved, and the total never exceeds what was written.
     */
    fun finish(writtenBytes: Long, rejectedBytes: Long): List<ThroughputSample> {
        var tail = 0L
        if (held.isNotEmpty()) {
            if (heldSeconds() > MAX_CACHE_SECONDS) {
                samples += held
            } else {
                tail = ((lastMbps ?: 0.0) * heldSeconds() * 1_000_000.0 / 8.0).toLong()
            }
            held.clear()
        }
        bytes = (lastRaw - base - rejectedBytes + tail).coerceIn(0L, maxOf(0L, writtenBytes))
        return samples
    }

    private fun heldSeconds() = held.last().end - held.first().start

    companion object {
        /** Android's 1 s cache, plus slack for the tick that finds it expired. */
        const val MAX_CACHE_SECONDS = 1.5

        /** Null when the counter can't be read, so the caller counts writes instead. */
        fun start(read: () -> Long?): UploadMeter? = read()?.takeIf { it >= 0 }?.let { UploadMeter(read, it) }
    }
}

/**
 * Whether the connection has gone, checked once per sample tick:
 * - the OS says there's no network, and this tick moved nothing or a request
 *   has failed since the last bytes arrived; or
 * - a request failed below HTTP and nothing has moved for
 *   [LossWatch.stallSeconds] since.
 * One reset on a link that keeps moving bytes is not a loss: the worker
 * retries and the phase carries on.
 */
internal fun connectionLoss(counter: ByteCounter, watch: LossWatch, movedBytes: Boolean, lastProgressNanos: Long): TestFailure? {
    val error = counter.lastTransportError
    val errorSinceProgress = error != null && counter.lastTransportErrorNanos >= lastProgressNanos
    // A healthy tick needs no fresh OS snapshot. Avoid three ConnectivityManager
    // IPC calls every 200 ms; a stopped tick or new error still checks immediately.
    if (movedBytes && !errorSinceProgress) return null
    val status = watch.networkStatus()
    val lost = status != null && !status.isConnected && (!movedBytes || errorSinceProgress)
    val stalled = errorSinceProgress && (System.nanoTime() - lastProgressNanos) / 1e9 >= watch.stallSeconds
    if (!lost && !stalled) return null
    // The link carried data a moment ago, so whatever the error class, it was
    // lost partway: "Connection Lost", not "No Internet" or "Can't Reach".
    return if (status?.isBlocked == true) TestFailure.DataNotAllowed else TestFailure.Interrupted
}

/**
 * Length of the ramp-up window dropped from the summary: the first 20% of the
 * phase, at least 1 s (TCP slow start doesn't care how long the phase is), but
 * never more than half, so a very short phase keeps some samples.
 */
internal fun rampUpSeconds(durationSeconds: Double): Double = minOf(maxOf(0.2 * durationSeconds, 1.0), 0.5 * durationSeconds)

/**
 * Drops the ramp-up samples before computing percentiles, so TCP slow start
 * doesn't drag the reported throughput down. The window is measured in time
 * from each sample's own timestamps, not in sample counts, so it holds
 * whatever the tick rate or late wakeups did.
 */
internal fun summarize(totalBytes: Long, samples: List<ThroughputSample>, durationSeconds: Double): ThroughputSummary {
    val fallbackMbps = if (durationSeconds > 0) totalBytes * 8.0 / durationSeconds / 1_000_000.0 else 0.0

    // A millisecond of slack so a tick that lands a hair before the boundary
    // isn't thrown out as ramp-up.
    val rampEnd = rampUpSeconds(durationSeconds) - 0.001
    val steady = samples.filter { it.start >= rampEnd }.map { it.mbps }
    val sorted = (steady.ifEmpty { listOf(fallbackMbps) }).sorted()
    fun percentile(p: Double): Double {
        val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }
    return ThroughputSummary(
        bytes = totalBytes,
        durationSeconds = durationSeconds,
        meanMbps = sorted.sum() / sorted.size,
        medianMbps = percentile(0.5),
        p25Mbps = percentile(0.25),
        p75Mbps = percentile(0.75),
        p90Mbps = percentile(0.90)
    )
}
