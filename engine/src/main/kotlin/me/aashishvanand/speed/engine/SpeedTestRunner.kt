package me.aashishvanand.speed.engine

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Everything the UI shows about the current or most recent run. */
data class RunnerState(
    val phase: TestPhase = TestPhase.Idle,
    val meta: NetworkMeta = NetworkMeta(),
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val latencyMs: Double = 0.0,
    val result: TestResult? = null,
    /**
     * Instantaneous Mbps samples (one per tick) for the running or most recently
     * completed phase, for the live graph. At most [SpeedTestRunner.MAX_GRAPH_POINTS].
     */
    val downloadSamples: List<Double> = emptyList(),
    val uploadSamples: List<Double> = emptyList()
) {
    val isRunning: Boolean
        get() = when (phase) {
            TestPhase.Idle, TestPhase.Finished, is TestPhase.Failed -> false
            else -> true
        }
}

/**
 * Orchestrates a full speed test run: idle latency, download (with loaded
 * latency), upload (with loaded latency).
 *
 * Every run gets an ID, and every state write checks it (and cancellation)
 * first, so a superseded or cancelled run can never write over a newer one or
 * drag the phase back to "running" after a cancel.
 *
 * @param networkStatus the OS's current view of the network, consulted only
 *   when a request fails, to tell "offline" from "unreachable".
 * @param fetchLocations false where no map is shown (TV), so the colo list
 *   isn't downloaded for nothing.
 */
