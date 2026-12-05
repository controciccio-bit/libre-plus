package com.example.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BolusCalculator
import com.example.data.GlucoseUnit
import com.example.data.PredictedGlucosePoint
import com.example.ui.theme.LocalGlucoseColors
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@Composable
fun MealGlycemicCurveCard(
    points: List<PredictedGlucosePoint>,
    speedLabel: String,
    glucoseUnit: GlucoseUnit,
    usedDefaultBaseline: Boolean,
    modifier: Modifier = Modifier
) {
    if (points.size < 2) return

    val semantic = LocalGlucoseColors.current
    val sorted = remember(points) { points.sortedBy { it.minutesAfterMeal } }
    val startPoint = sorted.first()
    val peakPoint = remember(sorted) { sorted.maxBy { it.predictedGlucoseMgDl } }
    val deltaMgDl = (peakPoint.predictedGlucoseMgDl - startPoint.predictedGlucoseMgDl).coerceAtLeast(0)

    val normalizedSpeed = speedLabel.lowercase(Locale.ROOT)
    val (accentColor, badgeContainer) = when {
        "rapido" in normalizedSpeed -> semantic.high to semantic.highContainer
        "lento" in normalizedSpeed -> semantic.info to MaterialTheme.colorScheme.secondaryContainer
        else -> semantic.inRange to semantic.inRangeContainer
    }

    val minValMgDl = remember(sorted) {
        min(70, sorted.minOf { it.predictedGlucoseMgDl } - 10)
    }
    val maxValMgDl = remember(sorted) {
        max(190, sorted.maxOf { it.predictedGlucoseMgDl } + 20)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("meal_glycemic_curve_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ShowChart,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Andamento Glicemico Stimato",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeContainer
                ) {
                    Text(
                        text = "Assorbimento $speedLabel",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            val peakTimeText = formatMinutesOffset(peakPoint.minutesAfterMeal)
            val deltaText = when (glucoseUnit) {
                GlucoseUnit.MG_DL -> "+$deltaMgDl mg/dL"
                GlucoseUnit.MMOL_L -> String.format(
                    Locale.US,
                    "+%.1f mmol/L",
                    deltaMgDl / 18.0182
                )
            }
            Text(
                text = "Picco stimato ~${BolusCalculator.formatGlucose(peakPoint.predictedGlucoseMgDl, glucoseUnit)} ($deltaText) verso $peakTimeText",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .height(120.dp)
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = formatAxisValue(maxValMgDl, glucoseUnit),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatAxisValue(140, glucoseUnit),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatAxisValue(minValMgDl, glucoseUnit),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val targetBandColor = semantic.inRange.copy(alpha = 0.10f)
                val gridLineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                val pointInnerColor = MaterialTheme.colorScheme.surface

                Box(modifier = Modifier.weight(1f).height(120.dp)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val width = size.width
                        val height = size.height
                        val padV = 8.dp.toPx()
                        val padH = 6.dp.toPx()
                        val plotW = (width - padH * 2).coerceAtLeast(1f)
                        val plotH = (height - padV * 2).coerceAtLeast(1f)

                        val minMinute = sorted.first().minutesAfterMeal.toFloat()
                        val maxMinute = sorted.last().minutesAfterMeal.coerceAtLeast(180).toFloat()
                        val minuteSpan = (maxMinute - minMinute).coerceAtLeast(1f)
                        val valueSpan = (maxValMgDl - minValMgDl).coerceAtLeast(20).toFloat()

                        fun xFor(minOffset: Int): Float =
                            padH + ((minOffset - minMinute) / minuteSpan) * plotW

                        fun yFor(mgDl: Int): Float =
                            padV + plotH - ((mgDl - minValMgDl) / valueSpan) * plotH

                        // Safe range band (70..180 mg/dL)
                        val bandTop = yFor(180).coerceIn(padV, padV + plotH)
                        val bandBottom = yFor(70).coerceIn(padV, padV + plotH)
                        if (bandBottom > bandTop) {
                            drawRect(
                                color = targetBandColor,
                                topLeft = Offset(padH, bandTop),
                                size = Size(plotW, bandBottom - bandTop)
                            )
                        }

                        // Dashed horizontal reference lines at 180 and 70
                        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                        listOf(180, 70).forEach { level ->
                            val y = yFor(level)
                            if (y in padV..(padV + plotH)) {
                                drawLine(
                                    color = gridLineColor,
                                    start = Offset(padH, y),
                                    end = Offset(padH + plotW, y),
                                    strokeWidth = 1.dp.toPx(),
                                    pathEffect = dashEffect
                                )
                            }
                        }

                        val offsets = sorted.map {
                            Offset(xFor(it.minutesAfterMeal), yFor(it.predictedGlucoseMgDl))
                        }

                        val linePath = Path().apply {
                            moveTo(offsets.first().x, offsets.first().y)
                            for (i in 0 until offsets.lastIndex) {
                                val p0 = offsets[i]
                                val p1 = offsets[i + 1]
                                val ctrlX = (p0.x + p1.x) / 2f
                                cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
                            }
                        }

                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(offsets.last().x, padV + plotH)
                            lineTo(offsets.first().x, padV + plotH)
                            close()
                        }

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.34f),
                                    Color.Transparent
                                ),
                                startY = padV,
                                endY = padV + plotH
                            )
                        )

                        drawPath(
                            path = linePath,
                            color = accentColor,
                            style = Stroke(
                                width = 3.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )

                        // Highlight start, peak, and end points
                        val peakOffset = Offset(
                            xFor(peakPoint.minutesAfterMeal),
                            yFor(peakPoint.predictedGlucoseMgDl)
                        )
                        drawCircle(
                            color = accentColor,
                            radius = 5.dp.toPx(),
                            center = peakOffset
                        )
                        drawCircle(
                            color = pointInnerColor,
                            radius = 2.2.dp.toPx(),
                            center = peakOffset
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 34.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("Ora", "+1h", "+2h", "+3h").forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            val baselineHint = if (usedDefaultBaseline) {
                "Partenza orientativa dal target (inserisci la glicemia attuale per adattarla). Stima senza effetto del bolo."
            } else {
                "Proiezione educativa su indice glicemico, fibre e grassi del piatto (senza effetto del bolo)."
            }
            Text(
                text = baselineHint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatMinutesOffset(minutes: Int): String = when {
    minutes <= 0 -> "inizio pasto"
    minutes < 60 -> "+$minutes min"
    minutes % 60 == 0 -> "+${minutes / 60}h"
    else -> "+${minutes / 60}h ${minutes % 60}m"
}

private fun formatAxisValue(mgDl: Int, unit: GlucoseUnit): String = when (unit) {
    GlucoseUnit.MG_DL -> mgDl.toString()
    GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f", BolusCalculator.mgDlToMmol(mgDl))
}
