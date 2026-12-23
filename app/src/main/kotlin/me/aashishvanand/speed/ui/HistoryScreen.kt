package me.aashishvanand.speed.ui

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowCircleDown
import androidx.compose.material.icons.outlined.ArrowCircleUp
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffold
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.tv.material3.Border as TvBorder
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvButtonDefaults
import androidx.tv.material3.IconButton as TvIconButton
import androidx.tv.material3.ListItem as TvListItem
import androidx.tv.material3.ListItemDefaults as TvListItemDefaults
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import java.io.File
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.aashishvanand.speed.R
import me.aashishvanand.speed.data.HistoryCsv
import me.aashishvanand.speed.data.HistoryEntry
import me.aashishvanand.speed.data.HistoryHealth
import me.aashishvanand.speed.data.HistoryStore
import me.aashishvanand.speed.engine.ConnectionType
import me.aashishvanand.speed.engine.SpeedFormat

class HistoryActions(
    val close: () -> Unit,
    val delete: (HistoryEntry) -> Unit,
    val clearAll: () -> Unit
)

/**
 * History as a list-detail pair: side by side on wide windows, one pane at a
 * time on narrow ones. Back closes the detail pane first, then history.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun HistoryScreen(entries: List<HistoryEntry>?, health: HistoryHealth, actions: HistoryActions) {
    val navigator = rememberListDetailPaneScaffoldNavigator<Long>()
    val scope = rememberCoroutineScope()
    BackHandler(enabled = navigator.canNavigateBack()) { scope.launch { navigator.navigateBack() } }
    BackHandler(enabled = !navigator.canNavigateBack(), onBack = actions.close)

    val selectedId = navigator.currentDestination?.contentKey
    val selected = entries?.firstOrNull { it.id == selectedId }

    ListDetailPaneScaffold(
        directive = navigator.scaffoldDirective,
        value = navigator.scaffoldValue,
        // Paint the panes: the empty detail placeholder has no Scaffold of its own.
        modifier = Modifier.background(MaterialTheme.colorScheme.background),
        listPane = {
            AnimatedPane {
                HistoryList(
                    entries = entries,
                    health = health,
                    actions = actions,
                    onOpen = { entry -> scope.launch { navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, entry.id) } }
                )
            }
        },
        detailPane = {
            AnimatedPane {
                if (selected != null) {
                    HistoryDetail(selected, onBack = { scope.launch { navigator.navigateBack() } }, showBack = navigator.canNavigateBack())
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.history_select_result), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryList(entries: List<HistoryEntry>?, health: HistoryHealth, actions: HistoryActions, onOpen: (HistoryEntry) -> Unit) {
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmingClearAll by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_title)) },
                modifier = if (isTv) Modifier.padding(start = 48.dp, end = 48.dp, top = 27.dp) else Modifier,
                navigationIcon = {
                    if (isTv) {
                        TvIconButton(onClick = actions.close) {
                            BridgeTvContentColor {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.history_done))
                            }
                        }
                    } else {
                        IconButton(onClick = actions.close) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.history_done))
                        }
                    }
                },
                actions = {
                    if (!entries.isNullOrEmpty()) {
                        // TV has no share sheet to hand a file to.
                        if (isTv) {
                            TvButton(
                                onClick = { confirmingClearAll = true },
                                colors = TvButtonDefaults.colors(
                                    containerColor = Color.Transparent,
                                    contentColor = TvMaterialTheme.colorScheme.primary,
                                    focusedContainerColor = TvMaterialTheme.colorScheme.primaryContainer,
                                    focusedContentColor = TvMaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                border = TvButtonDefaults.border(
                                    focusedBorder = TvBorder(
                                        BorderStroke(3.dp, TvMaterialTheme.colorScheme.primary),
                                        shape = CircleShape
                                    )
                                )
                            ) { BridgeTvContentColor { Text(stringResource(R.string.history_clear_all)) } }
                        } else {
                            IconButton(onClick = { scope.launch { shareCsv(context, entries, HistoryCsv.HISTORY_FILE_NAME) } }) {
                                Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.history_export))
                            }
                            TextButton(onClick = { confirmingClearAll = true }) { Text(stringResource(R.string.history_clear_all)) }
                        }
                    }
                }
            )
        }
    ) { padding ->
        val outer = if (isTv) {
            PaddingValues(start = 48.dp, end = 48.dp, top = 0.dp, bottom = 27.dp)
        } else {
            PaddingValues(horizontal = 0.dp)
        }
        val healthText = healthMessage(health)
        // TV: start on the newest result, and land there again after a delete
        // removes the row that had focus. Waits a frame so the row exists.
        val firstRow = remember { FocusRequester() }
        val firstId = entries?.firstOrNull()?.id
        if (isTv && firstId != null) {
            LaunchedEffect(firstId) {
                withFrameNanos { }
                runCatching { firstRow.requestFocus() }
            }
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = outer) {
            healthText?.let { message ->
                item(key = "health") { HealthBanner(message) }
            }
            when {
                entries == null -> Unit

                entries.isEmpty() -> item(key = "empty") { EmptyHistory() }

                else -> {
                    items(entries, key = { it.id }) { entry ->
                        val first = entry.id == entries.first().id
                        HistoryRow(
                            entry,
                            onOpen = { onOpen(entry) },
                            onDelete = { actions.delete(entry) },
                            modifier = if (first) Modifier.focusRequester(firstRow) else Modifier
                        )
                        HorizontalDivider()
                    }
                    item(key = "footer") { HistoryFooter() }
                }
            }
        }
    }
    if (confirmingClearAll && !entries.isNullOrEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmingClearAll = false },
            title = { Text(pluralStringResource(R.plurals.history_clear_confirm, entries.size, entries.size)) },
            text = { Text(stringResource(R.string.history_clear_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmingClearAll = false
                    actions.clearAll()
                }) { Text(stringResource(R.string.history_delete_all), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmingClearAll = false }) { Text(stringResource(R.string.action_cancel)) } }
        )
    }
}

@Composable
private fun healthMessage(health: HistoryHealth): String? = when {
    health.isUsingTemporaryStore -> stringResource(R.string.history_health_temporary)
    health.didResetUnreadableStore -> stringResource(R.string.history_health_reset)
    health.lastError != null -> stringResource(R.string.history_health_error, health.lastError!!)
    else -> null
}

@Composable
private fun HealthBanner(message: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
        Spacer(Modifier.width(10.dp))
        Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
    }
}

@Composable
private fun EmptyHistory() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 96.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.history_empty_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(stringResource(R.string.history_empty_message), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * One saved result. Swipe to delete on touch; long-press (select-and-hold on
 * a TV remote) or right-click opens a menu with Delete. TalkBack gets Delete
 * as a custom action.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun HistoryRow(entry: HistoryEntry, onOpen: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val isTv = LocalIsTv.current
    var menuOpen by remember { mutableStateOf(false) }
    val deleteLabel = stringResource(R.string.history_delete)
    val overline: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(connectionIcon(entry.connectionType), contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(entry.connectionType.label(), fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(formatDate(LocalContext.current, entry.dateMillis))
        }
    }
    val headline: @Composable () -> Unit = {
        // Side by side when they fit, wrapped at large text sizes.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Metric(Icons.Outlined.ArrowCircleDown, stringResource(R.string.hero_download), SpeedFormat.text(entry.downloadMbps))
            Metric(Icons.Outlined.ArrowCircleUp, stringResource(R.string.hero_upload), SpeedFormat.text(entry.uploadMbps))
            Metric(Icons.Outlined.Timer, stringResource(R.string.chip_latency), SpeedFormat.milliseconds(entry.pingMs))
            entry.jitterMs?.let { Metric(Icons.Outlined.GraphicEq, stringResource(R.string.chip_jitter), SpeedFormat.milliseconds(it, 1)) }
        }
    }
    val supporting: (@Composable () -> Unit)? = entry.ispName?.takeIf { it.isNotEmpty() }?.let { isp -> { Text(isp) } }
    val rowSemantics = Modifier.semantics(mergeDescendants = true) {
        customActions = listOf(
            CustomAccessibilityAction(deleteLabel) {
                onDelete()
                true
            }
        )
    }
    val openMenuOnSecondaryPress = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) menuOpen = true
            }
        }
    }
    val deleteMenu: @Composable () -> Unit = {
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(deleteLabel) },
                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onDelete()
                }
            )
        }
    }
    if (isTv) {
        Box {
            TvListItem(
                selected = false,
                onClick = onOpen,
                onLongClick = { menuOpen = true },
                modifier = modifier.then(openMenuOnSecondaryPress).then(rowSemantics),
                colors = TvListItemDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = TvMaterialTheme.colorScheme.onSurface,
                    focusedContentColor = TvMaterialTheme.colorScheme.onSurface
                ),
                border = TvListItemDefaults.border(
                    focusedBorder = TvBorder(
                        BorderStroke(3.dp, TvMaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(8.dp)
                    )
                ),
                scale = TvListItemDefaults.scale(focusedScale = 1.02f),
                overlineContent = { BridgeTvContentColor(overline) },
                headlineContent = { BridgeTvContentColor(headline) },
                supportingContent = supporting?.let { slot -> { BridgeTvContentColor(slot) } }
            )
            deleteMenu()
        }
        return
    }
    val row: @Composable () -> Unit = {
        Box {
            ListItem(
                modifier = modifier
                    .combinedClickable(onClick = onOpen, onLongClick = { menuOpen = true })
                    .then(openMenuOnSecondaryPress)
                    .then(rowSemantics),
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                overlineContent = overline,
                headlineContent = headline,
                supportingContent = supporting
            )
            deleteMenu()
        }
    }
    val dismissState = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        onDismiss = { value -> if (value == SwipeToDismissBoxValue.EndToStart) onDelete() },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = deleteLabel, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    ) { row() }
}

@Composable
private fun Metric(icon: ImageVector, name: String, value: String) {
    // The icon alone means nothing to TalkBack: "Download, 100 Mbps".
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "$name, $value" }
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Medium, softWrap = false)
    }
}

@Composable
private fun HistoryFooter() {
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            stringResource(R.string.history_retention, HistoryStore.RETENTION_LIMIT),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(stringResource(R.string.history_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (isTv) {
            Text(
                stringResource(R.string.history_privacy_tv, PRIVACY_POLICY_URL),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            TextButton(onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, PRIVACY_POLICY_URL.toUri())) }
            }) { Text(stringResource(R.string.option_privacy_policy)) }
        }
    }
}

/** One saved result at reading size, and (except on TV) this row as a CSV of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryDetail(entry: HistoryEntry, onBack: () -> Unit, showBack: Boolean) {
    val isTv = LocalIsTv.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_result)) },
                modifier = if (isTv) Modifier.padding(start = 48.dp, end = 48.dp, top = 27.dp) else Modifier,
                navigationIcon = {
                    if (showBack) {
                        if (isTv) {
                            TvIconButton(onClick = onBack) {
                                BridgeTvContentColor { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back)) }
                            }
                        } else {
                            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.back)) }
                        }
                    }
                },
                actions = {
                    if (!isTv) {
                        IconButton(onClick = { scope.launch { shareCsv(context, listOf(entry), HistoryCsv.RESULT_FILE_NAME) } }) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.history_export))
                        }
                    }
                }
            )
        }
    ) { padding ->
        val bodyPadding = if (isTv) {
            PaddingValues(start = 48.dp, end = 48.dp, top = 0.dp, bottom = 27.dp)
        } else {
            PaddingValues(16.dp)
        }
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bodyPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SpeedCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.history_measurements), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    InfoRow(stringResource(R.string.hero_download), SpeedFormat.text(entry.downloadMbps), valueWeight = FontWeight.SemiBold)
                    HorizontalDivider()
                    InfoRow(stringResource(R.string.hero_upload), SpeedFormat.text(entry.uploadMbps), valueWeight = FontWeight.SemiBold)
                    HorizontalDivider()
                    InfoRow(stringResource(R.string.chip_idle_latency), SpeedFormat.milliseconds(entry.pingMs), valueWeight = FontWeight.SemiBold)
                    HorizontalDivider()
                    // A single idle probe has no jitter: missing data, not 0 ms.
                    MeasuredRow(stringResource(R.string.chip_jitter), entry.jitterMs?.let { SpeedFormat.milliseconds(it, 1) })
                    HorizontalDivider()
                    MeasuredRow(stringResource(R.string.history_latency_download), entry.downloadLatencyMs?.let { SpeedFormat.milliseconds(it) })
                    HorizontalDivider()
                    MeasuredRow(stringResource(R.string.history_latency_upload), entry.uploadLatencyMs?.let { SpeedFormat.milliseconds(it) })
                    HorizontalDivider()
                    MeasuredRow(stringResource(R.string.history_data_used), entry.bytesTransferred?.let { SpeedFormat.bytes(it) })
                }
            }
            // As on the result screen: no card rather than a grade with a missing input.
            entry.quality?.let { QualityCard(it) }
            SpeedCard {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.history_network), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    InfoRow(stringResource(R.string.history_connection), entry.connectionType.label())
                    entry.ispName?.takeIf { it.isNotEmpty() }?.let {
                        HorizontalDivider()
                        InfoRow(stringResource(R.string.history_isp), it)
                    }
                    HorizontalDivider()
                    MeasuredRow(stringResource(R.string.server_server), dataCenterText(entry.coloCity, entry.colo))
                    HorizontalDivider()
                    InfoRow(stringResource(R.string.history_date), formatDate(context, entry.dateMillis, long = true))
                }
            }
        }
    }
}

/** A measurement, or "Not measured" for one the run (or an older version of the app) didn't record. */
@Composable
private fun MeasuredRow(label: String, value: String?) {
    InfoRow(label, value ?: stringResource(R.string.not_measured), valueWeight = if (value != null) FontWeight.SemiBold else null)
}

