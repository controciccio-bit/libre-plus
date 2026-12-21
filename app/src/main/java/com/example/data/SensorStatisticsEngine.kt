package com.example.data

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class TimeOfDayGlucoseBucket(
    val label: String,
    val startHour: Int,
    val endHour: Int,
    val count: Int,
    val averageMgDl: Int?,
    val minMgDl: Int?,
    val maxMgDl: Int?
)

data class SensorDataQualityReport(
    val periodDays: Int,
    val totalReadingsInPeriod: Int,
    val activeDays: Int,
    val coveragePercent: Int,
    val gapCount: Int,
    val longestGapMinutes: Long,
    val duplicateOrTightCount: Int,
    val anomalousCount: Int,
    val insufficientCoverage: Boolean,
    val warnings: List<String>
) {
    val hasIssues: Boolean
        get() = warnings.isNotEmpty()
}

data class PeriodSensorStatistics(
    val periodDays: Int,
    val isSufficient: Boolean,
    val insufficiencyReason: String?,
    val readingsCount: Int,
    val activeDays: Int,
    val coveragePercent: Int,
    val firstTimestampMillis: Long?,
    val lastTimestampMillis: Long?,
    val meanMgDl: Int?,
    val sdMgDl: Double?,
    val cvPercent: Double?,
    val estimatedGmiPercent: Double?,
    val below54Percent: Int,
    val low54to69Percent: Int,
    val below70Percent: Int,
    val tir70to180Percent: Int,
    val above180Percent: Int,
    val high181to250Percent: Int,
    val above250Percent: Int,
    val timeOfDayBuckets: List<TimeOfDayGlucoseBucket>,
    val dataQuality: SensorDataQualityReport
)

object SensorStatisticsEngine {
    private const val MILLIS_PER_DAY = 86_400_000L
    private const val SLOT_15_MIN_MS = 15L * 60_000L
    const val GAP_THRESHOLD_MINUTES = 120L
    private const val MIN_VALID_EPOCH_MS = 1_262_304_000_000L // 2010-01-01

