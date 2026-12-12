package me.aashishvanand.speed.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Outcome of a batch of latency probes. [summary] is null when not one probe
 * came back, in which case [failure] says why; that pair is what the runner
 * turns into a failed run.
 */
internal data class LatencyProbeResult(val summary: LatencySummary?, val failure: TestFailure?)

/**
 * Stop the idle-latency batch after this many failures in a row. With a 5 s
 * per-probe timeout, a blackholed network reports in ~15 s rather than
 * spending the whole probe budget (10 × 5 s) on a foregone conclusion.
 */
internal const val MAX_CONSECUTIVE_PROBE_FAILURES = 3

/** Per-probe timeout when there's plenty of phase left. */
internal const val PROBE_TIMEOUT_MS = 5_000L

/**
 * Don't start a probe with less than this left before the deadline: it
 * couldn't come back in time, and a half-finished probe is just noise.
 */
internal const val MINIMUM_PROBE_WINDOW_MS = 250L

private fun nowMs(): Long = System.nanoTime() / 1_000_000

/** Sleeps for [ms], cut short at [deadlineMs]. */
private suspend fun sleepNotPast(ms: Long, deadlineMs: Long) {
    val wait = minOf(ms, deadlineMs - nowMs())
    if (wait > 0) delay(wait)
}

/**
 * One probe, bounded by both the per-probe timeout and [deadlineMs]: a real
 * wall-clock deadline, not OkHttp's read timeout, which a slow trickle can
 * keep resetting. Returns null when there isn't time to start one or it ran
 * out of time.
 */
private suspend fun probe(client: CloudflareClient, deadlineMs: Long): Double? {
    val remaining = deadlineMs - nowMs()
    if (remaining < MINIMUM_PROBE_WINDOW_MS) return null
    return withTimeoutOrNull(remaining) {
        client.probeLatencyMs(timeoutMs = minOf(PROBE_TIMEOUT_MS, remaining))
    }
}

/**
 * Fires sequential `bytes=0` probes and reports each RTT via [onSample].
 *
 * This doubles as the run's connectivity check: it's the first request a test
 * makes, so whatever it fails with is the real reason the test can't
 * continue. The whole batch, including any in-flight probe, ends by
 * [budgetMs].
 */
internal suspend fun runLatencyProbes(
    client: CloudflareClient,
    count: Int,
    budgetMs: Long,
    classify: (Throwable) -> TestFailure = { TestFailure.classify(it, null) },
    onSample: (Double) -> Unit
): LatencyProbeResult {
    val deadline = nowMs() + budgetMs
    val samples = mutableListOf<Double>()
    var lastFailure: TestFailure? = null
    var consecutiveFailures = 0

    for (index in 0 until count) {
        if (!currentCoroutineContext().isActive) break
        try {
            val ms = probe(client, deadline)
            if (ms == null) {
                // Out of time. If nothing ever came back, that's a timeout.
                if (samples.isEmpty() && lastFailure == null) lastFailure = TestFailure.Unreachable()
                break
            }
            samples += ms
            consecutiveFailures = 0
            onSample(ms)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failure = classify(e)
            lastFailure = failure
            consecutiveFailures++
            // Airplane mode or a blocked app won't resolve itself mid-run, so
            // stop at once. Timeouts get a couple of retries, but not an
            // unbounded number.
            if (samples.isEmpty() && failure.isTerminal) break
            if (consecutiveFailures >= MAX_CONSECUTIVE_PROBE_FAILURES) break
        }
        // No pause after the last probe: it would only delay the phase.
        if (index >= count - 1 || deadline - nowMs() <= 0) break
        sleepNotPast(100, deadline)
    }

    return LatencyProbeResult(LatencySummary.of(samples), lastFailure)
}

/**
 * Runs latency probes continuously for [durationMs], as the "loaded" latency
 * measurement that overlaps a download or upload phase. Returns null when
 * nothing came back, so callers can tell "unmeasured" apart from a genuine
 * 0 ms, the distinction the quality scoring depends on.
 *
 * Never holds the phase open past [durationMs]: each probe and each pause is
 * bounded by the time remaining.
 */
internal suspend fun runLoadedLatencyProbes(
    client: CloudflareClient,
    durationMs: Long,
    onSample: (Double) -> Unit
): LatencySummary? {
    val deadline = nowMs() + durationMs
    val samples = mutableListOf<Double>()
    while (currentCoroutineContext().isActive && deadline - nowMs() >= MINIMUM_PROBE_WINDOW_MS) {
        val ms = try {
            probe(client, deadline)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (ms != null) {
            samples += ms
            onSample(ms)
        }
        if (deadline - nowMs() < MINIMUM_PROBE_WINDOW_MS) break
        sleepNotPast(200, deadline)
    }
    return LatencySummary.of(samples)
}
