package me.aashishvanand.speed.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowCircleDown
import androidx.compose.material.icons.outlined.ArrowCircleUp
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.PanTool
import androidx.compose.material.icons.outlined.PortableWifiOff
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import androidx.tv.material3.Border as TvBorder
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.ButtonDefaults as TvButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults as TvClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Surface as TvSurface
import androidx.tv.material3.SurfaceDefaults as TvSurfaceDefaults
import com.google.android.gms.maps.model.LatLng
import java.util.Locale
import me.aashishvanand.speed.R
import me.aashishvanand.speed.engine.LatencySummary
import me.aashishvanand.speed.engine.NetworkMeta
import me.aashishvanand.speed.engine.NetworkQuality
import me.aashishvanand.speed.engine.QualityGrade
import me.aashishvanand.speed.engine.RunnerState
import me.aashishvanand.speed.engine.SpeedFormat
import me.aashishvanand.speed.engine.TestFailure
import me.aashishvanand.speed.engine.TestPhase
import me.aashishvanand.speed.engine.TestResult

private const val PENDING = "—"

/**
 * The shared card container. On TV every card uses Compose for TV `Surface`
 * with a visible focus border and subtle scale, so D-pad focus can scroll to
 * cards below the fold. A card holding its own button passes
 * `focusable = false`: the button is the stop, since D-pad focus never moves
 * from a card into a control inside it.
 */
@Composable
fun SpeedCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(24.dp),
    focusable: Boolean = true,
    content: @Composable () -> Unit
) {
    val isTv = LocalIsTv.current
    val container = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
    if (isTv) {
        if (focusable) {
            TvSurface(
                onClick = {},
                modifier = modifier.fillMaxWidth(),
                shape = TvClickableSurfaceDefaults.shape(shape = shape),
                colors = TvClickableSurfaceDefaults.colors(
                    containerColor = container,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    pressedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = TvMaterialTheme.colorScheme.onSurface,
                    focusedContentColor = TvMaterialTheme.colorScheme.onSurface
                ),
                border = TvClickableSurfaceDefaults.border(
                    focusedBorder = TvBorder(
                        border = BorderStroke(3.dp, TvMaterialTheme.colorScheme.primary),
                        shape = shape
                    )
                ),
                scale = TvClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                tonalElevation = 1.dp,
                content = { Box(Modifier.fillMaxWidth()) { BridgeTvContentColor(content) } }
            )
        } else {
            TvSurface(
                modifier = modifier.fillMaxWidth(),
                shape = shape,
                colors = TvSurfaceDefaults.colors(
                    containerColor = container,
                    contentColor = TvMaterialTheme.colorScheme.onSurface
                ),
                tonalElevation = 1.dp,
                content = { Box(Modifier.fillMaxWidth()) { BridgeTvContentColor(content) } }
            )
        }
        return
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = container,
        tonalElevation = 1.dp,
        content = content
    )
}