    fun compute(
        readings: List<SensorReading>,
        importedEvents: List<ImportedSensorEvent> = emptyList(),
        periodDays: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): PeriodSensorStatistics {
        val safePeriod = periodDays.coerceIn(1, 365)
        if (readings.isEmpty()) {
            val emptyQuality = SensorDataQualityReport(
                periodDays = safePeriod,
                totalReadingsInPeriod = 0,
                activeDays = 0,
                coveragePercent = 0,
                gapCount = 0,
                longestGapMinutes = 0L,
                duplicateOrTightCount = 0,
                anomalousCount = 0,
                insufficientCoverage = true,
                warnings = listOf("Nessuna lettura sensore importata negli ultimi $safePeriod giorni.")
            )
            return PeriodSensorStatistics(
                periodDays = safePeriod,
                isSufficient = false,
                insufficiencyReason = "Dati insufficienti ($safePeriod giorni): importa un file CSV LibreLink/LibreView con letture nel periodo.",
                readingsCount = 0,
                activeDays = 0,
                coveragePercent = 0,
                firstTimestampMillis = null,
                lastTimestampMillis = null,
                meanMgDl = null,
                sdMgDl = null,
                cvPercent = null,
                estimatedGmiPercent = null,
                below54Percent = 0,
                low54to69Percent = 0,
                below70Percent = 0,
                tir70to180Percent = 0,
                above180Percent = 0,
                high181to250Percent = 0,
                above250Percent = 0,
                timeOfDayBuckets = emptyTimeBuckets(),
                dataQuality = emptyQuality
            )
        }

        val maxTs = readings.maxOf { it.timestampMillis }
        val anchorMillis = SensorImportParser.chooseAnchorMillis(maxTs, nowMillis)
        val cutoffMillis = anchorMillis - safePeriod.toLong() * MILLIS_PER_DAY
        val inPeriodSorted = readings
            .filter { it.timestampMillis in cutoffMillis..anchorMillis }
            .sortedBy { it.timestampMillis }

        // Detect anomalies and duplicates on raw slice
        var anomalousCount = 0
        var duplicateOrTightCount = 0
        val seenTimestamps = HashSet<Long>(inPeriodSorted.size)
        val validForStats = ArrayList<SensorReading>(inPeriodSorted.size)
        var prevTs: Long? = null

        for (r in inPeriodSorted) {
            val isFuture = r.timestampMillis > nowMillis + 15L * 60_000L
            val isTooOld = r.timestampMillis < MIN_VALID_EPOCH_MS
            val isExtremeValue = r.glucoseMgDl !in 30..550
            if (isFuture || isTooOld || isExtremeValue) {
                anomalousCount++
            }
            if (!seenTimestamps.add(r.timestampMillis)) {
                duplicateOrTightCount++
                continue
            }
            if (prevTs != null && (r.timestampMillis - prevTs) < 60_000L) {
                duplicateOrTightCount++
            }
            prevTs = r.timestampMillis
            if (!isExtremeValue && !isTooOld && !isFuture) {
                validForStats.add(r)
            }
        }

        // Also detect duplicate timestamps among importedEvents in same period
        val eventKeys = HashSet<String>()
        for (ev in importedEvents) {
            if (ev.timestampMillis in cutoffMillis..anchorMillis) {
                if (!eventKeys.add(ev.dedupKey())) {
                    duplicateOrTightCount++
                }
            }
        }

        // Gaps > threshold (2h) & coverage
        var gapCount = 0
        var longestGapMin = 0L
        val cal = Calendar.getInstance(timeZone)
        val distinctDaysSet = HashSet<Int>(safePeriod)
        val distinctSlots15m = HashSet<Long>(validForStats.size)

        for (i in validForStats.indices) {
            val r = validForStats[i]
            if (i > 0) {
                val gapMin = (r.timestampMillis - validForStats[i - 1].timestampMillis) / 60_000L
                if (gapMin > GAP_THRESHOLD_MINUTES) {
                    gapCount++
                    if (gapMin > longestGapMin) longestGapMin = gapMin
                }
            }
            cal.timeInMillis = r.timestampMillis
            val dayKey = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
            distinctDaysSet.add(dayKey)
            distinctSlots15m.add(r.timestampMillis / SLOT_15_MIN_MS)
        }

        val activeDays = distinctDaysSet.size
        val expectedSlots = safePeriod * 96.0
        val coveragePercent = ((distinctSlots15m.size / expectedSlots) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)

        val minReadingsRequired = if (safePeriod <= 14) 96 else 300
        val minActiveDaysRequired = if (safePeriod <= 14) 3 else 14
        val minCoveragePct = 15
        val isSufficient = validForStats.size >= minReadingsRequired &&
            activeDays >= minActiveDaysRequired &&
            coveragePercent >= minCoveragePct

        val insufficientCoverage = coveragePercent < 70 || !isSufficient
        val qualityWarnings = buildList {
            if (!isSufficient) {
                add("Copertura sensore insufficiente su $safePeriod giorni ($coveragePercent%, $activeDays giorni attivi, ${validForStats.size} letture).")
            } else if (coveragePercent < 70) {
                add("Copertura sensore ridotta ($coveragePercent%, consigliato ≥ 70%).")
            }
            if (gapCount > 0) {
                val hours = longestGapMin / 60
                val mins = longestGapMin % 60
                val maxLabel = if (hours > 0) "${hours}h ${mins}m" else "${mins} min"
                add("Rilevati $gapCount buchi sensore > 2h (massimo: $maxLabel).")
            }
            if (duplicateOrTightCount > 0) {
                add("Rilevati $duplicateOrTightCount timestamp duplicati o ravvicinati (< 1 min).")
            }
            if (anomalousCount > 0) {
                add("Rilevati $anomalousCount record con orario o valore anomalo esclusi dal calcolo.")
            }
        }

        val dataQuality = SensorDataQualityReport(
            periodDays = safePeriod,
            totalReadingsInPeriod = inPeriodSorted.size,
            activeDays = activeDays,
            coveragePercent = coveragePercent,
            gapCount = gapCount,
            longestGapMinutes = longestGapMin,
            duplicateOrTightCount = duplicateOrTightCount,
            anomalousCount = anomalousCount,
            insufficientCoverage = insufficientCoverage,
            warnings = qualityWarnings
        )

        if (!isSufficient) {
            val reason = "Dati insufficienti su $safePeriod giorni: servono almeno $minActiveDaysRequired giorni attivi, $minReadingsRequired letture e copertura ≥ $minCoveragePct% " +
                "(attuali: $activeDays giorni, ${validForStats.size} letture, copertura $coveragePercent%)."
            return PeriodSensorStatistics(
                periodDays = safePeriod,
                isSufficient = false,
                insufficiencyReason = reason,
                readingsCount = validForStats.size,
                activeDays = activeDays,
                coveragePercent = coveragePercent,
                firstTimestampMillis = validForStats.firstOrNull()?.timestampMillis,
                lastTimestampMillis = validForStats.lastOrNull()?.timestampMillis,
                meanMgDl = null,
                sdMgDl = null,
                cvPercent = null,
                estimatedGmiPercent = null,
                below54Percent = 0,
                low54to69Percent = 0,
                below70Percent = 0,
                tir70to180Percent = 0,
                above180Percent = 0,
                high181to250Percent = 0,
                above250Percent = 0,
                timeOfDayBuckets = computeTimeBuckets(validForStats, timeZone),
                dataQuality = dataQuality
            )
        }

        var sum = 0.0
        var cBelow54 = 0
        var c54to69 = 0
        var c70to180 = 0
        var c181to250 = 0
        var cAbove250 = 0

        for (r in validForStats) {
            val g = r.glucoseMgDl
            sum += g
            when {
                g < 54 -> cBelow54++
                g < 70 -> c54to69++
                g <= 180 -> c70to180++
                g <= 250 -> c181to250++
                else -> cAbove250++
            }
        }

        val n = validForStats.size.toDouble()
        val meanDouble = sum / n
        var sqSum = 0.0
        for (r in validForStats) {
            val diff = r.glucoseMgDl - meanDouble
            sqSum += diff * diff
        }
        val sdDouble = sqrt(sqSum / n)
        val cvDouble = if (meanDouble > 0.0) (sdDouble / meanDouble) * 100.0 else 0.0
        val gmiDouble = 3.31 + 0.02392 * meanDouble

        val pctBelow54 = ((cBelow54 * 100.0) / n).roundToInt()
        val pct54to69 = ((c54to69 * 100.0) / n).roundToInt()
        val pctAbove250 = ((cAbove250 * 100.0) / n).roundToInt()
        val pct181to250 = ((c181to250 * 100.0) / n).roundToInt()
        val pctTir = (100 - pctBelow54 - pct54to69 - pct181to250 - pctAbove250).coerceIn(0, 100)

        return PeriodSensorStatistics(
            periodDays = safePeriod,
            isSufficient = true,
            insufficiencyReason = null,
            readingsCount = validForStats.size,
            activeDays = activeDays,
            coveragePercent = coveragePercent,
            firstTimestampMillis = validForStats.first().timestampMillis,
            lastTimestampMillis = validForStats.last().timestampMillis,
            meanMgDl = meanDouble.roundToInt(),
            sdMgDl = (sdDouble * 10.0).roundToInt() / 10.0,
            cvPercent = (cvDouble * 10.0).roundToInt() / 10.0,
            estimatedGmiPercent = (gmiDouble * 10.0).roundToInt() / 10.0,
            below54Percent = pctBelow54,
            low54to69Percent = pct54to69,
            below70Percent = pctBelow54 + pct54to69,
            tir70to180Percent = pctTir,
            above180Percent = pct181to250 + pctAbove250,
            high181to250Percent = pct181to250,
            above250Percent = pctAbove250,
            timeOfDayBuckets = computeTimeBuckets(validForStats, timeZone),
            dataQuality = dataQuality
        )
    }

