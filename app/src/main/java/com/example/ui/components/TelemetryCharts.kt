package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.RoutePoint
import com.example.data.model.SplitKm
import com.example.ui.theme.BlazeOrange
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SummitTeal
import com.example.util.formatElevation
import com.example.util.formatPace
import kotlin.math.max
import kotlin.math.min

@Composable
fun ElevationProfileChart(
    points: List<RoutePoint>,
    accentColor: Color = SummitTeal,
    modifier: Modifier = Modifier
) {
    val altitudes = points.map { it.alt }
    if (altitudes.size < 2) return

    val minAlt = altitudes.minOrNull() ?: 0.0
    val maxAlt = altitudes.maxOrNull() ?: 0.0
    val range = max(maxAlt - minAlt, 5.0)
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ELEVATION PROFILE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${formatElevation(minAlt)} – ${formatElevation(maxAlt)}",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
        ) {
            val w = size.width
            val h = size.height
            val padTop = 8f
            val padBottom = 8f
            val chartH = (h - padTop - padBottom).coerceAtLeast(1f)

            // Horizontal dashed reference lines
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
            for (i in 0..2) {
                val y = padTop + chartH * (i / 2f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.5f,
                    pathEffect = dashEffect
                )
            }

            val linePath = Path()
            val fillPath = Path()
            altitudes.forEachIndexed { idx, alt ->
                val x = (idx.toFloat() / (altitudes.size - 1).toFloat()) * w
                val norm = ((alt - minAlt) / range).toFloat().coerceIn(0f, 1f)
                val y = padTop + chartH * (1f - norm)
                if (idx == 0) {
                    linePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    linePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                if (idx == altitudes.lastIndex) {
                    fillPath.lineTo(x, h)
                    fillPath.close()
                }
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.35f),
                        accentColor.copy(alpha = 0.02f)
                    )
                )
            )
            drawPath(
                path = linePath,
                color = accentColor,
                style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
fun SplitsPaceChart(
    splits: List<SplitKm>,
    accentColor: Color = BlazeOrange,
    modifier: Modifier = Modifier
) {
    if (splits.isEmpty()) return
    val fastest = splits.minOf { it.paceSecPerKm.coerceAtLeast(1L) }.toFloat()
    val slowest = splits.maxOf { it.paceSecPerKm.coerceAtLeast(1L) }.toFloat()
    val trackColor = MaterialTheme.colorScheme.surfaceVariant

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "KILOMETER SPLITS",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(10.dp))
        splits.take(15).forEach { split ->
            // Faster pace (lower sec/km) gets a fuller bar for intuitive speed read
            val pace = split.paceSecPerKm.coerceAtLeast(1L).toFloat()
            val ratio = if (slowest <= fastest) {
                0.85f
            } else {
                val normalized = 1f - ((pace - fastest) / (slowest - fastest))
                0.42f + (normalized * 0.58f)
            }.coerceIn(0.35f, 1f)
            val isFastest = split.paceSecPerKm == fastest.toLong()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "KM ${split.kmIndex}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(0.18f)
                )
                Canvas(
                    modifier = Modifier
                        .weight(0.54f)
                        .height(14.dp)
                ) {
                    drawRoundRect(
                        color = trackColor,
                        cornerRadius = CornerRadius(8f, 8f),
                        size = size
                    )
                    drawRoundRect(
                        color = if (isFastest) SummitTeal else accentColor,
                        cornerRadius = CornerRadius(8f, 8f),
                        size = Size(width = size.width * ratio, height = size.height)
                    )
                }
                Text(
                    text = formatPace(split.paceSecPerKm.toDouble()),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = MonoFontFamily,
                        fontWeight = if (isFastest) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (isFastest) SummitTeal else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(0.28f)
                )
            }
        }
    }
}

data class DailyVolumeBar(
    val dayLabel: String,
    val distanceKm: Double,
    val isToday: Boolean
)

@Composable
fun WeeklyDistanceBarChart(
    days: List<DailyVolumeBar>,
    accentColor: Color = BlazeOrange,
    modifier: Modifier = Modifier
) {
    if (days.isEmpty()) return
    val maxKm = max(days.maxOfOrNull { it.distanceKm } ?: 5.0, 5.0)
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val todayHighlight = SummitTeal

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
        ) {
            val count = days.size
            val slotWidth = size.width / count
            val barWidth = min(slotWidth * 0.46f, 44f)
            val maxBarH = size.height - 8f

            days.forEachIndexed { idx, day ->
                val left = idx * slotWidth + (slotWidth - barWidth) / 2f
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(left, 4f),
                    size = Size(barWidth, maxBarH),
                    cornerRadius = CornerRadius(12f, 12f)
                )
                val fraction = (day.distanceKm / maxKm).toFloat().coerceIn(0f, 1f)
                if (fraction > 0.01f) {
                    val barH = max(maxBarH * fraction, 12f)
                    val top = 4f + (maxBarH - barH)
                    drawRoundRect(
                        color = if (day.isToday) todayHighlight else accentColor,
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barH),
                        cornerRadius = CornerRadius(12f, 12f)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceAround
        ) {
            days.forEach { day ->
                Text(
                    text = day.dayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (day.isToday) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
