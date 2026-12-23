package me.aashishvanand.speed.ui

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.tv.material3.Border as TvBorder
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvButtonDefaults
import androidx.tv.material3.IconButton as TvIconButton
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import kotlinx.coroutines.delay
import me.aashishvanand.speed.R
import me.aashishvanand.speed.data.AppSettings
import me.aashishvanand.speed.data.ConnectivityState
import me.aashishvanand.speed.engine.RunnerState
import me.aashishvanand.speed.engine.SpeedFormat
import me.aashishvanand.speed.engine.TestPhase

/** Everything the test screen shows, gathered by the caller from the ViewModel. */
data class SpeedScreenModel(
    val state: RunnerState,
    val connectivity: ConnectivityState,
    val settings: AppSettings,
    val didConsiderAutoStart: Boolean,
    val confirmingMeteredStart: Boolean
)

class SpeedScreenActions(
    val requestStart: () -> Unit,
    val cancel: () -> Unit,
    val confirmMeteredStart: () -> Unit,
    val dismissMeteredStart: () -> Unit,
    val openHistory: () -> Unit,
    val setStartsAutomatically: (Boolean) -> Unit,
    val setWarnsBeforeMeteredTest: (Boolean) -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedTestScreen(
    model: SpeedScreenModel,
    actions: SpeedScreenActions,
    startFocus: FocusRequester = remember { FocusRequester() },
    openScrolledToDetails: Boolean = false
) {
    val isTv = LocalIsTv.current
    val state = model.state
    val buttonFocus = remember { FocusFlag() }

    // Space starts a test from a keyboard, wherever focus is. While a test
    // runs, Space does nothing, even with Cancel focused: like fast.com and
    // Speedtest by Ookla, stopping takes a deliberate click, tap or Enter.
    val keyModifier = Modifier.onPreviewKeyEvent { event ->
        when {
            event.key != Key.Spacebar -> false

            state.isRunning -> true

            event.type == KeyEventType.KeyUp && !isTv -> {
                actions.requestStart()
                true
            }

            else -> false
        }
    }

    Scaffold(
        modifier = keyModifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {},
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                actions = { TopActions(model.settings, actions) },
                modifier = if (isTv) Modifier.padding(start = 48.dp, end = 48.dp, top = 27.dp) else Modifier
            )
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .background(backgroundBrush())
        ) {
            // Where the body starts in the window: hinge bounds are in window
            // coordinates, and the top bar and insets sit above the body.
            var bodyTopPx by remember { mutableFloatStateOf(0f) }
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .onGloballyPositioned { bodyTopPx = it.positionInWindow().y }
            ) {
                val layout = chooseLayout(
                    maxWidth,
                    maxHeight,
                    bodyTopPx,
                    hasContent = state.result != null || state.isRunning || state.phase is TestPhase.Failed
                )
                // Starting a run switches layouts (single column → two columns),
                // which rebuilds the main button; D-pad focus would fall to the
                // top bar. Read whether the button held focus as the layout
                // changes (the old one is still attached during composition)
                // and hand focus to the new one.
                val layoutKind = layout::class
                val hadFocus = remember(layoutKind) { buttonFocus.focused }
                LaunchedEffect(layoutKind) {
                    if (hadFocus) {
                        withFrameNanos { }
                        startFocus.requestFocus()
                    }
                }
                ScreenBody(model, actions, layout, startFocus, buttonFocus, openScrolledToDetails)
            }
        }
    }

    if (model.confirmingMeteredStart) {
        AlertDialog(
            onDismissRequest = actions.dismissMeteredStart,
            title = { Text(stringResource(R.string.metered_title)) },
            text = { Text(stringResource(R.string.metered_message)) },
            confirmButton = { TextButton(onClick = actions.confirmMeteredStart) { Text(stringResource(R.string.action_start)) } },
            dismissButton = { TextButton(onClick = actions.dismissMeteredStart) { Text(stringResource(R.string.action_cancel)) } }
        )
    }

    Announcer(state)

    // D-pad and keyboard: start on the main button at launch and after closing
    // History. The button is composed during layout (inside BoxWithConstraints),
    // so wait a frame for it to exist before asking for focus.
    // (Not when opening scrolled to the details: focus would scroll back to the button.)
    LaunchedEffect(startFocus) {
        withFrameNanos { }
        if (!openScrolledToDetails) startFocus.requestFocus()
    }
}

@Composable
private fun backgroundBrush(): Brush {
    val dark = isSystemInDarkTheme() || LocalIsTv.current
    val bg = MaterialTheme.colorScheme.background
    return Brush.linearGradient(
        if (dark) listOf(CfOrange.copy(alpha = 0.22f), bg, bg) else listOf(CfOrange.copy(alpha = 0.34f), CfOrange.copy(alpha = 0.08f), bg)
    )
}

