package me.aashishvanand.speed

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.aashishvanand.speed.data.AppSettings
import me.aashishvanand.speed.data.ConnectivityMonitor
import me.aashishvanand.speed.data.ConnectivityState
import me.aashishvanand.speed.data.HistoryEntry
import me.aashishvanand.speed.data.HistoryStore
import me.aashishvanand.speed.data.SettingsRepository
import me.aashishvanand.speed.engine.RunnerState
import me.aashishvanand.speed.engine.SpeedTestRunner
import me.aashishvanand.speed.engine.TestPhase

/**
 * Owns the runner, so rotation, resizing, fold/unfold, multi-window and
 * dark-mode changes never cancel or restart a run: they recreate the
 * activity, not this.
 */
class SpeedViewModel(
    private val connectivityMonitor: ConnectivityMonitor,
    private val settingsRepository: SettingsRepository,
    private val history: Deferred<HistoryStore>,
    private val demoScene: DemoScene?,
    isTv: Boolean,
    private val autoStartCoordinator: AutoStartCoordinator = AutoStartCoordinator.Process
) : ViewModel() {
    private val runner = SpeedTestRunner(
        scope = viewModelScope,
        networkStatus = { connectivityMonitor.currentStatus() },
        // TV shows no map, so the colo coordinate list would be dead weight.
        fetchLocations = !isTv,
        uploadTransmittedBytes = ::transmittedPayloadBytes
    )

    val state: StateFlow<RunnerState> = runner.state
    val isRunning: StateFlow<Boolean> = state.map { it.isRunning }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val connectivity: StateFlow<ConnectivityState> = connectivityMonitor.state
    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    private val _confirmingMeteredStart = MutableStateFlow(false)

    /** A manual tap parked on the metered-network confirmation. */
    val confirmingMeteredStart: StateFlow<Boolean> = _confirmingMeteredStart.asStateFlow()

    private val _didConsiderAutoStart = MutableStateFlow(false)

    /** The launch-time automatic run has been decided on (started or not). */
    val didConsiderAutoStart: StateFlow<Boolean> = _didConsiderAutoStart.asStateFlow()

    /** A run cut short by the app going to the background, to pick back up on return. */
    private var resumeWhenActive = false

    /** Whether this ViewModel currently holds [autoStartCoordinator]'s in-flight slot. */
    @Volatile
    private var autoRunActive = false

    /** A recovery event seen while an automatic run still held the slot. */
    @Volatile
    private var retryPending = false

    val isDemo: Boolean get() = demoScene != null

    private val processObserver = object : DefaultLifecycleObserver {
        // ProcessLifecycleOwner ignores configuration changes and multi-window
        // focus changes; it stops only when no activity of the app is visible:
        // home, another app, or the TV screensaver.
        override fun onStop(owner: LifecycleOwner) = onBackgrounded()
        override fun onStart(owner: LifecycleOwner) = onForegrounded()
    }

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)

        if (demoScene != null) {
            runner.showDemoState(DemoData.state(demoScene))
            _didConsiderAutoStart.value = true
            viewModelScope.launch {
                val store = history.await()
                DemoData.history().forEach { store.record(it) }
            }
        } else {
            releaseAutoRunWhenStopped()
            considerAutoStart()
            retryWhenBackOnline()
            saveFinishedRuns()
        }
    }

    private fun releaseAutoRunWhenStopped() = viewModelScope.launch {
        isRunning.collect { running ->
            if (!running && autoRunActive) releaseAutoRun()
        }
    }

    private fun releaseAutoRun() {
        if (autoRunActive) {
            autoRunActive = false
            autoStartCoordinator.release()
        }
        // A recovery event may have arrived while the slot was still held;
        // retry now instead of waiting for the network to toggle again.
        if (retryPending) retryAfterRecovery()
    }

    /**
     * Waits for the first real network state and the stored settings before
     * deciding: until then the metered flags are placeholders. Automatic runs
     * are opt-in, limited to unmetered networks with Data Saver off, and
     * gated by [autoStartCoordinator] (single active run plus cooldown) so
     * repeated explicit launches cannot repeatedly consume data.
     */
    private fun considerAutoStart() = viewModelScope.launch {
        try {
            val net = connectivity.first { it.hasResolvedNetwork }
            val prefs = settingsRepository.settings.first()
            if (state.value.phase == TestPhase.Idle && prefs.startsAutomatically && net.allowsAutomaticTest) {
                startAutomatically(prefs.lastAutoStartEpochMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A DataStore read failure must not crash the app or leave the
            // launch decision pending; a manual tap can still start a test.
        } finally {
            _didConsiderAutoStart.value = true
        }
    }

    private suspend fun startAutomatically(lastPersistedEpochMs: Long) {
        val startedAt = autoStartCoordinator.tryAcquire(lastPersistedEpochMs) ?: return
        autoRunActive = true
        var started = false
        try {
            // Read the settings before the gates: this read can suspend on a
            // cold DataStore cache, and a user tap during that suspension must
            // be seen by the phase check below.
            if (!canStartAutomatically(settingsRepository.settings.first())) return
            try {
                settingsRepository.recordAutoStart(startedAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                // Without the persisted timestamp a process restart could run
                // again inside the cooldown, so skip the run.
                return
            }
            // Recheck after the write: a manual run may have started while it
            // suspended.
            if (!canStartAutomatically(settingsRepository.settings.first())) {
                rollBackAutoStart(lastPersistedEpochMs)
                return
            }
            autoStartCoordinator.commit(startedAt)
            runner.start()
            started = true
        } finally {
            if (!started) releaseAutoRun()
        }
    }

    private fun canStartAutomatically(prefs: AppSettings): Boolean =
        autoRunActive && state.value.phase == TestPhase.Idle &&
            prefs.startsAutomatically && connectivity.value.allowsAutomaticTest

    private suspend fun rollBackAutoStart(previousEpochMs: Long) {
        try {
            settingsRepository.recordAutoStart(previousEpochMs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Keep the conservative cooldown if the rollback cannot be written.
        }
    }

    /**
     * Coming back online after a failed run is the moment the user wants a
     * result, so pick the test back up, as long as the network it came back
     * on isn't metered and the failure is one a returning network fixes.
     * Retrying a 429 at once would only make the rate limit worse.
     */
    private fun retryWhenBackOnline() = viewModelScope.launch {
        var wasOnline = connectivity.value.isOnline
        connectivity.collect { net ->
            val cameBack = net.isOnline && !wasOnline
            wasOnline = net.isOnline
            if (cameBack) retryAfterRecovery()
        }
    }

    private fun retryAfterRecovery() {
        val phase = state.value.phase
        if (phase !is TestPhase.Failed || !phase.failure.allowsAutomaticRetry ||
            !settings.value.startsAutomatically || !connectivity.value.allowsAutomaticTest
        ) {
            retryPending = false
            return
        }
        if (autoStartCoordinator.isInFlight) {
            // The phase is already Failed but the automatic run has not
            // released its slot yet: remember the recovery and re-evaluate
            // when it does, rather than dropping the retry.
            retryPending = true
            return
        }
        retryPending = false
        runner.start()
    }

    private fun saveFinishedRuns() = viewModelScope.launch {
        val store = history.await()
        state.map { it.phase to it.result }
            .distinctUntilChangedBy { it.second }
            .filter { (phase, result) -> phase == TestPhase.Finished && result != null }
            .collect { (_, result) ->
                store.record(HistoryEntry.from(result!!, connectivity.value.connectionType))
            }
    }

    /** A deliberate tap bypasses every automatic-start guard, so metered networks get one pause first. */
    fun requestStart() {
        if (needsMeteredWarning()) _confirmingMeteredStart.value = true else start()
    }

    fun confirmMeteredStart() {
        _confirmingMeteredStart.value = false
        start()
    }

    fun dismissMeteredStart() {
        _confirmingMeteredStart.value = false
    }

    fun cancel() {
        resumeWhenActive = false
        runner.cancel()
    }

    private fun start() {
        if (isDemo) return
        runner.start()
    }

    /**
     * The OS flags mobile data, metered Wi-Fi, hotspots and Data Saver: the
     * same networks automatic runs refuse. It can't see capped home or
     * satellite plans, so this is a floor on which taps get warned; the
     * result line always shows the data actually used.
     */
    private fun needsMeteredWarning(): Boolean {
        val net = connectivity.value
        return settings.value.warnsBeforeMeteredTest && net.hasResolvedNetwork && net.isOnline &&
            (net.isMetered || net.isDataSaverOn)
    }

    fun setStartsAutomatically(value: Boolean) = viewModelScope.launch { settingsRepository.setStartsAutomatically(value) }

    fun setWarnsBeforeMeteredTest(value: Boolean) = viewModelScope.launch { settingsRepository.setWarnsBeforeMeteredTest(value) }

    /**
     * Android doesn't suspend a backgrounded app's transfers the way iOS does,
     * but a result measured while another app competes for the link is less
     * trustworthy, and the process may be killed mid-run. So a run stops when
     * the app leaves the screen and starts over on return, where an automatic
     * start is allowed.
     */
    private fun onBackgrounded() {
        if (runner.state.value.isRunning && !isDemo) {
            runner.cancel()
            resumeWhenActive = true
        }
    }

    private fun onForegrounded() {
        if (!resumeWhenActive) return
        resumeWhenActive = false
        if (settings.value.startsAutomatically && connectivity.value.allowsAutomaticTest &&
            !autoStartCoordinator.isInFlight
        ) {
            runner.start()
        }
    }

    override fun onCleared() {
        retryPending = false
        releaseAutoRun()
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processObserver)
    }
}
