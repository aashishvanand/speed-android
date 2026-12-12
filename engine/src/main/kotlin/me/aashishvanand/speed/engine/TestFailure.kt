package me.aashishvanand.speed.engine

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Why a run couldn't produce a result, derived from the error the request
 * actually failed with, plus what the OS says about the network at that
 * moment.
 *
 * Deliberately error-driven rather than reachability-driven: a route says
 * nothing about whether a given host answers, and any pre-flight check is
 * racy against the request that follows it. The failing request itself is
 * both the connectivity check and the explanation.
 *
 * The app maps each case to its title and message (strings.xml), so they can
 * be localized; the wording matches the iOS app.
 */
sealed interface TestFailure {
    /** No network at all: airplane mode, Wi-Fi off, no mobile data. */
    data object Offline : TestFailure

    /** A network exists but policy forbids this app's traffic: mobile data off for the app, or blocked by the OS. */
    data object DataNotAllowed : TestFailure

    /**
     * Connected, but the edge never answered: DNS blackhole, blocked endpoint,
     * or a timeout. [captivePortal] is true when the OS says the network is
     * behind a sign-in page, which gets its own wording.
     */
    data class Unreachable(val captivePortal: Boolean = false) : TestFailure

    /** The connection worked and then died partway through a measurement. */
    data object Interrupted : TestFailure

    /** The edge answered, but with an HTTP error, typically 429 (rate limited) or 403 (blocked by a filter). */
    data class Rejected(val statusCode: Int) : TestFailure

    /** Anything else, carrying the system's description. */
    data class Unknown(val description: String) : TestFailure

    /**
     * True when retrying inside the same run can't change the outcome, so the
     * run should stop rather than spend its whole probe budget. Timeouts and
     * dropped connections are excluded; those are worth a retry.
     */
    val isTerminal: Boolean
        get() = this is Offline || this is DataNotAllowed

    /**
     * True when it's worth starting a new run by itself as soon as the network
     * comes back. Only for failures the network returning can fix: retrying a
     * 429 at once makes the rate limit worse, and a blocked or refused test
     * will just fail again.
     */
    val allowsAutomaticRetry: Boolean
        get() = this is Offline || this is Interrupted

    companion object {
        /**
         * Classifies whatever a request threw. [network] is the OS's view of the
         * default network at the moment of failure, or null when unknown (the
         * JVM tests, or no monitor attached).
         */
        fun classify(error: Throwable, network: NetworkStatus?): TestFailure {
            if (error is HttpStatusException) return Rejected(error.statusCode)
            if (network != null) {
                if (!network.isConnected) return Offline
                if (network.isBlocked) return DataNotAllowed
            }
            val captive = network?.isCaptivePortal == true
            return when (error) {
                is UnknownHostException,
                is ConnectException,
                is NoRouteToHostException,
                is PortUnreachableException,
                is SocketTimeoutException,
                is SSLException
                -> Unreachable(captivePortal = captive)

                // OkHttp's call timeout surfaces as a plain InterruptedIOException.
                is InterruptedIOException -> Unreachable(captivePortal = captive)

                is EOFException, is SocketException, is ProtocolException -> Interrupted

                is IOException -> if (isStreamReset(error)) Interrupted else Unknown(describe(error))

                else -> Unknown(describe(error))
            }
        }

        private fun isStreamReset(error: IOException): Boolean =
            error.javaClass.name == "okhttp3.internal.http2.StreamResetException" ||
                error.message?.contains("unexpected end of stream", ignoreCase = true) == true

        private fun describe(error: Throwable): String = error.localizedMessage ?: error.javaClass.simpleName
    }
}

/**
 * What the OS says about the default network, supplied by the app's
 * connectivity monitor. The engine has no Android dependency, so it only sees
 * this snapshot.
 */
data class NetworkStatus(
    /** A default network with internet capability exists. */
    val isConnected: Boolean,
    /** The OS is blocking this app's traffic on that network (per-app data off, restrictions). */
    val isBlocked: Boolean = false,
    /** The network is behind a captive portal (sign-in page). */
    val isCaptivePortal: Boolean = false
)

/** A non-2xx HTTP status. Thrown by latency probes, reported (not thrown) by transfers. */
class HttpStatusException(val statusCode: Int) : IOException("HTTP $statusCode")
