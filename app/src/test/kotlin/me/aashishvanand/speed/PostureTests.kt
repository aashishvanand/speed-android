package me.aashishvanand.speed

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.testing.layout.FoldingFeature as fakeFold
import androidx.window.testing.layout.TestWindowLayoutInfo
import androidx.window.testing.layout.WindowLayoutInfoPublisherRule
import me.aashishvanand.speed.data.AppSettings
import me.aashishvanand.speed.data.ConnectivityState
import me.aashishvanand.speed.ui.EdgeSpeedTheme
import me.aashishvanand.speed.ui.SpeedScreenActions
import me.aashishvanand.speed.ui.SpeedScreenModel
import me.aashishvanand.speed.ui.SpeedTestScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Fold postures, with a fake hinge published through WindowInfoTracker.
 * Nothing interactive may sit across a separating hinge.
 */
@RunWith(RobolectricTestRunner::class)
class PostureTests {
    private val publisher = WindowLayoutInfoPublisherRule()
    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val chain: TestRule = RuleChain.outerRule(publisher).around(composeRule)

    private val model = SpeedScreenModel(
        DemoData.state(DemoScene.RESULT),
        ConnectivityState(hasResolvedNetwork = true),
        AppSettings(),
        didConsiderAutoStart = true,
        confirmingMeteredStart = false
    )
    private val actions = SpeedScreenActions({}, {}, {}, {}, {}, {}, {})

    private fun publish(state: FoldingFeature.State, orientation: FoldingFeature.Orientation, size: Int = 0) {
        val fold = fakeFold(composeRule.activity, state = state, orientation = orientation, size = size)
        publisher.overrideWindowLayoutInfo(TestWindowLayoutInfo(listOf(fold)))
    }

    private fun hingeDp(state: FoldingFeature.State, orientation: FoldingFeature.Orientation): Pair<Dp, Dp> {
        val density = composeRule.activity.resources.displayMetrics.density
        val bounds = fakeFold(composeRule.activity, state = state, orientation = orientation).bounds
        return if (orientation == FoldingFeature.Orientation.HORIZONTAL) {
            (bounds.top / density).dp to (bounds.bottom / density).dp
        } else {
            (bounds.left / density).dp to (bounds.right / density).dp
        }
    }

    @Test
    @Config(qualifiers = "w673dp-h841dp")
    fun tabletopPutsTheNumbersAboveTheHingeAndTheControlsBelow() {
        composeRule.setContent { EdgeSpeedTheme { SpeedTestScreen(model, actions) } }
        publish(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL)
        composeRule.waitForIdle()
        val (hingeTop, hingeBottom) = hingeDp(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL)

        val hero = composeRule.onNodeWithContentDescription("Download, 90th percentile").getUnclippedBoundsInRoot()
        val button = composeRule.onNodeWithText("Test Again").getUnclippedBoundsInRoot()
        assertTrue("hero ${hero.bottom} should end above the hinge at $hingeTop", hero.bottom <= hingeTop)
        assertTrue("button ${button.top} should start below the hinge at $hingeBottom", button.top >= hingeBottom)
    }

    /** The Pixel 9 Pro Fold's inner screen held landscape (883×852 dp): the emulator froze here. */
    @Test(timeout = 20_000)
    @Config(qualifiers = "w883dp-h852dp")
    fun tabletopOnAWideInnerScreenLaysOutWithoutHanging() {
        composeRule.setContent { EdgeSpeedTheme { SpeedTestScreen(model, actions) } }
        publish(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.HORIZONTAL)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Test Again").assertExists()
    }

    @Test
    @Config(qualifiers = "w841dp-h673dp")
    fun bookPostureSplitsTheColumnsAtTheHinge() {
        composeRule.setContent { EdgeSpeedTheme { SpeedTestScreen(model, actions) } }
        publish(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.VERTICAL)
        composeRule.waitForIdle()
        val (hingeLeft, hingeRight) = hingeDp(FoldingFeature.State.HALF_OPENED, FoldingFeature.Orientation.VERTICAL)

        val button = composeRule.onNodeWithText("Test Again").getUnclippedBoundsInRoot()
        val server = composeRule.onNodeWithText("Server Location").getUnclippedBoundsInRoot()
        assertTrue("button ${button.right} should end left of the hinge at $hingeLeft", button.right <= hingeLeft)
        assertTrue("details ${server.left} should start right of the hinge at $hingeRight", server.left >= hingeRight)
    }

    @Test
    @Config(qualifiers = "w673dp-h841dp")
    fun aFlatFoldChangesNothing() {
        composeRule.setContent { EdgeSpeedTheme { SpeedTestScreen(model, actions) } }
        val before = composeRule.onNodeWithText("Test Again").getUnclippedBoundsInRoot()
        publish(FoldingFeature.State.FLAT, FoldingFeature.Orientation.HORIZONTAL)
        composeRule.waitForIdle()
        assertEquals(before, composeRule.onNodeWithText("Test Again").getUnclippedBoundsInRoot())
    }
}