@Composable
private fun TitledCard(title: String, focusable: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    SpeedCard(focusable = focusable) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

/**
 * A label/value row that sits side by side when it fits and wraps when it
 * doesn't: long ISP names, narrow phones, 200% font scale. One TalkBack node
 * that reads the label with the value.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.Unspecified, valueWeight: FontWeight? = null) {
    FlowRow(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(end = 12.dp))
        Text(
            value.ifEmpty {
                stringResource(R.string.empty_value)
            },
            color = valueColor,
            fontWeight = valueWeight,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End
        )
    }
}

// region Hero

/** The big number with the live throughput graph behind it. */
@Composable
fun HeroCard(state: RunnerState, modifier: Modifier = Modifier) {
    val phase = state.phase
    val reduceMotion = LocalReduceMotion.current
    val samples = when (phase) {
        TestPhase.Download, TestPhase.Finished -> state.downloadSamples
        TestPhase.Upload -> state.uploadSamples
        else -> emptyList()
    }
    val value = heroValue(state)
    val unit = heroUnit(state)
    val label = when (phase) {
        TestPhase.Connecting, TestPhase.Latency -> stringResource(R.string.hero_ping)
        TestPhase.Download, TestPhase.Finished -> stringResource(R.string.hero_download)
        TestPhase.Upload -> stringResource(R.string.hero_upload)
        else -> " "
    }
    val a11yLabel = when (phase) {
        TestPhase.Connecting, TestPhase.Latency -> stringResource(R.string.hero_ping)
        TestPhase.Download -> stringResource(R.string.hero_download)
        TestPhase.Upload -> stringResource(R.string.hero_upload)
        TestPhase.Finished -> stringResource(R.string.hero_a11y_finished)
        else -> stringResource(R.string.hero_a11y_speed)
    }
    val a11yValue = if (value == PENDING) stringResource(R.string.pending) else "$value $unit"
    val icon = when (phase) {
        TestPhase.Connecting, TestPhase.Latency -> Icons.Outlined.Sensors
        TestPhase.Download -> Icons.Outlined.ArrowCircleDown
        TestPhase.Upload -> Icons.Outlined.ArrowCircleUp
        TestPhase.Finished -> Icons.Outlined.CheckCircle
        else -> Icons.Outlined.Speed
    }
    val isTv = LocalIsTv.current
    val valueSize = if (isTv) 96.sp else 72.sp
    SpeedCard(
        // One node: "Download, 412 Mbps", not five fragments.
        modifier = modifier.clearAndSetSemantics {
            contentDescription = a11yLabel
            stateDescription = a11yValue
        },
        shape = RoundedCornerShape(32.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ThroughputGraph(
                samples = samples,
                color = if (phase == TestPhase.Upload) UploadPurple else DownloadBlue,
                faded = phase == TestPhase.Finished,
                modifier = Modifier.matchParentSize()
            )
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                // Tighter on TV, where the bigger number already fills the card
                // and the screen is only 540 dp tall.
                modifier = Modifier.padding(vertical = if (isTv) 14.dp else 28.dp, horizontal = 16.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedContent(
                    targetState = value,
                    transitionSpec = {
                        if (reduceMotion) fadeIn(tween(0)) togetherWith fadeOut(tween(0)) else fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                    },
                    label = "hero"
                ) { text ->
                    // Shrinks rather than clips in a narrow column or at 200% font scale.
                    BasicText(
                        text,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = valueSize * 0.5f, maxFontSize = valueSize),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                    )
                }
                Text(unit, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    label.uppercase(currentLocale()),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (phase == TestPhase.Finished) {
                    Text(stringResource(R.string.hero_p90), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun heroValue(state: RunnerState): String = when (state.phase) {
    // Nothing measured yet reads as pending, not as a 0 ms ping.
    TestPhase.Connecting, TestPhase.Latency -> if (state.latencyMs > 0) SpeedFormat.number(state.latencyMs, 0) else PENDING

    TestPhase.Download -> if (state.downloadSamples.isEmpty()) PENDING else SpeedFormat.value(state.downloadMbps)

    TestPhase.Upload -> if (state.uploadSamples.isEmpty()) PENDING else SpeedFormat.value(state.uploadMbps)

    TestPhase.Finished -> SpeedFormat.value(state.result?.download?.p90Mbps ?: 0.0)

    else -> PENDING
}

@Composable
private fun heroUnit(state: RunnerState): String = when (state.phase) {
    TestPhase.Connecting, TestPhase.Latency -> stringResource(R.string.unit_ms)
    TestPhase.Download -> SpeedFormat.unit(state.downloadMbps)
    TestPhase.Upload -> SpeedFormat.unit(state.uploadMbps)
    TestPhase.Finished -> SpeedFormat.unit(state.result?.download?.p90Mbps ?: 0.0)
    else -> ""
}

// endregion

// region Stat chips

/** Upload / latency / jitter chips under the hero card. Stacked at large font scales. */
@Composable
fun StatChips(state: RunnerState, modifier: Modifier = Modifier) {
    val result = state.result
    val upload = when {
        result != null -> SpeedFormat.text(result.upload.p90Mbps)
        state.phase == TestPhase.Upload && state.uploadSamples.isNotEmpty() -> SpeedFormat.text(state.uploadMbps)
        else -> PENDING
    }
    // While transfers run, the live number is latency under load; once done,
    // the chip shows the idle median. Say which.
    val latencyLabel = stringResource(
        when (state.phase) {
            TestPhase.Download, TestPhase.Upload -> R.string.chip_loaded_latency
            TestPhase.Finished -> R.string.chip_idle_latency
            else -> R.string.chip_latency
        }
    )
    val latency = when {
        result != null -> SpeedFormat.milliseconds(result.idleLatency.medianMs)
        state.latencyMs > 0 -> SpeedFormat.milliseconds(state.latencyMs)
        else -> PENDING
    }
    // No jitter from a single latency sample: pending, not 0 ms.
    val jitter = result?.idleLatency?.jitterMs?.let { SpeedFormat.milliseconds(it, 1) } ?: PENDING

    val stacked = LocalDensity.current.fontScale >= 1.5f
    val chips: @Composable (Modifier) -> Unit = { m ->
        StatChip(
            Icons.Outlined.ArrowCircleUp,
            stringResource(R.string.chip_upload),
            upload,
            m,
            if (state.phase ==
                TestPhase.Finished
            ) {
                state.uploadSamples
            } else {
                emptyList()
            }
        )
        StatChip(Icons.Outlined.Timer, latencyLabel, latency, m)
        StatChip(Icons.Outlined.GraphicEq, stringResource(R.string.chip_jitter), jitter, m)
    }
    if (stacked) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { chips(Modifier.fillMaxWidth()) }
    } else {
        Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            chips(Modifier.weight(1f).fillMaxSize())
        }
    }
}

@Composable
private fun StatChip(icon: ImageVector, label: String, value: String, modifier: Modifier, samples: List<Double> = emptyList()) {
    val spoken = if (value == PENDING) stringResource(R.string.pending) else value
    SpeedCard(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = label
            stateDescription = spoken
        },
        shape = RoundedCornerShape(20.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (samples.isNotEmpty()) ThroughputGraph(samples, UploadPurple, Modifier.matchParentSize().alpha(0.45f), faded = true)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(vertical = 14.dp, horizontal = 6.dp)
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false
                )
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
}

// endregion

// region Failure

/** Stands in for the hero number when a run can't produce one, in the same card shape. */
@Composable
fun FailureCard(failure: TestFailure, modifier: Modifier = Modifier) {
    val icon = when (failure) {
        TestFailure.Offline -> Icons.Outlined.WifiOff
        TestFailure.DataNotAllowed -> Icons.Outlined.Block
        is TestFailure.Unreachable -> Icons.Outlined.WarningAmber
        TestFailure.Interrupted -> Icons.Outlined.PortableWifiOff
        is TestFailure.Rejected -> Icons.Outlined.PanTool
        is TestFailure.Unknown -> Icons.Outlined.ErrorOutline
    }
    SpeedCard(modifier.semantics(mergeDescendants = true) {}, shape = RoundedCornerShape(32.dp)) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(failure.title(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                failure.message(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

// endregion

// region Result cards

/** The detail cards shown once a run has finished. */
@Composable
fun ResultSections(result: TestResult, showMap: Boolean) {
    // No quality card when a metric the scoring needs went unmeasured: better
    // a missing card than a grade we can't stand behind.
    result.quality?.let { QualityCard(it) }
    ServerCard(result.meta, showMap)
    LatencyCard(result)
}

@Composable
fun QualityCard(quality: NetworkQuality) {
    TitledCard(stringResource(R.string.card_quality)) {
        GradeRow(stringResource(R.string.quality_streaming), quality.videoStreaming)
        HorizontalDivider()
        GradeRow(stringResource(R.string.quality_gaming), quality.onlineGaming)
        HorizontalDivider()
        GradeRow(stringResource(R.string.quality_chatting), quality.videoChatting)
    }
}

@Composable
private fun GradeRow(label: String, grade: QualityGrade) {
    InfoRow(
        label = label,
        value = grade.label(),
        valueColor = grade.textColor(isSystemInDarkTheme() || LocalIsTv.current, LocalHighContrast.current),
        valueWeight = FontWeight.SemiBold
    )
}

@Composable
fun ServerCard(meta: NetworkMeta, showMap: Boolean) {
    TitledCard(stringResource(R.string.card_server), focusable = meta.clientIP == null) {
        val lat = meta.latitude
        val lon = meta.longitude
        if (showMap && lat != null && lon != null) {
            val clientLat = meta.clientLatitude
            val clientLon = meta.clientLongitude
            if (LocalGoogleMapsAvailable.current) {
                ServerGoogleMap(
                    server = LatLng(lat, lon),
                    client = if (clientLat != null && clientLon != null) LatLng(clientLat, clientLon) else null,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                )
            } else {
                WorldMap(
                    latitude = lat,
                    longitude = lon,
                    dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f),
                    pinColor = CfOrange,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    clientLatitude = clientLat,
                    clientLongitude = clientLon
                )
            }
        }
        InfoRow(stringResource(R.string.server_server), dataCenterText(meta.city, meta.colo).orEmpty())
        clientAreaText(meta)?.let { area ->
            HorizontalDivider()
            InfoRow(stringResource(R.string.server_your_area), stringResource(R.string.server_your_area_value, area))
        }
        meta.country?.let { code ->
            HorizontalDivider()
            val name = Locale("", code).getDisplayCountry(currentLocale()).ifEmpty { code }
            InfoRow(stringResource(R.string.server_country), name)
        }
        if (meta.ispName != null || meta.asn != null) {
            HorizontalDivider()
            InfoRow(stringResource(R.string.server_network), networkText(meta))
        }
        meta.clientIP?.let { ip ->
            HorizontalDivider()
            IpRow(ip)
        }
    }
}

/**
 * The address is shown only on request: a TV in a shared room and screen
 * shares shouldn't put it on display.
 */
@Composable
private fun IpRow(ip: String) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(R.string.server_ip)
    val spoken = if (revealed) ip else stringResource(R.string.server_ip_hidden)
    val hint = stringResource(if (revealed) R.string.server_ip_hint_hide else R.string.server_ip_hint_show)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).clearAndSetSemantics { }
        )
        val a11yDescription = "$label, $spoken. $hint"
        if (LocalIsTv.current) {
            TvButton(
                onClick = { revealed = !revealed },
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
                ),
                scale = TvButtonDefaults.scale(focusedScale = 1.05f),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = a11yDescription }
            ) {
                BridgeTvContentColor { Text(if (revealed) ip else stringResource(R.string.server_ip_show)) }
            }
        } else {
            TextButton(
                onClick = { revealed = !revealed },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = a11yDescription }
            ) {
                Text(if (revealed) ip else stringResource(R.string.server_ip_show))
            }
        }
    }
}

private fun networkText(meta: NetworkMeta): String = when {
    meta.ispName != null && meta.asn != null -> "${meta.ispName} (AS${meta.asn})"
    meta.ispName != null -> meta.ispName!!
    meta.asn != null -> "AS${meta.asn}"
    else -> ""
}

/** "Palo Alto, California", or whichever half Cloudflare could estimate. */
private fun clientAreaText(meta: NetworkMeta): String? =
    listOfNotNull(meta.clientCity, meta.clientRegion.takeIf { it != meta.clientCity })
        .joinToString(", ")
        .ifEmpty { null }

/** "San Jose (SJC)", whichever half is known, or null for neither. */
internal fun dataCenterText(city: String?, colo: String?): String? = if (city != null && colo != null) "$city ($colo)" else city ?: colo

@Composable
fun LatencyCard(result: TestResult) {
    TitledCard(stringResource(R.string.card_latency)) {
        LatencyRow(stringResource(R.string.latency_unloaded), result.idleLatency)
        HorizontalDivider()
        LatencyRow(stringResource(R.string.latency_download), result.downloadLoadedLatency)
        HorizontalDivider()
        LatencyRow(stringResource(R.string.latency_upload), result.uploadLoadedLatency)
    }
}

@Composable
private fun LatencyRow(label: String, summary: LatencySummary?) {
    if (summary == null) {
        InfoRow(label, stringResource(R.string.not_measured), valueColor = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val avg = SpeedFormat.milliseconds(summary.avgMs, 1)
    val text = summary.jitterMs?.let { stringResource(R.string.latency_avg_jitter, avg, SpeedFormat.milliseconds(it, 1)) }
        ?: stringResource(R.string.latency_avg, avg)
    InfoRow(label, text)
}

// endregion

/** The first configured locale, read so recomposition follows a language change (API 23 has no `locales`). */
@Composable
private fun currentLocale(): Locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.ROOT
