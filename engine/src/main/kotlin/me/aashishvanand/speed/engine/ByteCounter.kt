package me.aashishvanand.speed.engine

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Thread-safe cumulative byte counter shared by concurrent download/upload
 * workers. Incremented from OkHttp threads for every chunk read or written,
 * so it's a plain atomic: exact, and a few nanoseconds per call.
 */
internal class ByteCounter {
    private val total = AtomicLong()
    private val rejected = AtomicLong()
    private val errors = AtomicLong()
    private val accepted = AtomicLong()

    @Volatile
    var lastRejectedStatus: Int? = null
        private set

    fun add(n: Long) {
        total.addAndGet(n)
    }

    /** Takes back bytes already counted for a request the server rejected. */
    fun subtract(n: Long) {
        rejected.addAndGet(n)
        total.updateAndGet { if (it >= n) it - n else 0 }
    }

    /** A request the server answered with a 2xx. */
    fun recordAccepted() {
        accepted.incrementAndGet()
    }

    fun recordError() {
        errors.incrementAndGet()
    }

    /**
     * A request that failed below HTTP: reset, refused, timed out. Kept apart
     * from refusals and empty bodies, because only these say the link itself
     * may have gone.
     */
    fun recordTransportError(error: Throwable) {
        errors.incrementAndGet()
        lastTransportError = error
        lastTransportErrorNanos = System.nanoTime()
    }

    @Volatile
    var lastTransportError: Throwable? = null
        private set

    /** [System.nanoTime] of [lastTransportError]; meaningless while that's null. */
    @Volatile
    var lastTransportErrorNanos: Long = 0
        private set

    /** A request the server answered with a non-2xx status. */
    fun recordRejection(status: Int) {
        errors.incrementAndGet()
        lastRejectedStatus = status
    }

    val totalBytes: Long get() = total.get()

    /** Everything [subtract] took back. */
    val rejectedBytes: Long get() = rejected.get()
    val errorCount: Long get() = errors.get()
    val acceptedCount: Long get() = accepted.get()
}

/** One-shot flag: exactly one of several racing callers wins [claim]. */
internal class OneShot {
    private val claimed = AtomicBoolean(false)
    fun claim(): Boolean = claimed.compareAndSet(false, true)
}