    private fun emptyTimeBuckets(): List<TimeOfDayGlucoseBucket> = listOf(
        TimeOfDayGlucoseBucket("00–04", 0, 4, 0, null, null, null),
        TimeOfDayGlucoseBucket("04–08", 4, 8, 0, null, null, null),
        TimeOfDayGlucoseBucket("08–12", 8, 12, 0, null, null, null),
        TimeOfDayGlucoseBucket("12–16", 12, 16, 0, null, null, null),
        TimeOfDayGlucoseBucket("16–20", 16, 20, 0, null, null, null),
        TimeOfDayGlucoseBucket("20–24", 20, 24, 0, null, null, null)
    )

    private fun computeTimeBuckets(
        readings: List<SensorReading>,
        timeZone: TimeZone
    ): List<TimeOfDayGlucoseBucket> {
        val counts = IntArray(6)
        val sums = LongArray(6)
        val mins = IntArray(6) { Int.MAX_VALUE }
        val maxs = IntArray(6) { Int.MIN_VALUE }
        val cal = Calendar.getInstance(timeZone)

        for (r in readings) {
            cal.timeInMillis = r.timestampMillis
            val idx = (cal.get(Calendar.HOUR_OF_DAY) / 4).coerceIn(0, 5)
            counts[idx]++
            sums[idx] += r.glucoseMgDl
            if (r.glucoseMgDl < mins[idx]) mins[idx] = r.glucoseMgDl
            if (r.glucoseMgDl > maxs[idx]) maxs[idx] = r.glucoseMgDl
        }

        val labels = listOf("00–04", "04–08", "08–12", "12–16", "16–20", "20–24")
        return (0 until 6).map { i ->
            val start = i * 4
            val c = counts[i]
            TimeOfDayGlucoseBucket(
                label = labels[i],
                startHour = start,
                endHour = start + 4,
                count = c,
                averageMgDl = if (c > 0) (sums[i].toDouble() / c).roundToInt() else null,
                minMgDl = if (c > 0) mins[i] else null,
                maxMgDl = if (c > 0) maxs[i] else null
            )
        }
    }

    fun formatPercent1Dec(value: Double?): String =
        if (value == null) "N/D" else String.format(Locale.ITALY, "%.1f%%", value)
}
