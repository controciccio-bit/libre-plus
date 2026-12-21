package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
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
    comparisonExtendedPoints: List<PredictedGlucosePoint>? = null,
    comparisonSinglePoints: List<PredictedGlucosePoint>? = null,
    modifier: Modifier = Modifier
) {
    val isComparisonMode = comparisonExtendedPoints != null &&
        comparisonExtendedPoints.size >= 2 &&
        comparisonSinglePoints != null &&
        comparisonSinglePoints.size >= 2

    val primarySeries = remember(points, comparisonExtendedPoints, isComparisonMode) {
        if (isComparisonMode) comparisonExtendedPoints!!.sortedBy { it.minutesAfterMeal }
        else points.sortedBy { it.minutesAfterMeal }
    }
    if (primarySeries.size < 2) return

    val singleSeries = remember(comparisonSinglePoints, isComparisonMode) {
        if (isComparisonMode) comparisonSinglePoints!!.sortedBy { it.minutesAfterMeal }
        else null
    }

    val semantic = LocalGlucoseColors.current
    val startPoint = primarySeries.first()
    val peakPoint = remember(primarySeries) { primarySeries.maxBy { it.predictedGlucoseMgDl } }
    val deltaMgDl = peakPoint.predictedGlucoseMgDl - startPoint.predictedGlucoseMgDl

    val normalizedSpeed = speedLabel.lowercase(Locale.ROOT)
    val (accentColor, badgeContainer) = when {
        "rapido" in normalizedSpeed -> semantic.high to semantic.highContainer
        "lento" in normalizedSpeed -> semantic.info to MaterialTheme.colorScheme.secondaryContainer
        else -> semantic.inRange to semantic.inRangeContainer
    }
    val extendedColor = MaterialTheme.colorScheme.primary
    val singleBolusColor = semantic.high

    val allValues = remember(primarySeries, singleSeries) {
        buildList {
            primarySeries.forEach { add(it.predictedGlucoseMgDl) }
            singleSeries?.forEach { add(it.predictedGlucoseMgDl) }
        }
    }
    val minValMgDl = remember(allValues) { min(65, (allValues.minOrNull() ?: 70) - 10) }
    val maxValMgDl = remember(allValues) { max(190, (allValues.maxOrNull() ?: 180) + 20) }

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
                        tint = if (isComparisonMode) extendedColor else accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isComparisonMode) "Confronto Curva (3 ore)" else "Andamento Glicemico Stimato",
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

            if (isComparisonMode && singleSeries != null) {
                val extPeak = primarySeries.maxBy { it.predictedGlucoseMgDl }
                val sngMin = singleSeries.minBy { it.predictedGlucoseMgDl }
                Text(
                    text = "Prolungato picco ~${BolusCalculator.formatGlucose(extPeak.predictedGlucoseMgDl, glucoseUnit)} • Bolo unico min ~${BolusCalculator.formatGlucose(sngMin.predictedGlucoseMgDl, glucoseUnit)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot(color = extendedColor, label = "Bolo prolungato")
                    LegendDot(color = singleBolusColor, label = "Bolo unico (tratteggiato)")
                }
            } else {
                val peakTimeText = formatMinutesOffset(peakPoint.minutesAfterMeal)
                val deltaSign = if (deltaMgDl >= 0) "+" else ""
                val deltaText = when (glucoseUnit) {
                    GlucoseUnit.MG_DL -> "$deltaSign$deltaMgDl mg/dL"
                    GlucoseUnit.MMOL_L -> String.format(
                        Locale.US,
                        "$deltaSign%.1f mmol/L",
                        deltaMgDl / 18.0182
                    )
                }
                Text(
                    text = "Picco stimato ~${BolusCalculator.formatGlucose(peakPoint.predictedGlucoseMgDl, glucoseUnit)} ($deltaText) verso $peakTimeText",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(136.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .height(124.dp)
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
                val mainColor = if (isComparisonMode) extendedColor else accentColor

                Box(modifier = Modifier.weight(1f).height(124.dp)) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val width = size.width
                        val height = size.height
                        val padV = 8.dp.toPx()
                        val padH = 6.dp.toPx()
                        val plotW = (width - padH * 2).coerceAtLeast(1f)
                        val plotH = (height - padV * 2).coerceAtLeast(1f)

                        val minMinute = primarySeries.first().minutesAfterMeal.toFloat()
                        val maxMinute = primarySeries.last().minutesAfterMeal.coerceAtLeast(180).toFloat()
                        val minuteSpan = (maxMinute - minMinute).coerceAtLeast(1f)
                        val valueSpan = (maxValMgDl - minValMgDl).coerceAtLeast(20).toFloat()

                        fun xFor(minOffset: Int): Float =
                            padH + ((minOffset - minMinute) / minuteSpan) * plotW

                        fun yFor(mgDl: Int): Float =
                            padV + plotH - ((mgDl - minValMgDl) / valueSpan) * plotH

                        val bandTop = yFor(180).coerceIn(padV, padV + plotH)
                        val bandBottom = yFor(70).coerceIn(padV, padV + plotH)
                        if (bandBottom > bandTop) {
                            drawRect(
                                color = targetBandColor,
                                topLeft = Offset(padH, bandTop),
                                size = Size(plotW, bandBottom - bandTop)
                            )
                        }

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

                        // Optional single-bolus dashed comparison line
                        if (singleSeries != null) {
                            val singleOffsets = singleSeries.map {
                                Offset(xFor(it.minutesAfterMeal), yFor(it.predictedGlucoseMgDl))
                            }
                            val singlePath = buildSmoothPath(singleOffsets)
                            drawPath(
                                path = singlePath,
                                color = singleBolusColor,
                                style = Stroke(
                                    width = 2.4.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round,
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                )
                            )
                        }

                        val offsets = primarySeries.map {
                            Offset(xFor(it.minutesAfterMeal), yFor(it.predictedGlucoseMgDl))
                        }
                        val linePath = buildSmoothPath(offsets)

                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(offsets.last().x, padV + plotH)
                            lineTo(offsets.first().x, padV + plotH)
                            close()
                        }

                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(mainColor.copy(alpha = 0.28f), Color.Transparent),
                                startY = padV,
                                endY = padV + plotH
                            )
                        )

                        drawPath(
                            path = linePath,
                            color = mainColor,
                            style = Stroke(
                                width = 3.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )

                        val peakOffset = Offset(
                            xFor(peakPoint.minutesAfterMeal),
                            yFor(peakPoint.predictedGlucoseMgDl)
                        )
                        drawCircle(color = mainColor, radius = 5.dp.toPx(), center = peakOffset)
                        drawCircle(color = pointInnerColor, radius = 2.2.dp.toPx(), center = peakOffset)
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

            val baselineHint = when {
                isComparisonMode -> "Confronto orientativo a 3 ore tra bolo unico e bolo prolungato (inclusa la modalità attiva)."
                usedDefaultBaseline -> "Partenza orientativa dal target (inserisci la glicemia attuale per adattarla). Stima senza effetto del bolo."
                else -> "Proiezione educativa su indice glicemico, fibre e grassi del piatto (senza effetto del bolo)."
            }
            Text(
                text = baselineHint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color = color, shape = CircleShape)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun buildSmoothPath(offsets: List<Offset>): Path = Path().apply {
    moveTo(offsets.first().x, offsets.first().y)
    for (i in 0 until offsets.lastIndex) {
        val p0 = offsets[i]
        val p1 = offsets[i + 1]
        val ctrlX = (p0.x + p1.x) / 2f
        cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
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
