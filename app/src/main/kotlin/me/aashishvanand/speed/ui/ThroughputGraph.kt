package me.aashishvanand.speed.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * Live area-and-line sparkline of instantaneous Mbps samples, drawn behind a
 * card's number. Immediate-mode Canvas: one path fill and stroke per frame,
 * at most 40 points, no blur, so it stays cheap on low-end TV boxes.
 * Decorative; the number in front says the same in words.
 */
@Composable
fun ThroughputGraph(samples: List<Double>, color: Color, modifier: Modifier = Modifier, faded: Boolean = false) {
    Canvas(modifier.clearAndSetSemantics {}) {
        if (samples.size < 2) return@Canvas
        val maxValue = maxOf(samples.max(), 1.0) * 1.25
        val stepX = size.width / (samples.size - 1)
        val points = samples.mapIndexed { i, v -> Offset(i * stepX, (size.height * (1 - v / maxValue)).toFloat()) }

        // Quadratic curves through the midpoints: a light stand-in for Catmull-Rom.
        val line = Path().apply {
            moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size) {
                val mid = Offset((points[i - 1].x + points[i].x) / 2, (points[i - 1].y + points[i].y) / 2)
                quadraticTo(points[i - 1].x, points[i - 1].y, mid.x, mid.y)
            }
            lineTo(points.last().x, points.last().y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(points.last().x, size.height)
            lineTo(points[0].x, size.height)
            close()
        }
        val alpha = if (faded) 0.5f else 1f
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f * alpha), color.copy(alpha = 0.02f))))
        drawPath(line, color.copy(alpha = 0.75f * alpha), style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}
