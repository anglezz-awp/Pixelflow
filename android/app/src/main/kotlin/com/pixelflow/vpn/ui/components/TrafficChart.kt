package com.pixelflow.vpn.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelflow.vpn.model.TrafficPoint
import java.util.Locale

fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec < 1024L) return "$bytesPerSec B/s"
    val kb = bytesPerSec / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB/s", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.2f MB/s", mb)
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.2f MB", mb)
    val gb = mb / 1024.0
    return String.format(Locale.US, "%.2f GB", gb)
}

@Composable
fun TrafficChart(
    history: List<TrafficPoint>,
    modifier: Modifier = Modifier,
) {
    val pts = if (history.size >= 2) history else listOf(TrafficPoint(0, 0), TrafficPoint(0, 0))
    val maxVal = maxOf(1024L, pts.maxOf { maxOf(it.up, it.down) })

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val containerColor = MaterialTheme.colorScheme.surfaceContainerLow

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(128.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 10f), 0f)

            drawLine(
                color = gridColor,
                start = Offset(0f, h * 0.16f),
                end = Offset(w, h * 0.16f),
                strokeWidth = 2f,
                pathEffect = dashEffect,
            )
            drawLine(
                color = gridColor,
                start = Offset(0f, h * 0.52f),
                end = Offset(w, h * 0.52f),
                strokeWidth = 2f,
                pathEffect = dashEffect,
            )

            fun pointY(v: Long): Float {
                val ratio = v.toFloat() / maxVal.toFloat()
                return h - 14f - ratio * (h - 28f)
            }

            val downPath = Path()
            val downArea = Path()
            val upPath = Path()

            pts.forEachIndexed { idx, p ->
                val x = (idx.toFloat() / (pts.size - 1).coerceAtLeast(1)) * w
                val yDown = pointY(p.down)
                val yUp = pointY(p.up)
                if (idx == 0) {
                    downPath.moveTo(x, yDown)
                    downArea.moveTo(x, yDown)
                    upPath.moveTo(x, yUp)
                } else {
                    downPath.lineTo(x, yDown)
                    downArea.lineTo(x, yDown)
                    upPath.lineTo(x, yUp)
                }
            }
            downArea.lineTo(w, h)
            downArea.lineTo(0f, h)
            downArea.close()

            drawPath(
                path = downArea,
                brush = Brush.verticalGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.30f), primaryColor.copy(alpha = 0.02f))
                ),
            )
            drawPath(
                path = downPath,
                color = primaryColor,
                style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawPath(
                path = upPath,
                color = tertiaryColor,
                style = Stroke(
                    width = 4f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                ),
            )
        }

        Text(
            text = formatSpeed(maxVal),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 10.dp, top = 6.dp),
        )
        Text(
            text = formatSpeed(maxVal / 2),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 10.dp),
        )
    }
}
