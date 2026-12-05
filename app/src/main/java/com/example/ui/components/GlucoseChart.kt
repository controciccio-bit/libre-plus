package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.GlucoseFormatter
import com.example.data.GlucoseReadingEntity
import com.example.data.UserSettings
import com.example.ui.theme.LocalGlucoseColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun GlucoseTrendChart(
    readings: List<GlucoseReadingEntity>,
    settings: UserSettings,
    rangeHours: Int,
    modifier: Modifier = Modifier
) {
    val semanticColors = LocalGlucoseColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val outlineColor = MaterialTheme.colorScheme.outline
    val surfaceColor = MaterialTheme.colorScheme.surface

    val now = remember(readings) { System.currentTimeMillis() }
    val cutoff = now - rangeHours * 3_600_000L
    val chartReadings = remember(readings, rangeHours) {
        readings.filter { it.timestampMillis >= cutoff }
            .sortedBy { it.timestampMillis }
    }

    var selectedPoint by remember(chartReadings) { mutableStateOf<GlucoseReadingEntity?>(null) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    if (chartReadings.isEmpty()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .height(190.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Outlined.ShowChart,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Nessuna lettura nelle ultime $rangeHours ore",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Attiva l'ascolto di LibreLink 2 o invia un test locale per visualizzare la curva.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        selectedPoint?.let { point ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${GlucoseFormatter.formatWithUnit(point.valueMgDl, settings.unit)} ${point.trendArrow.symbol}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${timeFormat.format(Date(point.timestampMillis))} • ${point.source.shortLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        val minY = 40f
        val maxY = maxOf(
            300f,
            (chartReadings.maxOfOrNull { it.valueMgDl } ?: 240).toFloat() + 25f
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(185.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(chartReadings) {
                        detectTapGestures { offset ->
                            if (chartReadings.size == 1) {
                                selectedPoint = chartReadings.first()
                                return@detectTapGestures
                            }
                            val startTs = chartReadings.first().timestampMillis
                            val endTs = maxOf(startTs + 60_000L, chartReadings.last().timestampMillis)
                            val tapFraction = (offset.x / size.width).coerceIn(0f, 1f)
                            val targetTs = startTs + ((endTs - startTs) * tapFraction).toLong()
                            selectedPoint = chartReadings.minByOrNull {
                                abs(it.timestampMillis - targetTs)
                            }
                        }
                    }
            ) {
                val width = size.width
                val height = size.height
                val topPad = 14f
                val bottomPad = 14f
                val usableHeight = height - topPad - bottomPad

                fun yForValue(mgDl: Float): Float {
                    val norm = ((mgDl - minY) / (maxY - minY)).coerceIn(0f, 1f)
                    return topPad + usableHeight * (1f - norm)
                }

                val lowY = yForValue(settings.lowThresholdMgDl.toFloat())
                val highY = yForValue(settings.highThresholdMgDl.toFloat())

                // Fascia verde traslucida del target glicemico
                drawRect(
                    color = semanticColors.inRange.copy(alpha = 0.11f),
                    topLeft = Offset(0f, highY),
                    size = Size(width, (lowY - highY).coerceAtLeast(2f))
                )

                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                drawLine(
                    color = semanticColors.high.copy(alpha = 0.55f),
                    start = Offset(0f, highY),
                    end = Offset(width, highY),
                    strokeWidth = 2f,
                    pathEffect = dashEffect
                )
                drawLine(
                    color = semanticColors.low.copy(alpha = 0.55f),
                    start = Offset(0f, lowY),
                    end = Offset(width, lowY),
                    strokeWidth = 2f,
                    pathEffect = dashEffect
                )

                val startTs = chartReadings.first().timestampMillis
                val endTs = maxOf(startTs + 60_000L, chartReadings.last().timestampMillis)

                val points = chartReadings.mapIndexed { index, item ->
                    val x = if (chartReadings.size == 1) {
                        width * 0.5f
                    } else {
                        val frac = (item.timestampMillis - startTs).toFloat() / (endTs - startTs).toFloat()
                        16f + frac * (width - 32f)
                    }
                    val y = yForValue(item.valueMgDl.toFloat())
                    Triple(Offset(x, y), item, index)
                }

                if (points.size >= 2) {
                    val linePath = Path().apply {
                        moveTo(points.first().first.x, points.first().first.y)
                        for (i in 1 until points.size) {
                            val prev = points[i - 1].first
                            val curr = points[i].first
                            val midX = (prev.x + curr.x) / 2f
                            cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                        }
                    }

                    val fillPath = Path().apply {
                        addPath(linePath)
                        lineTo(points.last().first.x, height)
                        lineTo(points.first().first.x, height)
                        close()
                    }

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                primaryColor.copy(alpha = 0.24f),
                                primaryColor.copy(alpha = 0.0f)
                            )
                        )
                    )

                    drawPath(
                        path = linePath,
                        color = primaryColor,
                        style = Stroke(
                            width = 5f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                }

                points.forEach { (pt, reading, _) ->
                    val dotColor = when {
                        reading.valueMgDl < settings.lowThresholdMgDl -> semanticColors.low
                        reading.valueMgDl > settings.highThresholdMgDl -> semanticColors.high
                        else -> semanticColors.inRange
                    }
                    val isSelected = selectedPoint?.id == reading.id
                    if (isSelected) {
                        drawLine(
                            color = outlineColor,
                            start = Offset(pt.x, 0f),
                            end = Offset(pt.x, height),
                            strokeWidth = 2f
                        )
                    }
                    drawCircle(
                        color = surfaceColor,
                        radius = if (isSelected) 12f else 8f,
                        center = pt
                    )
                    drawCircle(
                        color = dotColor,
                        radius = if (isSelected) 8.5f else 5.5f,
                        center = pt
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = timeFormat.format(Date(chartReadings.first().timestampMillis)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Target: ${GlucoseFormatter.formatValue(settings.lowThresholdMgDl, settings.unit)}–${GlucoseFormatter.formatValue(settings.highThresholdMgDl, settings.unit)} ${settings.unit.unitLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = semanticColors.inRange
            )
            Text(
                text = timeFormat.format(Date(chartReadings.last().timestampMillis)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