class SpeedTestRunner internal constructor(
    config: SpeedTestConfig,
    private val timing: Timing,
    private val networkStatus: () -> NetworkStatus?,
    private val fetchLocations: Boolean,
    private val scope: CoroutineScope,
    requireHttps: Boolean,
    /**
     * Cumulative payload bytes the app has handed to the network, or null when
     * unavailable. The upload body's own count includes bytes still sitting in
     * the TCP send buffer, which on a slow link is most of a phase. The value
     * may be cached for a while by the OS; see [UploadMeter].
     */
    private val uploadTransmittedBytes: (() -> Long?)? = null
) {
    constructor(
        config: SpeedTestConfig = SpeedTestConfig.DEFAULT,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        networkStatus: () -> NetworkStatus? = { null },
        fetchLocations: Boolean = true,
        uploadTransmittedBytes: (() -> Long?)? = null
    ) : this(
        config,
        Timing.DEFAULT,
        networkStatus,
        fetchLocations,
        scope,
        requireHttps = true,
        uploadTransmittedBytes = uploadTransmittedBytes
    )

    /** Engine timings that tests shrink. Production always uses [DEFAULT]. */
    internal data class Timing(
        /** Hard ceiling on the idle-latency batch, whatever the mix of successes and failures. */
        val idleLatencyBudgetMs: Long = 15_000,
        /**
         * How long a finished run waits for metadata still in flight before
         * publishing without it. Metadata has had the whole test to arrive, so
         * this only matters when something is stalled.
         */
        val metadataGraceMs: Long = 2_000,
        /** See [LossWatch.stallSeconds]. */
        val stallSeconds: Double = LossWatch.DEFAULT.stallSeconds
    ) {
        companion object {
            val DEFAULT = Timing()
        }
    }

    private val config = config.sanitized(requireHttps)
    private val lock = Any()
    private val _state = MutableStateFlow(RunnerState())
    val state: StateFlow<RunnerState> = _state.asStateFlow()

    private var currentRunId = 0
    private var runJob: Job? = null

    /**
     * Metadata from /cdn-cgi/trace + /meta, and from the first download's
     * response headers. Kept apart and recombined in a fixed precedence so the
     * result doesn't depend on which request happened to land first.
     */
    private var fetchedMeta = NetworkMeta()
    private var headerMeta = NetworkMeta()
    private var locations: List<ColoLocation> = emptyList()

    /** Starts a new run, cancelling any run in progress. */
    fun start() {
        val id = synchronized(lock) {
            cancelLocked()
            fetchedMeta = NetworkMeta()
            headerMeta = NetworkMeta()
            locations = emptyList()
            // Flip to running synchronously, so the UI reflects the tap at once
            // and a second tap sees a run in progress.
            _state.value = RunnerState(phase = TestPhase.Connecting)
            currentRunId
        }
        // Always off the caller's thread: a ViewModel's scope runs on Android's
        // main thread, where even closing a socket is forbidden.
        val job = scope.launch(Dispatchers.Default) {
            try {
                run(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A bug in the engine still ends the run visibly, not silently.
                updateNow(id) { it.copy(phase = TestPhase.Failed(TestFailure.Unknown(e.localizedMessage ?: e.javaClass.simpleName)), result = null) }
            }
        }
        synchronized(lock) {
            if (id == currentRunId) runJob = job else job.cancel()
        }
    }

    /** Stops the current run immediately and returns to [TestPhase.Idle]. */
    fun cancel() {
        synchronized(lock) { cancelLocked() }
    }

    private fun cancelLocked() {
        currentRunId++
        runJob?.cancel()
        runJob = null
        if (_state.value.isRunning) _state.value = _state.value.copy(phase = TestPhase.Idle)
    }

    /**
     * Debug and screenshot hook: puts the runner into a given state without any
     * network traffic, so screenshots show representative numbers and no real
     * IP address.
     */
    fun showDemoState(state: RunnerState) {
        synchronized(lock) {
            cancelLocked()
            _state.value = state
        }
    }

    /** Applies [transform] only while [id] is still the run being shown. */
    private suspend fun update(id: Int, transform: (RunnerState) -> RunnerState): Boolean {
        if (!currentCoroutineContext().isActive) return false
        return updateNow(id, transform)
    }

    private fun updateNow(id: Int, transform: (RunnerState) -> RunnerState): Boolean = synchronized(lock) {
        if (id != currentRunId) return false
        _state.value = transform(_state.value)
        true
    }

    private fun classify(error: Throwable): TestFailure = TestFailure.classify(error, networkStatus())

    private val lossWatch = LossWatch(networkStatus = networkStatus, stallSeconds = timing.stallSeconds)

    private suspend fun run(id: Int) = coroutineScope {
        if (!update(id) { it }) return@coroutineScope
        val client = CloudflareClient(config.httpUrl, concurrency = config.concurrency)
        try {
            // Metadata is decoration: colo name, ISP, map pin. Load it alongside
            // the test instead of in front of it, and never fail a run over it.
            val metadataJob = launch { loadMetadata(client, id) }

            update(id) { it.copy(phase = TestPhase.Latency) }
            val idleProbe = runLatencyProbes(client, config.idleLatencyProbeCount, timing.idleLatencyBudgetMs, ::classify) { ms ->
                updateNow(id) { it.copy(latencyMs = ms) }
            }
            if (!currentCoroutineContext().isActive) return@coroutineScope

            // Not one probe returned, so there is nothing to measure. The probe's
            // own error says why, which is both more specific and more current
            // than any pre-flight check.
            val idleLatency = idleProbe.summary
            if (idleLatency == null) {
                metadataJob.cancel()
                update(id) { it.copy(phase = TestPhase.Failed(idleProbe.failure ?: TestFailure.Unreachable())) }
                return@coroutineScope
            }

            // The colo list is the largest metadata body, so it waits until the
            // idle probes are done rather than sharing the link with them. It
            // only feeds the map, which appears with the result.
            val locationsJob = launch { if (fetchLocations) loadLocations(client, id) }

            update(id) { it.copy(phase = TestPhase.Download) }
            val dlLatencyDeferred = async {
                runLoadedLatencyProbes(client, (config.downloadDurationSeconds * 1000).toLong()) { ms ->
                    updateNow(id) { it.copy(latencyMs = ms) }
                }
            }
            val download = runDownloadPhase(
                client,
                config,
                onMeta = { meta ->
                    synchronized(lock) { if (id == currentRunId) headerMeta = meta }
                    recomputeMeta(id)
                },
                lossWatch = lossWatch,
                onTick = { mbps, _ ->
                    updateNow(id) { it.copy(downloadMbps = mbps, downloadSamples = (it.downloadSamples + mbps).takeLast(MAX_GRAPH_POINTS)) }
                }
            )
            // Latency worked a moment ago, so a phase that lost its connection,
            // or moved no bytes at all, has no result to give: reporting the
            // seconds before the cut, or 0 Mbps, would look like a real result.
            failure(download)?.let { failure ->
                dlLatencyDeferred.cancel()
                metadataJob.cancel()
                locationsJob.cancel()
                update(id) { it.copy(phase = TestPhase.Failed(failure)) }
                return@coroutineScope
            }
            val dlLatency = dlLatencyDeferred.await()
            if (!currentCoroutineContext().isActive) return@coroutineScope

            update(id) { it.copy(phase = TestPhase.Upload) }
            val ulLatencyDeferred = async {
                runLoadedLatencyProbes(client, (config.uploadDurationSeconds * 1000).toLong()) { ms ->
                    updateNow(id) { it.copy(latencyMs = ms) }
                }
            }
            val upload = runUploadPhase(client, config, lossWatch, uploadTransmittedBytes) { mbps, _ ->
                updateNow(id) { it.copy(uploadMbps = mbps, uploadSamples = (it.uploadSamples + mbps).takeLast(MAX_GRAPH_POINTS)) }
            }
            failure(upload)?.let { failure ->
                ulLatencyDeferred.cancel()
                metadataJob.cancel()
                locationsJob.cancel()
                update(id) { it.copy(phase = TestPhase.Failed(failure)) }
                return@coroutineScope
            }
            val ulLatency = ulLatencyDeferred.await()
            if (!currentCoroutineContext().isActive) return@coroutineScope

            // Publish with whatever metadata has landed. Anything still in
            // flight gets a short, real grace period, then is cancelled.
            withTimeoutOrNull(timing.metadataGraceMs) {
                metadataJob.join()
                locationsJob.join()
            }
            metadataJob.cancel()
            locationsJob.cancel()

            update(id) {
                it.copy(
                    result = TestResult(
                        meta = it.meta,
                        idleLatency = idleLatency,
                        download = download.summary,
                        downloadLoadedLatency = dlLatency,
                        upload = upload.summary,
                        uploadLoadedLatency = ulLatency
                    ),
                    latencyMs = idleLatency.avgMs,
                    phase = TestPhase.Finished
                )
            }
        } finally {
            // Teardown is housekeeping: it must never turn a finished run into a failure.
            try {
                client.shutdown()
            } catch (_: Exception) {
                // Already finished; nothing useful to report here.
            }
        }
    }

    // region Metadata

    private suspend fun loadMetadata(client: CloudflareClient, id: Int) = coroutineScope {
        val trace = async { client.fetchTrace() }
        val info = async { client.fetchMetaInfo() }
        val fetched = trace.await().merge(info.await())
        if (!currentCoroutineContext().isActive) return@coroutineScope
        synchronized(lock) { if (id == currentRunId) fetchedMeta = fetched }
        recomputeMeta(id)
    }

    private suspend fun loadLocations(client: CloudflareClient, id: Int) {
        val list = cachedLocations ?: client.fetchLocations().also {
            // Only cache a real answer; an empty list means the fetch failed.
            if (it.isNotEmpty()) cachedLocations = it
        }
        if (!currentCoroutineContext().isActive) return
        synchronized(lock) { if (id == currentRunId) locations = list }
        recomputeMeta(id)
    }

    /**
     * Fixed precedence: trace, then /meta, then response headers, then the
     * /locations lookup to fill in coordinates and city for the colo.
     */
    private fun recomputeMeta(id: Int) {
        synchronized(lock) {
            if (id != currentRunId) return
            var combined = fetchedMeta.merge(headerMeta)
            val colo = combined.colo
            val match = colo?.let { c -> locations.firstOrNull { it.iata == c } }
            if (match != null) {
                combined = combined.merge(NetworkMeta(city = match.city, country = match.cca2, latitude = match.lat, longitude = match.lon))
            }
            _state.value = _state.value.copy(meta = combined)
        }
    }

    // endregion

    /** Releases the runner's own scope, when it created one. */
    fun close() {
        cancel()
        scope.cancel()
    }

    companion object {
        /** The live graph keeps at most this many points per phase (8 s at 200 ms). */
        const val MAX_GRAPH_POINTS = 40

        /** /locations is a static list of every colo; fetch it once per process. */
        @Volatile
        private var cachedLocations: List<ColoLocation>? = null

        internal fun clearLocationCache() {
            cachedLocations = null
        }

        /** Why a throughput phase can't stand as a measurement, or null if it can. */
        private fun failure(outcome: PhaseOutcome): TestFailure? {
            outcome.failure?.let { return it }
            if (outcome.summary.bytes != 0L) return null
            return outcome.lastRejectedStatus?.let { TestFailure.Rejected(it) } ?: TestFailure.Interrupted
        }
    }
}
