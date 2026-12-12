package me.aashishvanand.speed

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import me.aashishvanand.speed.data.AppSettings
import me.aashishvanand.speed.data.ConnectivityState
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

private val none = SpeedScreenActions({}, {}, {}, {}, {}, {}, {})

private fun screen(state: RunnerState) =
    SpeedScreenModel(state, ConnectivityState(hasResolvedNetwork = true), AppSettings(), didConsiderAutoStart = true, confirmingMeteredStart = false)

/** Every control can be hit with a finger: at least 48×48 dp of touch area. */
private fun ComposeContentTestRule.assertTouchTargetsAtLeast48dp() {
    val density = density.density

    // Off-screen (scrolled away) controls have empty touch bounds; use their layout size.
    fun SemanticsNode.touchSize() = touchBoundsInRoot.size.takeIf { !it.isEmpty() } ?: Size(size.width.toFloat(), size.height.toFloat())
    val small = onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { node ->
        val t = node.touchSize()
        t.width / density < 47.5f || t.height / density < 47.5f
    }
    assertTrue("under 48 dp: " + small.map { it.label() to it.touchSize() / density }, small.isEmpty())
}

private fun SemanticsNode.label(): String =
    config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
        ?: config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
        ?: children.firstOrNull()?.label()
        ?: "#$id"

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
@OptIn(ExperimentalTestApi::class)
class PhoneInputTests {
    @get:Rule val compose = createComposeRule()

    @Test fun spaceStartsATestFromAKeyboardButNotWhileOneIsRunning() {
        var started = 0
        var state by mutableStateOf(RunnerState())
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(screen(state), SpeedScreenActions({ started++ }, {}, {}, {}, {}, {}, {})) } }
        compose.onRoot().performKeyInput { pressKey(Key.Spacebar) }
        assertEquals(1, started)
        state = RunnerState(phase = TestPhase.Download)
        compose.waitForIdle()
        compose.onRoot().performKeyInput { pressKey(Key.Spacebar) }
        assertEquals(1, started)
    }

    @Test fun spaceDoesntCancelARunningTestEvenWithCancelFocusedButEnterDoes() {
        var cancelled = 0
        var started = 0
        var state by mutableStateOf(RunnerState(phase = TestPhase.Upload))
        compose.setContent {
            EdgeSpeedTheme {
                SpeedTestScreen(
                    screen(state),
                    SpeedScreenActions({ started++ }, {
                        cancelled++
                        state = RunnerState()
                    }, {}, {}, {}, {}, {})
                )
            }
        }
        val cancel = compose.onNodeWithText("Cancel")
        cancel.performSemanticsAction(SemanticsActions.RequestFocus)
        cancel.assertIsFocused()
        cancel.performKeyInput { pressKey(Key.Spacebar) }
        compose.waitForIdle()
        assertEquals(0, cancelled)
        cancel.performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        assertEquals(1, cancelled)
        // One press, one action: the Start button that replaces Cancel
        // mustn't also catch the same press.
        assertEquals(0, started)
    }

    @Test fun theDetailsDemoSceneOpensAtTheResultCards() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(screen(DemoData.state(DemoScene.DETAILS)), none, openScrolledToDetails = true) } }
        compose.onNodeWithText("Latency Measurements").assertIsDisplayed()
    }

    @Test fun resultScreenTouchTargets() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(screen(DemoData.state(DemoScene.RESULT)), none) } }
        compose.assertTouchTargetsAtLeast48dp()
    }

    @Test fun historyTouchTargets() {
        val entries = DemoData.history().mapIndexed { i, e -> e.copy(id = i + 1L) }
        compose.setContent { EdgeSpeedTheme { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, {}, {})) } }
        compose.assertTouchTargetsAtLeast48dp()
    }
}

/** Landscape phone: compact height, so the numbers go left and the details right. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w891dp-h411dp-land")
class LandscapePhoneTests {
    @get:Rule val compose = createComposeRule()

    @Test fun detailsMoveToASecondColumn() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(screen(DemoData.state(DemoScene.RESULT)), none) } }
        val button = compose.onNodeWithText("Test Again").getUnclippedBoundsInRoot()
        val quality = compose.onNodeWithText("Network Quality").getUnclippedBoundsInRoot()
        assertTrue("details sit to the right of the button", quality.left >= button.right)
        compose.onNodeWithText("Network Quality").assertIsDisplayed()
    }

    @Test fun idleStaysOneColumnWithNothingToFillTheSecond() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(screen(RunnerState()), none) } }
        compose.onNodeWithText("Start Test").assertIsDisplayed()
    }
}

/** A 7" tablet in portrait (medium width): one roomy column, not two cramped ones. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w600dp-h960dp")
class MediumWidthTests {
    @get:Rule val compose = createComposeRule()

    @Test fun staysOneColumnAndCapsItsWidth() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(screen(DemoData.state(DemoScene.RESULT)), none) } }
        val hero = compose.onNodeWithContentDescription("Download, 90th percentile").getUnclippedBoundsInRoot()
        val quality = compose.onNodeWithText("Network Quality").getUnclippedBoundsInRoot()
        assertTrue("details below the hero", quality.top > hero.bottom)
        assertTrue("column capped at 640 dp", hero.right - hero.left <= 640.dp)
    }
}

/** Expanded width: the history list and the selected result side by side. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp")
class ExpandedHistoryTests {
    @get:Rule val compose = createComposeRule()

    @Test fun listAndDetailShareTheScreen() {
        val entries = DemoData.history().mapIndexed { i, e -> e.copy(id = i + 1L) }
        compose.setContent { EdgeSpeedTheme { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, {}, {})) } }
        compose.onNodeWithText("Select a result to see its details.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Download, 942 Mbps").performClick()
        // The list stays put next to the detail.
        compose.onNodeWithText("Measurements").assertIsDisplayed()
        compose.onNodeWithContentDescription("Download, 487 Mbps").assertIsDisplayed()
    }
}
