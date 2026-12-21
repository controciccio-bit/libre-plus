package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BolusCalculator
import com.example.data.DetectedPattern
import com.example.data.GlucoseUnit
import com.example.data.ImportedSensorEvent
import com.example.data.MealLogEntity
import com.example.data.PatternAnalyzer
import com.example.data.PeriodSensorStatistics
import com.example.data.SensorReading
import com.example.data.SensorStatisticsEngine
import com.example.data.TherapySettings
import com.example.data.TimeOfDayGlucoseBucket
import java.util.Locale

@Composable
fun StatisticsAndPatternsContent(
    sensorReadings: List<SensorReading>,
    importedEvents: List<ImportedSensorEvent>,
    mealLogs: List<MealLogEntity>,
    settings: TherapySettings,
    modifier: Modifier = Modifier
) {
    var selectedPeriodDays by rememberSaveable { mutableIntStateOf(14) }
    val stats = remember(sensorReadings, importedEvents, selectedPeriodDays) {
        SensorStatisticsEngine.compute(
            readings = sensorReadings,
            importedEvents = importedEvents,
            periodDays = selectedPeriodDays
        )
    }
    val patterns = remember(sensorReadings, importedEvents, mealLogs, settings, selectedPeriodDays) {
        PatternAnalyzer.analyze(
            sensorReadings = sensorReadings,
            importedEvents = importedEvents,
            mealLogs = mealLogs,
            settings = settings,
            periodDays = selectedPeriodDays
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PeriodStatisticsCard(
            stats = stats,
            selectedPeriodDays = selectedPeriodDays,
            glucoseUnit = settings.glucoseUnit,
            onSelectPeriod = { selectedPeriodDays = it }
        )

        DataQualityWarningsCard(stats = stats)

        RecurringPatternsCard(
            periodDays = selectedPeriodDays,
            patterns = patterns
        )
    }
}

@Composable
private fun PeriodStatisticsCard(
    stats: PeriodSensorStatistics,
    selectedPeriodDays: Int,
    glucoseUnit: GlucoseUnit,
    onSelectPeriod: (Int) -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sensor_statistics_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Analytics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Statistiche sensore",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(14, 90).forEach { days ->
                        FilterChip(
                            selected = selectedPeriodDays == days,
                            onClick = { onSelectPeriod(days) },
                            label = { Text("${days}g") },
                            modifier = Modifier.testTag("stats_period_${days}d")
                        )
                    }
                }
            }

            if (!stats.isSufficient) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stats_insufficient_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Dati insufficienti (${selectedPeriodDays} giorni)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = stats.insufficiencyReason
                                    ?: "Servono più letture nel periodo per calcolare statistiche affidabili.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
                return@Column
            }

            // Stacked TIR Bar
            Text(
                text = "Tempo negli intervalli (${stats.readingsCount} letture • ${stats.activeDays} gg • copertura ${stats.coveragePercent}%)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp)
                    .clip(RoundedCornerShape(9.dp))
            ) {
                val segments = listOf(
                    stats.below54Percent to Color(0xFFB71C1C),
                    stats.low54to69Percent to Color(0xFFE53935),
                    stats.tir70to180Percent to Color(0xFF2E7D32),
                    stats.high181to250Percent to Color(0xFFFB8C00),
                    stats.above250Percent to Color(0xFFE65100)
                )
                segments.forEach { (pct, color) ->
                    if (pct > 0) {
                        Box(
                            modifier = Modifier
                                .weight(pct.toFloat())
                                .fillMaxHeight()
                                .background(color)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatCell(
                    label = "Target 70–180",
                    value = "${stats.tir70to180Percent}%",
                    modifier = Modifier.weight(1f)
                )
                StatCell(
                    label = "Sotto 70 (<54)",
                    value = "${stats.below70Percent}% (${stats.below54Percent}%)",
                    modifier = Modifier.weight(1f)
                )
                StatCell(
                    label = "Sopra 180 (>250)",
                    value = "${stats.above180Percent}% (${stats.above250Percent}%)",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatCell(
                    label = "Media",
                    value = stats.meanMgDl?.let { BolusCalculator.formatGlucose(it, glucoseUnit) } ?: "N/D",
                    modifier = Modifier.weight(1f)
                )
                StatCell(
                    label = "Variabilità CV / DS",
                    value = "${SensorStatisticsEngine.formatPercent1Dec(stats.cvPercent)} / ${
                        stats.sdMgDl?.let { String.format(Locale.ITALY, "%.1f", it) } ?: "N/D"
                    }",
                    modifier = Modifier.weight(1f)
                )
                StatCell(
                    label = "GMI (stima)",
                    value = SensorStatisticsEngine.formatPercent1Dec(stats.estimatedGmiPercent),
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "GMI stimata = stima statistica basata sulla media del sensore (non sostituisce l'HbA1c di laboratorio). Dati solo storici: non usati per bolo o IOB.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()

            Text(
                text = "Profilo per fascia oraria (media e range min-max)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            TimeOfDayProfileChart(buckets = stats.timeOfDayBuckets)
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TimeOfDayProfileChart(
    buckets: List<TimeOfDayGlucoseBucket>
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val rangeColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    val targetBandColor = Color(0xFF2E7D32).copy(alpha = 0.10f)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .testTag("time_of_day_chart")
        ) {
            val minG = 40f
            val maxG = 280f
            val rangeG = maxG - minG

            fun yFor(g: Float): Float {
                val clamped = ((g - minG) / rangeG).coerceIn(0f, 1f)
                return size.height * (1f - clamped)
            }

            // 70-180 target band
            val y180 = yFor(180f)
            val y70 = yFor(70f)
            drawRect(
                color = targetBandColor,
                topLeft = Offset(0f, y180),
                size = androidx.compose.ui.geometry.Size(size.width, y70 - y180)
            )

            val stepW = size.width / buckets.size.coerceAtLeast(1)
            val path = Path()
            var hasStarted = false

            buckets.forEachIndexed { idx, bucket ->
                val centerX = stepW * idx + stepW / 2f
                val minVal = bucket.minMgDl
                val maxVal = bucket.maxMgDl
                if (minVal != null && maxVal != null) {
                    val topY = yFor(maxVal.toFloat())
                    val botY = yFor(minVal.toFloat())
                    drawRect(
                        color = rangeColor,
                        topLeft = Offset(centerX - stepW * 0.24f, topY),
                        size = androidx.compose.ui.geometry.Size(stepW * 0.48f, (botY - topY).coerceAtLeast(4f))
                    )
                }
                val avg = bucket.averageMgDl
                if (avg != null) {
                    val y = yFor(avg.toFloat())
                    if (!hasStarted) {
                        path.moveTo(centerX, y)
                        hasStarted = true
                    } else {
                        path.lineTo(centerX, y)
                    }
                    drawCircle(color = lineColor, radius = 4.dp.toPx(), center = Offset(centerX, y))
                }
            }
            if (hasStarted) {
                drawPath(path = path, color = lineColor, style = Stroke(width = 2.5.dp.toPx()))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            buckets.forEach { b ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = b.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = b.averageMgDl?.toString() ?: "—",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DataQualityWarningsCard(stats: PeriodSensorStatistics) {
    val q = stats.dataQuality
    if (!q.hasIssues && q.totalReadingsInPeriod == 0) return

    val containerColor = if (q.hasIssues) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("data_quality_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (q.hasIssues) Icons.Filled.WarningAmber else Icons.Filled.Info,
                    contentDescription = null,
                    tint = if (q.hasIssues) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Qualità dati sensore (${q.periodDays}g • copertura ${q.coveragePercent}%)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            if (q.warnings.isEmpty()) {
                Text(
                    text = "Buona continuità dati: nessun buco > 2h, nessuna anomalia o duplicato rilevato.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                q.warnings.forEach { w ->
                    Text(
                        text = "• $w",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun RecurringPatternsCard(
    periodDays: Int,
    patterns: List<DetectedPattern>
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recurring_patterns_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Insights,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Pattern ricorrenti ($periodDays giorni)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Solo osservazioni dai dati storici: nessuna modifica automatica di parametri o dosi.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (patterns.isEmpty()) {
                Text(
                    text = "Nessun pattern ricorrente significativo rilevato negli ultimi $periodDays giorni con i dati disponibili.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                patterns.forEach { pattern ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pattern_item_${pattern.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${pattern.title} (${pattern.eventCount} eventi / ${pattern.periodDays}g)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = pattern.observationText,
                                style = MaterialTheme.typography.bodySmall
                            )
                            pattern.supportingItems.forEach { item ->
                                Text(
                                    text = "  • $item",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
