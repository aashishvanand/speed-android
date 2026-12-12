package me.aashishvanand.speed

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import me.aashishvanand.speed.data.ConnectivityMonitor
import me.aashishvanand.speed.data.HistoryStore
import me.aashishvanand.speed.data.SettingsRepository

class SpeedApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}

/** Process-wide singletons. No DI framework: there are only three. */
class AppContainer(private val context: Context) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Set once from the launch intent, before any ViewModel exists. Debug builds only. */
    var demoScene: DemoScene? = null

    val connectivity: ConnectivityMonitor by lazy { ConnectivityMonitor(context).also { it.start() } }
    val settings: SettingsRepository by lazy { SettingsRepository(context) }

    /**
     * The real store, or a throwaway in-memory one in demo mode. Opening and
     * corruption recovery involve disk I/O, so neither blocks cold startup.
     */
    val history: Deferred<HistoryStore> by lazy {
        ioScope.async {
            if (demoScene != null) HistoryStore.inMemory(context) else HistoryStore.open(context)
        }
    }
}

val Context.appContainer: AppContainer get() = (applicationContext as SpeedApp).container
