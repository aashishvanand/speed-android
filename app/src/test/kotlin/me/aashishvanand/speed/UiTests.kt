package me.aashishvanand.speed

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import me.aashishvanand.speed.data.AppSettings
import me.aashishvanand.speed.data.ConnectivityState
import me.aashishvanand.speed.data.HistoryEntry
import me.aashishvanand.speed.data.HistoryHealth
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.RunnerState
import me.aashishvanand.speed.engine.TestFailure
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

private val noActions = SpeedScreenActions({}, {}, {}, {}, {}, {}, {})

private fun model(state: RunnerState, connectivity: ConnectivityState = ConnectivityState(hasResolvedNetwork = true)) =
    SpeedScreenModel(state, connectivity, AppSettings(), didConsiderAutoStart = true, confirmingMeteredStart = false)

private fun hasStateDescription(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class SpeedScreenTests {
    @get:Rule val compose = createComposeRule()

    @Test fun theFinishedHeroReadsAsOneNodeWithLabelAndValue() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(DemoData.state(DemoScene.RESULT)), noActions) } }
        compose.onNodeWithText("Speed Test Result").assertIsDisplayed()
        compose.onNodeWithContentDescription("Download, 90th percentile")
            .assert(hasStateDescription("487 Mbps"))
        compose.onNodeWithText("Test Again").assertIsDisplayed()
    }

    @Test fun resultCardsShowGradesInWordsAndHideTheIpUntilAsked() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(DemoData.state(DemoScene.RESULT)), noActions) } }
        compose.onNodeWithText("Network Quality").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Great").assertCountEquals(3)
        compose.onNodeWithText("San Jose (SJC)").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("203.0.113.42").assertCountEquals(0)
        compose.onNodeWithText("Show").performScrollTo().performClick()
        compose.onNodeWithText("203.0.113.42").assertIsDisplayed()
    }

    @Test fun theUsersAreaIsLabelledApproximate() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(DemoData.state(DemoScene.RESULT)), noActions) } }
        compose.onNodeWithText("Your area").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Sacramento, California (approx.)").assertIsDisplayed()
    }

    @Test fun noAreaRowWhenCloudflareGaveNoEstimate() {
        val base = DemoData.state(DemoScene.RESULT)
        val result = base.result!!
        val noArea = result.copy(meta = result.meta.copy(clientCity = null, clientRegion = null, clientLatitude = null, clientLongitude = null))
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(base.copy(result = noArea)), noActions) } }
        compose.onNodeWithText("San Jose (SJC)").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Your area").assertCountEquals(0)
    }

    @Test fun aRateLimitedRunExplainsItselfAndOffersARetry() {
        val state = RunnerState(phase = TestPhase.Failed(TestFailure.Rejected(429)))
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(state), noActions) } }
        compose.onNodeWithText("Test Refused").assertIsDisplayed()
        compose.onNodeWithText("speed.cloudflare.com is limiting requests from your network (HTTP 429). Wait a few minutes and try again.").assertIsDisplayed()
        compose.onNodeWithText("Try Again").assertIsDisplayed()
    }

    @Test fun aCaptivePortalGetsItsOwnWording() {
        val state = RunnerState(phase = TestPhase.Failed(TestFailure.Unreachable(captivePortal = true)))
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(state), noActions) } }
        compose.onNodeWithText("Can't Reach Cloudflare").assertIsDisplayed()
        compose.onNodeWithText("sign in", substring = true).assertIsDisplayed()
    }

    @Test fun pendingValuesReadAsPendingNotZero() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(RunnerState(phase = TestPhase.Latency)), noActions) } }
        compose.onNodeWithContentDescription("Ping").assert(hasStateDescription("Pending"))
        compose.onNodeWithContentDescription("Jitter").assert(hasStateDescription("Pending"))
    }

    @Test fun idleOnAMeteredNetworkSaysWhyNothingStarted() {
        val metered = ConnectivityState(hasResolvedNetwork = true, isOnline = true, isMetered = true)
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(RunnerState(), metered), noActions) } }
        compose.onNodeWithText("On a metered connection. Tap Start Test.").assertIsDisplayed()
    }

    @Test fun startAndCancelCallTheirActions() {
        var started = 0
        var cancelled = 0
        val actions = SpeedScreenActions({ started++ }, { cancelled++ }, {}, {}, {}, {}, {})
        var state by mutableStateOf(RunnerState())
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(state), actions) } }
        compose.onNodeWithText("Start Test").performClick()
        assertEquals(1, started)
        state = RunnerState(phase = TestPhase.Download)
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled)
    }

    @Test fun twoHundredPercentFontScaleStillShowsEveryCard() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                EdgeSpeedTheme { SpeedTestScreen(model(DemoData.state(DemoScene.RESULT)), noActions) }
            }
        }
        compose.onNodeWithContentDescription("Upload").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Latency Measurements").performScrollTo().assertIsDisplayed()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp")