@Composable
private fun TopActions(settings: AppSettings, actions: SpeedScreenActions) {
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    if (isTv) {
        TvIconButton(onClick = actions.openHistory) {
            BridgeTvContentColor { Icon(Icons.Outlined.History, contentDescription = stringResource(R.string.action_history)) }
        }
        Spacer(Modifier.width(12.dp))
    } else {
        IconButton(onClick = actions.openHistory) {
            Icon(Icons.Outlined.History, contentDescription = stringResource(R.string.action_history))
        }
    }
    Box {
        if (isTv) {
            TvIconButton(onClick = { menuOpen = true }) {
                BridgeTvContentColor { Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.action_options)) }
            }
        } else {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.action_options))
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.option_start_automatically)) },
                trailingIcon = { Checkbox(checked = settings.startsAutomatically, onCheckedChange = null) },
                onClick = { actions.setStartsAutomatically(!settings.startsAutomatically) }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.option_warn_metered)) },
                trailingIcon = { Checkbox(checked = settings.warnsBeforeMeteredTest, onCheckedChange = null) },
                onClick = { actions.setWarnsBeforeMeteredTest(!settings.warnsBeforeMeteredTest) }
            )
            if (!isTv) {
                HorizontalDivider()
                Text(
                    stringResource(R.string.option_not_affiliated),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.option_privacy_policy)) },
                    onClick = {
                        menuOpen = false
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, PRIVACY_POLICY_URL.toUri())) }
                    }
                )
            }
        }
    }
}

// region Layout

/** How the screen arranges itself, from the window size and fold posture, not the device type. */
sealed interface ScreenLayout {
    /** Phones, narrow windows, folded cover screens. */
    data object SingleColumn : ScreenLayout

    /** Tablets, landscape phones, unfolded foldables, TV: the test on the left, details on the right. */
    data class TwoColumn(val gap: Dp) : ScreenLayout

    /** Half-open with a horizontal hinge: the numbers above the fold, the controls and details below. */
    data class Tabletop(val topHeight: Dp, val hingeHeight: Dp) : ScreenLayout
}

@Composable
private fun chooseLayout(width: Dp, height: Dp, bodyTopPx: Float, hasContent: Boolean): ScreenLayout {
    val posture = currentWindowAdaptiveInfo().windowPosture
    val density = LocalDensity.current
    val hinge = posture.hingeList.firstOrNull { it.isSeparating }
    if (posture.isTabletop && hinge != null) {
        val bounds = hinge.bounds
        val top = with(density) { (bounds.top - bodyTopPx).toDp() }
        val hingeHeight = with(density) { (bounds.bottom - bounds.top).toDp() }
        // A hinge too close to the top bar leaves no room for the numbers above it.
        if (top >= 160.dp && top < height) return ScreenLayout.Tabletop(topHeight = top, hingeHeight = hingeHeight)
    }
    if (hinge != null && hinge.isVertical) {
        // Book posture: split at the hinge, so nothing sits across it.
        return ScreenLayout.TwoColumn(gap = with(density) { (hinge.bounds.right - hinge.bounds.left).toDp() }.coerceAtLeast(24.dp))
    }
    // Two columns only once each can be about phone-wide, and only once there
    // is something for the second column to show.
    return if (width >= 600.dp && hasContent && (height < 480.dp || width >= 720.dp)) ScreenLayout.TwoColumn(24.dp) else ScreenLayout.SingleColumn
}

