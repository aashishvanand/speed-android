package me.aashishvanand.speed.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.NetworkStatus

/** Live view of the default network. */
data class ConnectivityState(
    /** False until the first callback lands; until then the flags are placeholders. */
    val hasResolvedNetwork: Boolean = false,
    val isOnline: Boolean = true,
    val connectionType: ConnectionType = ConnectionType.UNKNOWN,
    /** The network lacks NOT_METERED: mobile data, a metered Wi-Fi or a hotspot. */
    val isMetered: Boolean = false,
    /** Data Saver is on and this app isn't exempt: the counterpart of iOS Low Data Mode. */
    val isDataSaverOn: Boolean = false,
    /** The OS has validated internet access on this network. */
    val isValidated: Boolean = false,
    /** The network is behind a sign-in page. */
    val isCaptivePortal: Boolean = false,
    /** The OS is blocking this app's traffic on the network. */
    val isBlocked: Boolean = false
) {
    /**
     * A full test can move hundreds of MB, so it only starts on its own over an
     * unmetered network with Data Saver off. A manual tap is never restricted.
     */
    val allowsAutomaticTest: Boolean
        get() = hasResolvedNetwork && isOnline && !isMetered && !isDataSaverOn
}

/**
 * Watches the default network through `registerDefaultNetworkCallback`.
 *
 * A UI affordance, not a gate on requests: a validated network doesn't mean
 * a given host answers, and any check is racy against the request that
 * follows it. The runner decides from the exception its first real request
 * fails with, and asks [currentStatus] only then.
 */
class ConnectivityMonitor(context: Context) {
    private val app = context.applicationContext
    private val cm = app.getSystemService(ConnectivityManager::class.java)
    private val _state = MutableStateFlow(ConnectivityState())
    val state: StateFlow<ConnectivityState> = _state.asStateFlow()

    private var started = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            _state.update { it.withCapabilities(caps) }
        }

        override fun onLost(network: Network) {
            _state.update {
                it.copy(
                    hasResolvedNetwork = true,
                    isOnline = false,
                    connectionType = ConnectionType.UNKNOWN,
                    isValidated = false,
                    isCaptivePortal = false,
                    isBlocked = false
                )
            }
        }

        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
            _state.update { it.copy(isBlocked = blocked) }
        }
    }

    private val dataSaverReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            _state.update { it.copy(isDataSaverOn = dataSaverOn()) }
        }
    }

    fun start() {
        if (started) return
        started = true
        // The default-network callback delivers onAvailable/onCapabilitiesChanged
        // only when there is a network, so resolve the "no network" case here.
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        _state.value = if (caps != null) {
            ConnectivityState(isDataSaverOn = dataSaverOn()).withCapabilities(caps)
        } else {
            ConnectivityState(hasResolvedNetwork = true, isOnline = false, isDataSaverOn = dataSaverOn())
        }
        cm.registerDefaultNetworkCallback(callback)
        ContextCompat.registerReceiver(
            app,
            dataSaverReceiver,
            IntentFilter(ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { cm.unregisterNetworkCallback(callback) }
        runCatching { app.unregisterReceiver(dataSaverReceiver) }
    }

    /**
     * The OS's view of the default network right now, for classifying a failed
     * request. Read fresh rather than from [state], which may lag a moment.
     */
    fun currentStatus(): NetworkStatus {
        val network = cm.activeNetwork
        val caps = network?.let { cm.getNetworkCapabilities(it) }
        val connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        return NetworkStatus(
            isConnected = connected,
            isBlocked = connected && (_state.value.isBlocked || isBlockedNow(network)),
            isCaptivePortal = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true
        )
    }

    /** The legacy NetworkInfo still reports per-app blocking reliably below API 29's callback. */
    @Suppress("DEPRECATION")
    private fun isBlockedNow(network: Network?): Boolean {
        if (network == null) return false
        val info = cm.getNetworkInfo(network) ?: return false
        return info.detailedState == android.net.NetworkInfo.DetailedState.BLOCKED
    }

    private fun dataSaverOn(): Boolean =
        cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED

    private fun ConnectivityState.withCapabilities(caps: NetworkCapabilities) = copy(
        hasResolvedNetwork = true,
        isOnline = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
        connectionType = connectionType(caps),
        isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            !(Build.VERSION.SDK_INT >= 30 && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)),
        isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
        isCaptivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
    )

    companion object {
        fun connectionType(caps: NetworkCapabilities): ConnectionType = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> ConnectionType.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> ConnectionType.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> ConnectionType.CELLULAR
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> ConnectionType.OTHER
            else -> ConnectionType.UNKNOWN
        }
    }
}
