package me.aashishvanand.speed

/**
 * Process-wide guard for automatic (non-user-initiated) speed tests.
 *
 * `launchMode="singleTask"` prevents concurrent activity instances, but an
 * untrusted explicit launch (or a force-stop followed by a cold relaunch)
 * could otherwise trigger repeated data-heavy runs on an unmetered link.
 * Together with `startsAutomatically` defaulting to `false`, this ensures at
 * most one automatic run is active in the process and enforces a persisted
 * cooldown between automatic launch-time starts.
 */
class AutoStartCoordinator(
    private val cooldownMs: Long = DEFAULT_COOLDOWN_MS,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    private var inFlight = false
    private var lastAttemptEpochMs: Long = 0L

    /** Whether an automatic run currently holds the process-wide slot. */
    val isInFlight: Boolean
        get() = synchronized(this) { inFlight }

    /**
     * Attempts to claim permission for a launch-time automatic run.
     *
     * Returns the current epoch timestamp and marks a run as active only when
     * no automatic run is already in flight and [cooldownMs] has elapsed since
     * the later of [lastPersistedEpochMs] and this process's last attempt.
     * If the system clock moved backwards, the cooldown does not block
     * indefinitely. Call [release] once the run ends or is cancelled.
     */
    fun tryAcquire(lastPersistedEpochMs: Long): Long? = synchronized(this) {
        if (inFlight) return null
        val now = clockMs()
        val last = maxOf(lastPersistedEpochMs, lastAttemptEpochMs)
        if (last > 0L && now >= last && now - last < cooldownMs) return null
        inFlight = true
        lastAttemptEpochMs = now
        now
    }

    /** Releases the in-flight slot acquired by [tryAcquire]. */
    fun release() = synchronized(this) {
        inFlight = false
    }

    companion object {
        /** Five minutes between automatic launch-time runs. */
        const val DEFAULT_COOLDOWN_MS = 5 * 60 * 1000L

        /** Shared across the whole app process, surviving ViewModel recreation. */
        val Process = AutoStartCoordinator()
    }
}