@Composable
private fun ScreenBody(
    model: SpeedScreenModel,
    actions: SpeedScreenActions,
    layout: ScreenLayout,
    startFocus: FocusRequester,
    buttonFocus: FocusFlag,
    openScrolledToDetails: Boolean
) {
    // The scroll that holds the result cards; the `details` demo scene opens at its end.
    val detailsScroll = rememberScrollState()
    LaunchedEffect(openScrolledToDetails, detailsScroll.maxValue) {
        if (openScrolledToDetails && detailsScroll.maxValue > 0) detailsScroll.scrollTo(detailsScroll.maxValue)
    }
    val isTv = LocalIsTv.current
    // Overscan-safe margins on TV (TopAppBar already applies top = 27.dp).
    val outer = if (isTv) {
        PaddingValues(start = 48.dp, end = 48.dp, top = 0.dp, bottom = 27.dp)
    } else {
        PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    }
    val state = model.state
    val result = state.result
    val showMap = !isTv

    when (layout) {
        ScreenLayout.SingleColumn -> {
            Column(
                Modifier.fillMaxSize().verticalScroll(detailsScroll).padding(outer),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    PrimaryColumn(model, actions, startFocus, buttonFocus)
                    if (result != null) ResultSections(result, showMap)
                }
            }
        }

        is ScreenLayout.TwoColumn -> {
            // Room inside each scroll for the TV focus ring and scale, which it would clip.
            val focusRoom = PaddingValues(vertical = if (isTv) 6.dp else 0.dp)
            Row(
                Modifier.fillMaxSize().padding(outer),
                horizontalArrangement = Arrangement.spacedBy(layout.gap, Alignment.CenterHorizontally)
            ) {
                // Each column scrolls on its own, so neither stretches to the other's height.
                Column(
                    Modifier.weight(1f).widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(focusRoom),
                    // Tighter on TV so the main button fits on a 1080p screen.
                    verticalArrangement = Arrangement.spacedBy(if (isTv) 14.dp else 24.dp)
                ) {
                    PrimaryColumn(model, actions, startFocus, buttonFocus, showChips = false)
                }
                Column(
                    Modifier.weight(1f).widthIn(max = 560.dp).verticalScroll(detailsScroll).padding(focusRoom),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    if (state.isRunning || state.phase == TestPhase.Finished) StatChips(state)
                    if (result != null) ResultSections(result, showMap)
                }
            }
        }

        is ScreenLayout.Tabletop -> {
            Column(Modifier.fillMaxSize()) {
                // Top half: the numbers, readable from across the table.
                Column(
                    Modifier.fillMaxWidth().height(layout.topHeight).padding(outer),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Header(model)
                    Spacer(Modifier.height(12.dp))
                    HeroOrFailure(state, Modifier.widthIn(max = 560.dp))
                }
                Spacer(Modifier.height(layout.hingeHeight))
                // Bottom half: the controls and details, within thumb reach.
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(outer),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ActionButton(state, actions, startFocus, buttonFocus)
                    if (state.isRunning || state.phase == TestPhase.Finished) StatChips(state, Modifier.widthIn(max = 640.dp))
                    if (result != null) {
                        Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) { ResultSections(result, showMap) }
                    }
                }
            }
        }
    }
}

/** Header, live numbers and the action button. */
@Composable
private fun ColumnScope.PrimaryColumn(
    model: SpeedScreenModel,
    actions: SpeedScreenActions,
    startFocus: FocusRequester,
    buttonFocus: FocusFlag,
    showChips: Boolean = true
) {
    val state = model.state
    Header(model)
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        HeroOrFailure(state)
        if (showChips && (state.phase == TestPhase.Finished || state.isRunning)) StatChips(state)
    }
    // Right under the numbers, so "Test Again" doesn't sit below every result card.
    ActionButton(state, actions, startFocus, buttonFocus, Modifier.align(Alignment.CenterHorizontally))
}

/** Whether the main button holds focus; plain field, so focus moves don't recompose. */
private class FocusFlag {
    var focused = false
}

@Composable
private fun HeroOrFailure(state: RunnerState, modifier: Modifier = Modifier) {
    val phase = state.phase
    if (phase is TestPhase.Failed) FailureCard(phase.failure, modifier) else HeroCard(state, modifier)
}

