package me.aashishvanand.speed

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import me.aashishvanand.speed.ui.EdgeSpeedTheme
import me.aashishvanand.speed.ui.HistoryActions
import me.aashishvanand.speed.ui.HistoryScreen
import me.aashishvanand.speed.ui.LocalGoogleMapsAvailable
import me.aashishvanand.speed.ui.SpeedScreenActions
import me.aashishvanand.speed.ui.SpeedScreenModel
import me.aashishvanand.speed.ui.SpeedTestScreen
import me.aashishvanand.speed.ui.googleMapsAvailable
import me.aashishvanand.speed.ui.isTelevision

class MainActivity : ComponentActivity() {
    /**
     * What Space does from a hardware keyboard right now, or null to let the
     * key through. Compose routes keys only to a focused node, and on a touch
     * device nothing has focus until the first key press, so the handler
     * inside the screen never saw that first Space. Keys no view handled land
     * here, which is exactly that case.
     */
    internal var spaceAction: (() -> Unit)? = null

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (keyCode == KeyEvent.KEYCODE_SPACE && spaceAction != null) true else super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val action = spaceAction
        if (keyCode == KeyEvent.KEYCODE_SPACE && action != null) {
            action()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge is the default at targetSdk 35+; the screens pad for
        // system bars, the display cutout and gesture navigation themselves.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = appContainer
        if (savedInstanceState == null && container.demoScene == null) container.demoScene = DemoScene.from(intent)
        val googleMaps = googleMapsAvailable(isTv = isTelevision())
        setContent {
            EdgeSpeedTheme {
                CompositionLocalProvider(LocalGoogleMapsAvailable provides googleMaps) { AppRoot(container) }
            }
        }
    }
}

@Composable
fun AppRoot(container: AppContainer) {
    val context = LocalContext.current
    val speed: SpeedViewModel = viewModel(
        factory = viewModelFactory {
            initializer {
                SpeedViewModel(container.connectivity, container.settings, container.history, container.demoScene, context.isTelevision())
            }
        }
    )
    val historyVm: HistoryViewModel = viewModel(factory = viewModelFactory { initializer { HistoryViewModel(container.history) } })

    // This effect outlives both screens: opening History must not leave the
    // flag stuck on after a run ends, and an active run still prevents sleep.
    val view = LocalView.current
    val isRunning by speed.isRunning.collectAsStateWithLifecycle()
    DisposableEffect(view, isRunning) {
        view.keepScreenOn = isRunning
        onDispose { view.keepScreenOn = false }
    }

    var showHistory by rememberSaveable { mutableStateOf(container.demoScene == DemoScene.HISTORY) }
    val startFocus = remember { FocusRequester() }

    if (showHistory) {
        val entries by historyVm.entries.collectAsStateWithLifecycle()
        val health by historyVm.health.collectAsStateWithLifecycle()
        HistoryScreen(
            entries = entries,
            health = health,
            actions = HistoryActions(
                close = { showHistory = false },
                delete = historyVm::delete,
                clearAll = historyVm::clearAll
            )
        )
    } else {
        val state by speed.state.collectAsStateWithLifecycle()
        // Space starts a test (not on TV, where Select does, and not mid-run).
        val activity = LocalActivity.current as? MainActivity
        val spaceStarts = !state.isRunning && !context.isTelevision()
        DisposableEffect(activity, spaceStarts) {
            activity?.spaceAction = if (spaceStarts) speed::requestStart else null
            onDispose { activity?.spaceAction = null }
        }
        val connectivity by speed.connectivity.collectAsStateWithLifecycle()
        val settings by speed.settings.collectAsStateWithLifecycle()
        val considered by speed.didConsiderAutoStart.collectAsStateWithLifecycle()
        val confirming by speed.confirmingMeteredStart.collectAsStateWithLifecycle()
        SpeedTestScreen(
            model = SpeedScreenModel(state, connectivity, settings, considered, confirming),
            actions = SpeedScreenActions(
                requestStart = speed::requestStart,
                cancel = speed::cancel,
                confirmMeteredStart = speed::confirmMeteredStart,
                dismissMeteredStart = speed::dismissMeteredStart,
                openHistory = { showHistory = true },
                setStartsAutomatically = { speed.setStartsAutomatically(it) },
                setWarnsBeforeMeteredTest = { speed.setWarnsBeforeMeteredTest(it) }
            ),
            startFocus = startFocus,
            openScrolledToDetails = container.demoScene == DemoScene.DETAILS
        )
    }
}
