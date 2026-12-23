package me.aashishvanand.speed

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.withKeyDown
import me.aashishvanand.speed.data.AppSettings
import me.aashishvanand.speed.data.ConnectivityState
import me.aashishvanand.speed.data.HistoryEntry
import me.aashishvanand.speed.data.HistoryHealth
import me.aashishvanand.speed.engine.RunnerState
import me.aashishvanand.speed.engine.TestPhase
import me.aashishvanand.speed.ui.EdgeSpeedTheme
import me.aashishvanand.speed.ui.HistoryActions
import me.aashishvanand.speed.ui.HistoryScreen
import me.aashishvanand.speed.ui.SpeedScreenActions
import me.aashishvanand.speed.ui.SpeedScreenModel
import me.aashishvanand.speed.ui.SpeedTestScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A 1080p TV (960×540 dp), driven with the D-pad only. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-land-television")
@OptIn(ExperimentalTestApi::class)
class TvTests {
    @get:Rule val compose = createComposeRule()

    private fun SemanticsNode.allText(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            children.flatMap { it.allText() }

    /** The first label inside whatever has D-pad focus. */
    private fun focused(): String =
        compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().singleOrNull()?.allText()?.firstOrNull() ?: "(unlabelled)"

    private fun press(keys: List<Key>) = keys.forEach { key ->
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun press(key: Key) = press(listOf(key))

    private fun tv(content: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent {
        EdgeSpeedTheme(isTv = true) { content() }
    }

    @Test fun focusStaysOnTheMainButtonWhenAnAutoStartedRunBegins() {
        var state by mutableStateOf(RunnerState())
        tv {
            SpeedTestScreen(
                SpeedScreenModel(state, ConnectivityState(hasResolvedNetwork = true), AppSettings(), true, false),
                SpeedScreenActions({}, {}, {}, {}, {}, {}, {})
            )
        }
        assertEquals("Start Test", focused())
        // Auto-start flips the screen to running with no key press.
        state = RunnerState(phase = TestPhase.Latency)
        compose.waitForIdle()
        assertEquals("Cancel", focused())
    }

    @Test fun focusStartsOnTheMainButtonAndReachesEveryResultCard() {
        val model = SpeedScreenModel(DemoData.state(DemoScene.RESULT), ConnectivityState(hasResolvedNetwork = true), AppSettings(), true, false)
        tv { SpeedTestScreen(model, SpeedScreenActions({}, {}, {}, {}, {}, {}, {})) }

        assertEquals("Test Again", focused())
        press(Key.DirectionRight)
        assertEquals("Network Quality", focused())
        // The server card holds the IP button, so the button is the stop.
        press(Key.DirectionDown)
        assertTrue(focused().startsWith("Your IP"))
        press(Key.DirectionDown)
        assertEquals("Latency Measurements", focused())
        // ...and back up to the top bar.
        val path = (1..6).map {
            press(Key.DirectionUp)
            focused()
        }
        assertTrue("$path", "History" in path)
    }

    @Test fun theIpIsRevealedWithTheSelectButton() {
        val model = SpeedScreenModel(DemoData.state(DemoScene.RESULT), ConnectivityState(hasResolvedNetwork = true), AppSettings(), true, false)
        tv { SpeedTestScreen(model, SpeedScreenActions({}, {}, {}, {}, {}, {}, {})) }
        press(listOf(Key.DirectionRight, Key.DirectionDown, Key.DirectionCenter))
        compose.onNodeWithText("203.0.113.42").assertIsDisplayed()
    }

    @Test fun longPressingSelectOnAHistoryRowOffersDelete() {
        val entries = DemoData.history().mapIndexed { i, e -> e.copy(id = i + 1L) }
        val deleted = mutableListOf<HistoryEntry>()
        tv { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, { deleted += it }, {})) }

        // Focus starts on the newest result, without a key press.
        assertEquals("the newest row", "Wi-Fi", focused())
        compose.onRoot().performKeyInput {
            withKeyDown(Key.DirectionCenter) { advanceEventTime(1_000) }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Delete").assertIsDisplayed()
            .performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals(listOf(entries.first()), deleted)
    }

    @Test fun rightClickingAHistoryRowOffersDelete() {
        val entries = DemoData.history().mapIndexed { i, e -> e.copy(id = i + 1L) }
        tv { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, {}, {})) }

        compose.onNode(isFocused()).performMouseInput { rightClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Delete").assertIsDisplayed()
    }
}
