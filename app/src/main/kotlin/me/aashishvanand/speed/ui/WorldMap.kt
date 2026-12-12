package me.aashishvanand.speed.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.clearAndSetSemantics

/**
 * A dotted world map with a pin on the serving data center and, when known, a
 * smaller dot on the user's approximate city, joined by a dashed line. Bundled data (see
 * scripts/generate-world-map.py), so it fetches nothing: measurement traffic
 * goes only to speed.cloudflare.com, as the privacy policy says. Hidden from
 * TalkBack, since the rows beside it say the same in words.
 */
@Composable
fun WorldMap(
    latitude: Double,
    longitude: Double,
    dotColor: Color,
    pinColor: Color,
    modifier: Modifier = Modifier,
    clientLatitude: Double? = null,
    clientLongitude: Double? = null,
    clientColor: Color = DownloadBlue
) {
    val land = remember { parseLand() }
    val rows = WorldMapData.rows.size
    val cols = WorldMapData.COLUMNS
    val reduceMotion = LocalReduceMotion.current
    val pulse = if (reduceMotion) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "pin")
        transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Restart), label = "pulse")
    }
    Box(modifier.aspectRatio(cols.toFloat() / rows).clearAndSetSemantics {}) {
        // This layer never reads the animation state, so the thousands of
        // static land dots are not redrawn for every pin-animation frame.
        Canvas(Modifier.matchParentSize()) {
            val cell = size.width / cols
            val radius = cell * 0.32f
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    if (land[r * cols + c]) drawCircle(dotColor, radius, Offset((c + 0.5f) * cell, (r + 0.5f) * cell))
                }
            }
            val center = project(latitude, longitude)
            if (clientLatitude != null && clientLongitude != null) {
                val client = project(clientLatitude, clientLongitude)
                // Same metro area: the pin alone says it; a dot under it would only blur.
                if ((client - center).getDistance() > cell * 2.5f) {
                    drawLine(
                        clientColor.copy(alpha = 0.8f),
                        client,
                        center,
                        strokeWidth = cell * 0.35f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(cell * 0.9f, cell * 0.7f))
                    )
                    drawCircle(Color.White, cell * 0.95f, client)
                    drawCircle(clientColor, cell * 0.65f, client)
                }
            }
        }
        Canvas(Modifier.matchParentSize()) {
            // Reading the state in the draw scope redraws only this three-circle
            // overlay rather than recomposing the map or repainting the land.
            val progress = pulse?.value ?: 0.5f
            val cell = size.width / cols
            val center = project(latitude, longitude)
            drawCircle(pinColor.copy(alpha = 0.35f * (1 - progress)), cell * (1.5f + 3f * progress), center)
            drawCircle(Color.White, cell * 1.25f, center)
            drawCircle(pinColor, cell * 0.95f, center)
        }
    }
}

private fun DrawScope.project(latitude: Double, longitude: Double) = Offset(
    ((longitude + 180) / 360 * size.width).toFloat(),
    ((WorldMapData.NORTH - latitude) / (WorldMapData.NORTH - WorldMapData.SOUTH) * size.height).toFloat().coerceIn(0f, size.height)
)

private fun parseLand(): BooleanArray {
    val cols = WorldMapData.COLUMNS
    val rows = WorldMapData.rows
    val out = BooleanArray(rows.size * cols)
    rows.forEachIndexed { r, hex ->
        hex.forEachIndexed { i, ch ->
            val nibble = ch.digitToInt(16)
            for (b in 0 until 4) {
                if (nibble and (8 shr b) != 0) out[r * cols + i * 4 + b] = true
            }
        }
    }
    return out
}