class WideScreenTests {
    @get:Rule val compose = createComposeRule()

    @Test fun aTabletShowsTheTestAndTheDetailsSideBySide() {
        compose.setContent { EdgeSpeedTheme { SpeedTestScreen(model(DemoData.state(DemoScene.RESULT)), noActions) } }
        // Both columns are on screen at once, without scrolling.
        compose.onNodeWithText("Test Again").assertIsDisplayed()
        compose.onNodeWithText("Network Quality").assertIsDisplayed()
        compose.onNodeWithText("Server Location").assertIsDisplayed()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HistoryScreenTests {
    @get:Rule val compose = createComposeRule()

    private val entries = DemoData.history().mapIndexed { i, e -> e.copy(id = i + 1L) }

    @Test fun listsEveryResultWithItsNetwork() {
        compose.setContent { EdgeSpeedTheme { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, {}, {})) } }
        compose.onNodeWithText("History").assertIsDisplayed()
        compose.onAllNodesWithText("Ethernet").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        compose.onNodeWithContentDescription("Download, 487 Mbps").assertIsDisplayed()
    }

    @Test fun deleteIsAnAccessibilityActionOnEachRow() {
        val deleted = mutableListOf<HistoryEntry>()
        compose.setContent { EdgeSpeedTheme { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, { deleted += it }, {})) } }
        val row = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and hasText("Ethernet", substring = true))[0]
        val action = row.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Delete" }
        compose.runOnUiThread { action.action() }
        assertEquals(ConnectionType.ETHERNET, deleted.single().connectionType)
    }

    @Test fun clearAllAsksFirst() {
        var cleared = 0
        compose.setContent { EdgeSpeedTheme { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, {}, { cleared++ })) } }
        compose.onNodeWithText("Clear All").performClick()
        compose.onNodeWithText("Delete all 9 results?").assertIsDisplayed()
        assertEquals(0, cleared)
        compose.onNodeWithText("Delete All").performClick()
        assertEquals(1, cleared)
    }

    @Test fun anEmptyHistorySaysSo() {
        compose.setContent { EdgeSpeedTheme { HistoryScreen(emptyList(), HistoryHealth(), HistoryActions({}, {}, {})) } }
        compose.onNodeWithText("No Results Yet").assertIsDisplayed()
        compose.onAllNodesWithText("Clear All").assertCountEquals(0)
    }

    @Test fun storeProblemsAreShownNotSwallowed() {
        compose.setContent { EdgeSpeedTheme { HistoryScreen(entries, HistoryHealth(isUsingTemporaryStore = true), HistoryActions({}, {}, {})) } }
        compose.onNodeWithText("History couldn't be opened", substring = true).assertIsDisplayed()
    }

    @Test fun tvHidesExportBecauseThereIsNoShareSheet() {
        compose.setContent {
            EdgeSpeedTheme(isTv = true) { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, {}, {})) }
        }
        compose.onAllNodesWithContentDescription("Export").assertCountEquals(0)
        compose.onNodeWithText("Clear All").assertIsDisplayed()
    }

    @Test fun openingARowShowsItsDetail() {
        compose.setContent { EdgeSpeedTheme { HistoryScreen(entries, HistoryHealth(), HistoryActions({}, {}, {})) } }
        compose.onNodeWithContentDescription("Download, 941.6 Mbps".let { "Download, 942 Mbps" }).performClick()
        compose.onNodeWithText("Result").assertIsDisplayed()
        compose.onNodeWithText("Measurements").assertIsDisplayed()
        // Rows merge label and value for TalkBack; below the fold, so scroll to each.
        compose.onNode(hasText("Latency During Upload") and hasText("20 ms")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Network Quality").performScrollTo().assertIsDisplayed()
        compose.onNode(hasText("Server") and hasText("San Jose (SJC)")).performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Not measured").assertCountEquals(0)
    }

    /** Rows saved before the database kept the full result. */
    @Test fun anOlderResultSaysWhatWasNotMeasured() {
        val old = HistoryEntry(1, 1_700_000_000_000, 100.0, 50.0, 10.0, 1.5, "Old ISP", ConnectionType.WIFI.code)
        compose.setContent { EdgeSpeedTheme { HistoryScreen(listOf(old), HistoryHealth(), HistoryActions({}, {}, {})) } }
        compose.onNodeWithContentDescription("Download, 100 Mbps").performClick()
        // Loaded latency twice, data used and server; and no grades without their inputs.
        compose.onAllNodesWithText("Not measured").assertCountEquals(4)
        compose.onAllNodesWithText("Network Quality").assertCountEquals(0)
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithContentDescription(label: String) =
    onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(label)))