private fun connectionIcon(type: ConnectionType): ImageVector = when (type) {
    ConnectionType.WIFI -> Icons.Outlined.Wifi
    ConnectionType.CELLULAR -> Icons.Outlined.SignalCellularAlt
    ConnectionType.ETHERNET -> Icons.Outlined.Lan
    ConnectionType.OTHER, ConnectionType.UNKNOWN -> Icons.Outlined.Language
}

private fun formatDate(context: Context, millis: Long, long: Boolean = false): String {
    val date = Date(millis)
    val day = if (long) DateFormat.getLongDateFormat(context).format(date) else DateFormat.getMediumDateFormat(context).format(date)
    return "$day, ${DateFormat.getTimeFormat(context).format(date)}"
}

/**
 * Writes [entries] as CSV into a unique app-cache directory and hands it to the
 * share sheet through FileProvider. Later exports cannot change an earlier URI.
 */
private suspend fun shareCsv(context: Context, entries: List<HistoryEntry>, fileName: String) {
    val send = withContext(Dispatchers.IO) {
        val file = createExportFile(context.cacheDir, fileName)
        file.writeText(HistoryCsv.format(entries))
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
        Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TITLE, fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    runCatching { context.startActivity(Intent.createChooser(send, context.getString(R.string.export_chooser))) }
}

/** A unique directory keeps each shared URI immutable while retaining the friendly file name. */
internal fun createExportFile(cacheDir: File, fileName: String): File {
    val dir = File(File(cacheDir, "exports"), UUID.randomUUID().toString())
    check(dir.mkdirs()) { "Couldn't create CSV export directory" }
    return File(dir, fileName)
}