@Composable
private fun ActionButton(
    state: RunnerState,
    actions: SpeedScreenActions,
    focus: FocusRequester,
    focusFlag: FocusFlag,
    modifier: Modifier = Modifier
) {
    val buttonModifier = modifier
        .fillMaxWidth()
        .widthIn(max = 420.dp)
        .padding(horizontal = 24.dp)
        .heightIn(min = 52.dp)
        .focusRequester(focus)
        .onFocusChanged { focusFlag.focused = it.isFocused }
    val running = state.isRunning
    val title = stringResource(
        when {
            running -> R.string.action_cancel
            state.phase is TestPhase.Failed -> R.string.action_try_again
            state.phase == TestPhase.Finished -> R.string.action_test_again
            else -> R.string.action_start
        }
    )
    // One button that restyles itself, not a Button swapped for an
    // OutlinedButton: swapping destroys the focused node, and on a TV focus
    // then fell to History, so OK during an auto-started run opened History.
    if (LocalIsTv.current) {
        val primary = TvMaterialTheme.colorScheme.primary
        val onPrimary = TvMaterialTheme.colorScheme.onPrimary
        val onSurface = TvMaterialTheme.colorScheme.onSurface
        TvButton(
            onClick = if (running) actions.cancel else actions.requestStart,
            modifier = buttonModifier,
            colors = if (running) {
                TvButtonDefaults.colors(
                    containerColor = Color.Transparent,
                    contentColor = primary,
                    focusedContainerColor = primary.copy(alpha = 0.16f),
                    focusedContentColor = onSurface
                )
            } else {
                TvButtonDefaults.colors(
                    containerColor = primary,
                    contentColor = onPrimary,
                    focusedContainerColor = primary,
                    focusedContentColor = onPrimary
                )
            },
            border = TvButtonDefaults.border(
                border = if (running) {
                    TvBorder(BorderStroke(1.dp, TvMaterialTheme.colorScheme.border), shape = CircleShape)
                } else {
                    TvBorder.None
                },
                focusedBorder = TvBorder(BorderStroke(3.dp, onSurface), shape = CircleShape)
            ),
            scale = TvButtonDefaults.scale(focusedScale = 1.03f)
        ) {
            BridgeTvContentColor {
                Text(title, style = TvMaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }
        }
        return
    }
    Button(
        onClick = if (running) actions.cancel else actions.requestStart,
        modifier = buttonModifier,
        colors = if (running) ButtonDefaults.outlinedButtonColors() else ButtonDefaults.buttonColors(),
        elevation = if (running) null else ButtonDefaults.buttonElevation(),
        border = if (running) ButtonDefaults.outlinedButtonBorder(enabled = true) else null
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

// endregion

// region Header

@Composable
private fun Header(model: SpeedScreenModel) {
    val reduceMotion = LocalReduceMotion.current
    val title = stringResource(
        when (model.state.phase) {
            TestPhase.Idle, is TestPhase.Failed -> R.string.title_idle
            TestPhase.Finished -> R.string.title_finished
            else -> R.string.title_running
        }
    )
    // Re-evaluated every minute so "Measured 5 min ago" keeps up on a TV left open.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            now = System.currentTimeMillis()
        }
    }
    val status = statusText(model, now)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AnimatedContent(title, transitionSpec = { fade(reduceMotion) }, label = "title") {
            Text(
                it,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
        }
        AnimatedContent(status, transitionSpec = { fade(reduceMotion) }, label = "status") {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

private fun fade(reduceMotion: Boolean) = if (reduceMotion) {
    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
} else {
    fadeIn(tween(220)) togetherWith
        fadeOut(tween(220))
}

@Composable
private fun statusText(model: SpeedScreenModel, now: Long): String {
    val net = model.connectivity
    val prompt = stringResource(if (LocalIsTv.current) R.string.start_prompt_tv else R.string.start_prompt_touch)
    return when (model.state.phase) {
        TestPhase.Idle -> when {
            // Explain why nothing happened on launch rather than leaving the
            // user to wonder whether the app is broken.
            net.hasResolvedNetwork && !net.isOnline -> stringResource(R.string.status_offline)

            model.didConsiderAutoStart && net.hasResolvedNetwork && !net.allowsAutomaticTest ->
                if (net.isDataSaverOn) stringResource(R.string.status_data_saver, prompt) else stringResource(R.string.status_metered, prompt)

            else -> stringResource(R.string.status_ready)
        }

        TestPhase.Connecting -> stringResource(R.string.status_connecting)

        TestPhase.Latency -> stringResource(R.string.status_latency)

        TestPhase.Download -> stringResource(R.string.status_download)

        TestPhase.Upload -> stringResource(R.string.status_upload)

        TestPhase.Finished -> {
            val result = model.state.result ?: return stringResource(R.string.status_measured_now)
            val whenText = if (now - result.dateMillis < 60_000) {
                stringResource(R.string.status_measured_now)
            } else {
                stringResource(
                    R.string.status_measured_ago,
                    DateUtils.getRelativeTimeSpanString(result.dateMillis, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()
                )
            }
            stringResource(R.string.status_data_used, whenText, SpeedFormat.bytes(result.bytesTransferred))
        }

        is TestPhase.Failed -> stringResource(R.string.status_failed)
    }
}

/**
 * Tells TalkBack what the run is doing at each step, but not the 5 Hz number
 * updates, which would drown everything else out. A polite live region, the
 * replacement for the deprecated announceForAccessibility.
 */
@Composable
private fun Announcer(state: RunnerState) {
    val result = state.result
    val text = when (val phase = state.phase) {
        TestPhase.Latency -> stringResource(R.string.announce_latency)

        TestPhase.Download -> stringResource(R.string.announce_download)

        TestPhase.Upload -> stringResource(R.string.announce_upload)

        TestPhase.Finished -> if (result != null) {
            stringResource(
                R.string.announce_finished,
                SpeedFormat.text(result.download.p90Mbps),
                SpeedFormat.text(result.upload.p90Mbps),
                SpeedFormat.number(result.idleLatency.medianMs, 0)
            )
        } else {
            ""
        }

        is TestPhase.Failed -> stringResource(R.string.announce_failed, phase.failure.title())

        else -> ""
    }
    Box(
        Modifier
            .size(1.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                if (text.isNotEmpty()) contentDescription = text
            }
    )
}

// endregion
