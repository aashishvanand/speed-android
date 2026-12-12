package me.aashishvanand.speed

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.FoldingFeature as fakeFold
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import com.github.takahirom.roborazzi.captureRoboImage
import java.util.Locale
import java.util.TimeZone
import me.aashishvanand.speed.data.AppSettings
import me.aashishvanand.speed.data.ConnectivityState
import me.aashishvanand.speed.data.HistoryHealth
import me.aashishvanand.speed.engine.RunnerState
import me.aashishvanand.speed.engine.TestFailure
import me.aashishvanand.speed.engine.TestPhase
import me.aashishvanand.speed.ui.EdgeSpeedTheme
import me.aashishvanand.speed.ui.HistoryActions
import me.aashishvanand.speed.ui.HistoryScreen
import me.aashishvanand.speed.ui.SpeedScreenActions
import me.aashishvanand.speed.ui.SpeedScreenModel
import me.aashishvanand.speed.ui.SpeedTestScreen
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * One screenshot per form factor and theme, compared against the baselines in
 * `app/src/test/screenshots`. Plain `testDebugUnitTest` only draws them;
 * `recordRoborazziDebug` rewrites the baselines and `verifyRoborazziDebug`
 * fails on any difference.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTests {
    private val publisher = WindowLayoutInfoPublisherRule()
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val chain: TestRule = RuleChain.outerRule(publisher).around(compose)

    private val actions = SpeedScreenActions({}, {}, {}, {}, {}, {}, {})
    private val history = DemoData.history(now = 1_764_150_000_000L).mapIndexed { i, e -> e.copy(id = i + 1L) }
    private var savedZone: TimeZone? = null
    private var savedLocale: Locale? = null

    @Before fun pinClockAndLocale() {
        savedZone = TimeZone.getDefault()
        savedLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After fun restore() {
        TimeZone.setDefault(savedZone)
        Locale.setDefault(savedLocale)
    }

    private fun model(state: RunnerState) =
        SpeedScreenModel(state, ConnectivityState(hasResolvedNetwork = true, isOnline = true), AppSettings(), true, false)

    private fun shoot(name: String, tv: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            EdgeSpeedTheme(isTv = tv) { content() }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    private fun result() = model(DemoData.state(DemoScene.RESULT))

    // Phone
    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun phoneResultLight() = shoot("phone_result_light") { SpeedTestScreen(result(), actions) }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun phoneResultDark() = shoot("phone_result_dark") { SpeedTestScreen(result(), actions) }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun phoneDownload() = shoot("phone_download_light") { SpeedTestScreen(model(DemoData.state(DemoScene.DOWNLOAD)), actions) }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
    fun phoneFailureDark() = shoot("phone_failure_dark") {
        SpeedTestScreen(model(RunnerState(phase = TestPhase.Failed(TestFailure.Unreachable(captivePortal = true)))), actions)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun phoneHistoryLight() = shoot("phone_history_light") { HistoryScreen(history, HistoryHealth(), HistoryActions({}, {}, {})) }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun phoneLandscape() = shoot("phone_landscape_light") { SpeedTestScreen(result(), actions) }

    // Tablet
    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun tabletResultLight() = shoot("tablet_result_light") { SpeedTestScreen(result(), actions) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletResultDark() = shoot("tablet_result_dark") { SpeedTestScreen(result(), actions) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-night-xhdpi")
    fun tabletHistoryDark() = shoot("tablet_history_dark") { HistoryScreen(history, HistoryHealth(), HistoryActions({}, {}, {})) }

    // Foldable, half open on its side (tabletop)
    @Test
    @Config(qualifiers = "w673dp-h841dp-xxhdpi")
    fun foldTabletop() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(result(), actions) } }
        val fold = fakeFold(compose.activity, state = FoldingFeature.State.HALF_OPENED, orientation = FoldingFeature.Orientation.HORIZONTAL)
        publisher.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(fold)))
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/fold_tabletop_light.png")
    }

    // TV, 1080p
    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun tvResult() = shoot("tv_result", tv = true) { SpeedTestScreen(result(), actions) }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun tvIdle() = shoot("tv_idle", tv = true) { SpeedTestScreen(model(RunnerState()), actions) }
}
