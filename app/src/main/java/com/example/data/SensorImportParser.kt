package com.example.data

import com.example.data.MiniJson.optArray
import com.example.data.MiniJson.optInt
import com.example.data.MiniJson.optLong
import com.example.data.MiniJson.optString
import java.io.BufferedReader
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.EnumMap
import java.util.Locale
import java.util.TimeZone
import java.util.TreeMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt

data class SensorReading(
    val timestampMillis: Long,
    val glucoseMgDl: Int,
    val trendArrow: String = "→"
) {
    fun trendLabelIt(): String = when (trendArrow) {
        "↑↑" -> "Salita rapida"
        "↑" -> "In salita"
        "↗" -> "Lieve salita"
        "→" -> "Stabile"
        "↘" -> "Lieve discesa"
        "↓" -> "In discesa"
        "↓↓" -> "Discesa rapida"
        else -> "Stabile"
    }
}

enum class SensorImportPeriod(val days: Int?, val labelIt: String) {
    LAST_14_DAYS(14, "14 giorni"),
    LAST_90_DAYS(90, "90 giorni"),
    ALL(null, "Tutto")
}

enum class DetectedGlucoseUnit(val labelIt: String) {
    MG_DL("mg/dL"),
    MMOL_L("mmol/L")
}

data class SensorImportDiagnostics(
    val linesRead: Int,
    val reason: String,
    val headerPreview: String? = null,
    val headerLineNumber: Int? = null,
    val detectedUnit: DetectedGlucoseUnit? = null,
    val convertedFromMmol: Boolean = false,
    val metadataLinesSkipped: Int = 0,
    val nonGlucoseRows: Int = 0,
    val invalidDateRows: Int = 0,
    val invalidValueRows: Int = 0,
    val duplicateTimestamps: Int = 0,
    val outsidePeriodRows: Int = 0,
    val trimmedByLimitRows: Int = 0
) {
    fun toErrorMessageIt(): String = buildString {
        append(reason)
        append(" (righe lette: ")
        append(linesRead)
        headerPreview?.takeIf { it.isNotBlank() }?.let {
            append("; intestazione rilevata: \"")
            append(it.take(120))
            append("\"")
        }
        append(")")
    }
}

class SensorImportException(
    val diagnostics: SensorImportDiagnostics
) : IllegalArgumentException(diagnostics.toErrorMessageIt())

data class SensorImportPreview(
    val formatDetected: String,
    val linesRead: Int,
    val headerLineNumber: Int?,
    val headerPreview: String?,
    val detectedUnit: DetectedGlucoseUnit,
    val convertedFromMmol: Boolean,
    val validCountTotal: Int,
    val countLast14Days: Int,
    val countLast90Days: Int,
    val firstTimestampMillis: Long?,
    val lastTimestampMillis: Long?,
    val metadataLinesSkipped: Int,
    val nonGlucoseRows: Int,
    val invalidDateRows: Int,
    val invalidValueRows: Int,
    val duplicateTimestamps: Int,
    val detectedEventTypes: Set<ImportedEventType> = setOf(ImportedEventType.GLUCOSE_SENSOR),
    val eventCountsAll: Map<ImportedEventType, Int> = emptyMap(),
    val eventCounts14Days: Map<ImportedEventType, Int> = emptyMap(),
    val eventCounts90Days: Map<ImportedEventType, Int> = emptyMap(),
    val duplicateEventsCount: Int = 0
) {
    fun countForPeriod(period: SensorImportPeriod): Int = when (period) {
        SensorImportPeriod.LAST_14_DAYS -> countLast14Days
        SensorImportPeriod.LAST_90_DAYS -> countLast90Days
        SensorImportPeriod.ALL -> validCountTotal
    }

    fun eventCountsForPeriod(period: SensorImportPeriod): Map<ImportedEventType, Int> = when (period) {
        SensorImportPeriod.LAST_14_DAYS -> eventCounts14Days
        SensorImportPeriod.LAST_90_DAYS -> eventCounts90Days
        SensorImportPeriod.ALL -> eventCountsAll
    }

    fun totalSelectedCountForPeriod(
        period: SensorImportPeriod,
        selectedTypes: Set<ImportedEventType>,
        glucoseLimit: Int
    ): Int {
        val counts = eventCountsForPeriod(period)
        var total = 0
        for (type in selectedTypes) {
            val c = counts[type] ?: 0
            total += if (type == ImportedEventType.GLUCOSE_SENSOR) minOf(c, glucoseLimit) else c
        }
        return total
    }

    fun toDiagnostics(reason: String = "Anteprima completata"): SensorImportDiagnostics =
        SensorImportDiagnostics(
            linesRead = linesRead,
            reason = reason,
            headerPreview = headerPreview,
            headerLineNumber = headerLineNumber,
            detectedUnit = detectedUnit,
            convertedFromMmol = convertedFromMmol,
            metadataLinesSkipped = metadataLinesSkipped,
            nonGlucoseRows = nonGlucoseRows,
            invalidDateRows = invalidDateRows,
            invalidValueRows = invalidValueRows,
            duplicateTimestamps = duplicateTimestamps
        )
}

data class SensorImportResult(
    val readings: List<SensorReading>,
    val diagnostics: SensorImportDiagnostics,
    val period: SensorImportPeriod,
    val maxStoredReadings: Int,
    val firstTimestampMillis: Long?,
    val lastTimestampMillis: Long?,
    val convertedFromMmol: Boolean,
    val importedEvents: List<ImportedSensorEvent> = emptyList(),
    val duplicateEventsCount: Int = 0,
    val selectedEventTypes: Set<ImportedEventType> = ImportedEventType.entries.toSet()
)

data class SensorMergeResult(
    val readings: List<SensorReading>,
    val newlyAddedCount: Int,
    val alreadyPresentCount: Int,
    val updatedCount: Int,
    val trimmedCount: Int
)

data class HistoricalSensorSummary(
    val count: Int,
    val averageMgDl: Int,
    val minMgDl: Int,
    val maxMgDl: Int,
    val timeInRangePercent: Int,
    val belowRangePercent: Int,
    val aboveRangePercent: Int,
    val firstTimestampMillis: Long,
    val lastTimestampMillis: Long
)

object SensorImportParser {
    const val DEFAULT_MAX_STORED_READINGS = 5_000
    const val MAX_CONFIGURABLE_READINGS = 50_000
    const val MAX_STORED_READINGS = DEFAULT_MAX_STORED_READINGS
    const val MMOL_TO_MGDL_FACTOR = 18.018
    val LIMIT_PRESETS: List<Int> = listOf(5_000, 10_000, 20_000, 50_000)

    private const val MILLIS_PER_DAY = 86_400_000L
    private const val MAX_JSON_BYTES = 20_000_000
    private const val PROGRESS_INTERVAL_LINES = 1_000
    private const val RECENT_DEDUP_WINDOW = 1_024
    private const val HEADER_PREVIEW_MAX_CHARS = 180
    private const val MIN_VALID_EPOCH_MS = 946_684_800_000L // 2000-01-01T00:00:00Z
    private const val MAX_VALID_EPOCH_MS = 4_102_444_800_000L // 2100-01-01T00:00:00Z

    private const val PRIORITY_GENERIC = 1
    private const val PRIORITY_HISTORIC = 2
    private const val PRIORITY_SCAN = 3

    private data class CsvHeaderInfo(
        val lineNumber: Int,
        val rawPreview: String,
        val delimiter: Char,
        val timeCol: Int,
        val recordTypeCol: Int,
        val historicGlucoseCol: Int,
        val scanGlucoseCol: Int,
        val genericGlucoseCol: Int,
        val trendCol: Int,
        val detectedUnit: DetectedGlucoseUnit,
        val stripGlucoseCol: Int = -1,
        val stripDetectedUnit: DetectedGlucoseUnit = DetectedGlucoseUnit.MG_DL,
        val rapidInsulinCol: Int = -1,
        val nonNumericRapidInsulinCol: Int = -1,
        val basalInsulinCol: Int = -1,
        val nonNumericBasalInsulinCol: Int = -1,
        val carbsGramsCol: Int = -1,
        val carbsServingsCol: Int = -1,
        val nonNumericFoodCol: Int = -1,
        val notesCol: Int = -1,
        val ketonesCol: Int = -1
    ) {
        fun availableEventTypes(): Set<ImportedEventType> = buildSet {
            if (historicGlucoseCol >= 0 || scanGlucoseCol >= 0 || genericGlucoseCol >= 0) {
                add(ImportedEventType.GLUCOSE_SENSOR)
            }
            if (stripGlucoseCol >= 0) add(ImportedEventType.STRIP_GLUCOSE)
            if (rapidInsulinCol >= 0 || nonNumericRapidInsulinCol >= 0) add(ImportedEventType.RAPID_INSULIN)
            if (basalInsulinCol >= 0 || nonNumericBasalInsulinCol >= 0) add(ImportedEventType.BASAL_INSULIN)
            if (carbsGramsCol >= 0 || carbsServingsCol >= 0 || nonNumericFoodCol >= 0) add(ImportedEventType.CARBS)
            if (notesCol >= 0) add(ImportedEventType.NOTE)
            if (ketonesCol >= 0) add(ImportedEventType.KETONES)
        }
    }

    private data class PrioritizedReading(
        val reading: SensorReading,
        val priority: Int
    )

    private class DateParsers {
        private val localFormats: List<SimpleDateFormat> = listOf(
            "dd-MM-yyyy HH:mm:ss",
            "dd-MM-yyyy HH:mm",
            "dd/MM/yyyy HH:mm:ss",
            "dd/MM/yyyy HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "MM-dd-yyyy HH:mm:ss",
            "MM-dd-yyyy HH:mm",
            "MM/dd/yyyy HH:mm:ss",
            "MM/dd/yyyy HH:mm",
            "MM-dd-yyyy hh:mm a",
            "MM/dd/yyyy hh:mm a",
            "dd-MM-yyyy hh:mm a",
            "dd/MM/yyyy hh:mm a"
        ).map { pattern ->
            SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
            }
        }

        private val isoOffsetFormats: List<SimpleDateFormat> = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mmXXX"
        ).map { pattern ->
            SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }
        }

        // Fast-path cache for the last format that succeeded (massive speedup for 168k+ rows)
        private var lastMatchedLocalIdx: Int = -1
        private var lastMatchedOffsetIdx: Int = -1

        fun parse(raw: String): Long? {
            val cleaned = raw.trim().removePrefix("\uFEFF").trim('"').trim()
            if (cleaned.isEmpty()) return null

            // Unix timestamp (seconds or milliseconds)
            if (cleaned.all { it.isDigit() || it == '-' } && cleaned.length in 9..13) {
                cleaned.toLongOrNull()?.let { num ->
                    val ms = when {
                        num in 1_000_000_000_000L..MAX_VALID_EPOCH_MS -> num
                        num in 1_000_000_000L..9_999_999_999L -> num * 1000L
                        else -> null
                    }
                    if (ms != null && ms in MIN_VALID_EPOCH_MS..MAX_VALID_EPOCH_MS) return ms
                }
            }

            // ISO-8601 with explicit Z or +/-HH:MM offset
            val hasIsoOffset = cleaned.length >= 16 && cleaned.contains('T') &&
                (cleaned.endsWith('Z') || cleaned.endsWith('z') ||
                    cleaned.drop(11).let { it.contains('+') || it.contains('-') })
            if (hasIsoOffset) {
                val normalized = if (cleaned.endsWith('z')) cleaned.dropLast(1) + "Z" else cleaned
                if (lastMatchedOffsetIdx in isoOffsetFormats.indices) {
                    parseExact(isoOffsetFormats[lastMatchedOffsetIdx], normalized)?.let { return it }
                }
                for (i in isoOffsetFormats.indices) {
                    if (i == lastMatchedOffsetIdx) continue
                    parseExact(isoOffsetFormats[i], normalized)?.let {
                        lastMatchedOffsetIdx = i
                        return it
                    }
                }
            }

            if (lastMatchedLocalIdx in localFormats.indices) {
                parseExact(localFormats[lastMatchedLocalIdx], cleaned)?.let { return it }
            }
            for (i in localFormats.indices) {
                if (i == lastMatchedLocalIdx) continue
                parseExact(localFormats[i], cleaned)?.let {
                    lastMatchedLocalIdx = i
                    return it
                }
            }
            return null
        }

        private fun parseExact(fmt: SimpleDateFormat, text: String): Long? {
            return runCatching {
                val parsed = fmt.parse(text) ?: return null
                val time = parsed.time
                if (time in MIN_VALID_EPOCH_MS..MAX_VALID_EPOCH_MS) time else null
            }.getOrNull()
        }
    }

    fun inferTrendArrow(previous: SensorReading?, currentMgDl: Int, currentTsMillis: Long): String {
        if (previous == null) return "→"
        val dtMinutes = (currentTsMillis - previous.timestampMillis) / 60_000.0
        if (dtMinutes <= 0.5 || dtMinutes > 35.0) return "→"
        val ratePerMin = (currentMgDl - previous.glucoseMgDl) / dtMinutes
        return when {
            ratePerMin >= 3.0 -> "↑↑"
            ratePerMin >= 2.0 -> "↑"
            ratePerMin >= 1.0 -> "↗"
            ratePerMin <= -3.0 -> "↓↓"
            ratePerMin <= -2.0 -> "↓"
            ratePerMin <= -1.0 -> "↘"
            else -> "→"
        }
    }

    fun normalizeTrend(raw: String): String {
        val cleaned = raw.trim()
        return when (cleaned.lowercase(Locale.ROOT)) {
            "↑↑", "doubleup", "double_up" -> "↑↑"
            "↑", "singleup", "single_up" -> "↑"
            "↗", "fortyfiveup", "forty_five_up" -> "↗"
            "→", "flat" -> "→"
            "↘", "fortyfivedown", "forty_five_down" -> "↘"
            "↓", "singledown", "single_down" -> "↓"
            "↓↓", "doubledown", "double_down" -> "↓↓"
            else -> ""
        }
    }

    fun parseFileContent(rawContent: String): Result<List<SensorReading>> {
        return parseStream(
            reader = BufferedReader(StringReader(rawContent)),
            period = SensorImportPeriod.ALL,
            maxStoredReadings = DEFAULT_MAX_STORED_READINGS
        ).map { it.readings }
    }

    fun previewStream(
        reader: BufferedReader,
        referenceNowMillis: Long = System.currentTimeMillis(),
        onProgress: ((linesRead: Int) -> Unit)? = null,
        isCancelled: () -> Boolean = { false }
    ): Result<SensorImportPreview> = runCatching {
        val firstChunk = peekFirstMeaningfulLine(reader)
            ?: throw SensorImportException(
                SensorImportDiagnostics(
                    linesRead = 0,
                    reason = "Il file selezionato è vuoto."
                )
            )

        if (firstChunk.startsWith("{") || firstChunk.startsWith("[")) {
            val rawJson = readRemainingBounded(firstChunk, reader, MAX_JSON_BYTES)
            val parsed = parseJsonWithStats(rawJson)
            if (parsed.readings.isEmpty()) {
                throw SensorImportException(
                    SensorImportDiagnostics(
                        linesRead = parsed.totalItems,
                        reason = "Nessuna lettura glicemica valida trovata nel file JSON.",
                        headerPreview = firstChunk.take(HEADER_PREVIEW_MAX_CHARS),
                        invalidDateRows = parsed.invalidDateRows,
                        invalidValueRows = parsed.invalidValueRows,
                        duplicateTimestamps = parsed.duplicateTimestamps
                    )
                )
            }
            val minTs = parsed.readings.minOf { it.timestampMillis }
            val maxTs = parsed.readings.maxOf { it.timestampMillis }
            val anchor = chooseAnchorMillis(maxTs, referenceNowMillis)
            val cutoff14 = computePeriodCutoffMillis(anchor, 14)
            val cutoff90 = computePeriodCutoffMillis(anchor, 90)
            val c14 = parsed.readings.count { it.timestampMillis >= cutoff14 }
            val c90 = parsed.readings.count { it.timestampMillis >= cutoff90 }
            return@runCatching SensorImportPreview(
                formatDetected = "JSON / Nightscout",
                linesRead = parsed.totalItems,
                headerLineNumber = null,
                headerPreview = null,
                detectedUnit = DetectedGlucoseUnit.MG_DL,
                convertedFromMmol = false,
                validCountTotal = parsed.readings.size,
                countLast14Days = c14,
                countLast90Days = c90,
                firstTimestampMillis = minTs,
                lastTimestampMillis = maxTs,
                metadataLinesSkipped = 0,
                nonGlucoseRows = 0,
                invalidDateRows = parsed.invalidDateRows,
                invalidValueRows = parsed.invalidValueRows,
                duplicateTimestamps = parsed.duplicateTimestamps,
                detectedEventTypes = setOf(ImportedEventType.GLUCOSE_SENSOR),
                eventCountsAll = mapOf(ImportedEventType.GLUCOSE_SENSOR to parsed.readings.size),
                eventCounts14Days = mapOf(ImportedEventType.GLUCOSE_SENSOR to c14),
                eventCounts90Days = mapOf(ImportedEventType.GLUCOSE_SENSOR to c90)
            )
        }

        // Streaming CSV preview: O(days) memory, never holds all rows in memory
        val dateParsers = DateParsers()
        var linesRead = 0
        var metadataLinesSkipped = 0
        var firstNonEmptyLine: String? = null
        var header: CsvHeaderInfo? = null
        var headerScanFallbackPreview: String? = null

        var nonGlucoseRows = 0
        var invalidDateRows = 0
        var invalidValueRows = 0
        var duplicateTimestamps = 0
        var duplicateEventsCount = 0
        var validCount = 0
        var totalEventsCount = 0
        var minTs = Long.MAX_VALUE
        var maxTs = Long.MIN_VALUE

        val dayBuckets = HashMap<Long, Int>(2048)
        val eventDayBuckets = EnumMap<ImportedEventType, HashMap<Long, Int>>(ImportedEventType::class.java)
        val recentSeen = LinkedHashSet<Long>(RECENT_DEDUP_WINDOW * 2)
        val recentEventKeys = LinkedHashSet<String>(RECENT_DEDUP_WINDOW * 4)

        fun recordEventForPreview(ev: ImportedSensorEvent) {
            val key = ev.dedupKey()
            if (recentEventKeys.contains(key)) {
                duplicateEventsCount++
                return
            }
            if (recentEventKeys.size >= RECENT_DEDUP_WINDOW * 2) {
                val it = recentEventKeys.iterator()
                if (it.hasNext()) {
                    it.next()
                    it.remove()
                }
            }
            recentEventKeys.add(key)
            totalEventsCount++
            if (ev.timestampMillis < minTs) minTs = ev.timestampMillis
            if (ev.timestampMillis > maxTs) maxTs = ev.timestampMillis
            val day = ev.timestampMillis / MILLIS_PER_DAY
            val map = eventDayBuckets.getOrPut(ev.type) { HashMap(512) }
            map[day] = (map[day] ?: 0) + 1
        }

        fun processCsvLine(rawLine: String) {
            linesRead++
            if (linesRead % PROGRESS_INTERVAL_LINES == 0) {
                if (isCancelled()) throw CancellationException("Importazione annullata dall'utente.")
                onProgress?.invoke(linesRead)
            }
            val cleaned = stripBomAndCr(rawLine)
            if (cleaned.isBlank()) return
            if (firstNonEmptyLine == null) {
                firstNonEmptyLine = cleaned.take(HEADER_PREVIEW_MAX_CHARS)
            }

            val currentHeader = header
            if (currentHeader == null) {
                val detected = tryParseCsvHeader(cleaned, linesRead)
                if (detected != null) {
                    header = detected
                } else {
                    metadataLinesSkipped++
                    if (headerScanFallbackPreview == null) {
                        headerScanFallbackPreview = cleaned.take(HEADER_PREVIEW_MAX_CHARS)
                    }
                }
                return
            }

            val fullRow = parseCsvFullRow(cleaned, currentHeader, dateParsers)
            when (val rowResult = fullRow.glucoseOutcome) {
                RowParseOutcome.NonGlucose -> nonGlucoseRows++
                RowParseOutcome.InvalidDate -> invalidDateRows++
                RowParseOutcome.InvalidValue -> invalidValueRows++
                is RowParseOutcome.Valid -> {
                    val ts = rowResult.reading.timestampMillis
                    if (recentSeen.contains(ts)) {
                        duplicateTimestamps++
                    } else {
                        if (recentSeen.size >= RECENT_DEDUP_WINDOW) {
                            val it = recentSeen.iterator()
                            if (it.hasNext()) {
                                it.next()
                                it.remove()
                            }
                        }
                        recentSeen.add(ts)
                        validCount++
                        if (ts < minTs) minTs = ts
                        if (ts > maxTs) maxTs = ts
                        val day = ts / MILLIS_PER_DAY
                        dayBuckets[day] = (dayBuckets[day] ?: 0) + 1
                    }
                }
            }
            for (ev in fullRow.events) {
                recordEventForPreview(ev)
            }
        }

        processCsvLine(firstChunk)
        var nextLine: String?
        while (reader.readLine().also { nextLine = it } != null) {
            processCsvLine(nextLine!!)
        }
        onProgress?.invoke(linesRead)

        val resolvedHeader = header
        if (resolvedHeader == null) {
            throw SensorImportException(
                SensorImportDiagnostics(
                    linesRead = linesRead,
                    reason = "Intestazione CSV non riconosciuta: non è stata trovata una riga con sia una colonna data/ora sia una colonna glicemia.",
                    headerPreview = headerScanFallbackPreview ?: firstNonEmptyLine,
                    metadataLinesSkipped = metadataLinesSkipped
                )
            )
        }

        if (validCount == 0 && totalEventsCount == 0) {
            val reason = buildNoValidReadingsReason(
                header = resolvedHeader,
                nonGlucoseRows = nonGlucoseRows,
                invalidDateRows = invalidDateRows,
                invalidValueRows = invalidValueRows
            )
            throw SensorImportException(
                SensorImportDiagnostics(
                    linesRead = linesRead,
                    reason = reason,
                    headerPreview = resolvedHeader.rawPreview,
                    headerLineNumber = resolvedHeader.lineNumber,
                    detectedUnit = resolvedHeader.detectedUnit,
                    convertedFromMmol = resolvedHeader.detectedUnit == DetectedGlucoseUnit.MMOL_L,
                    metadataLinesSkipped = metadataLinesSkipped,
                    nonGlucoseRows = nonGlucoseRows,
                    invalidDateRows = invalidDateRows,
                    invalidValueRows = invalidValueRows,
                    duplicateTimestamps = duplicateTimestamps
                )
            )
        }

        // Anchor periods to file's latest reading for archives or clock-skewed exports,
        // otherwise anchor to referenceNowMillis. Use UTC start-of-day buckets so preview
        // counts match parseStream exactly while keeping streaming memory O(days).
        val anchorMillis = chooseAnchorMillis(maxTs, referenceNowMillis)
        val cutoff14Day = computePeriodCutoffMillis(anchorMillis, 14) / MILLIS_PER_DAY
        val cutoff90Day = computePeriodCutoffMillis(anchorMillis, 90) / MILLIS_PER_DAY
        var count14 = 0
        var count90 = 0
        dayBuckets.forEach { (day, count) ->
            if (day >= cutoff14Day) count14 += count
            if (day >= cutoff90Day) count90 += count
        }

        val countsAll = LinkedHashMap<ImportedEventType, Int>()
        val counts14 = LinkedHashMap<ImportedEventType, Int>()
        val counts90 = LinkedHashMap<ImportedEventType, Int>()
        if (validCount > 0) {
            countsAll[ImportedEventType.GLUCOSE_SENSOR] = validCount
            counts14[ImportedEventType.GLUCOSE_SENSOR] = count14
            counts90[ImportedEventType.GLUCOSE_SENSOR] = count90
        }
        val detectedTypes = LinkedHashSet<ImportedEventType>()
        if (validCount > 0 || resolvedHeader.historicGlucoseCol >= 0 || resolvedHeader.scanGlucoseCol >= 0 || resolvedHeader.genericGlucoseCol >= 0) {
            detectedTypes.add(ImportedEventType.GLUCOSE_SENSOR)
        }
        for ((type, buckets) in eventDayBuckets) {
            var sumAll = 0
            var sum14 = 0
            var sum90 = 0
            buckets.forEach { (day, count) ->
                sumAll += count
                if (day >= cutoff14Day) sum14 += count
                if (day >= cutoff90Day) sum90 += count
            }
            if (sumAll > 0) {
                detectedTypes.add(type)
                countsAll[type] = sumAll
                counts14[type] = sum14
                counts90[type] = sum90
            }
        }

        val formatLabel = if (resolvedHeader.historicGlucoseCol >= 0 || resolvedHeader.scanGlucoseCol >= 0) {
            "CSV LibreLink / LibreView"
        } else {
            "CSV Glicemia"
        }

        SensorImportPreview(
            formatDetected = formatLabel,
            linesRead = linesRead,
            headerLineNumber = resolvedHeader.lineNumber,
            headerPreview = resolvedHeader.rawPreview,
            detectedUnit = resolvedHeader.detectedUnit,
            convertedFromMmol = resolvedHeader.detectedUnit == DetectedGlucoseUnit.MMOL_L ||
                (resolvedHeader.stripGlucoseCol >= 0 && resolvedHeader.stripDetectedUnit == DetectedGlucoseUnit.MMOL_L),
            validCountTotal = validCount,
            countLast14Days = count14,
            countLast90Days = count90,
            firstTimestampMillis = if (minTs == Long.MAX_VALUE) null else minTs,
            lastTimestampMillis = if (maxTs == Long.MIN_VALUE) null else maxTs,
            metadataLinesSkipped = metadataLinesSkipped,
            nonGlucoseRows = nonGlucoseRows,
            invalidDateRows = invalidDateRows,
            invalidValueRows = invalidValueRows,
            duplicateTimestamps = duplicateTimestamps,
            detectedEventTypes = detectedTypes,
            eventCountsAll = countsAll,
            eventCounts14Days = counts14,
            eventCounts90Days = counts90,
            duplicateEventsCount = duplicateEventsCount
        )
    }

    fun parseStream(
        reader: BufferedReader,
        period: SensorImportPeriod = SensorImportPeriod.ALL,
        maxStoredReadings: Int = DEFAULT_MAX_STORED_READINGS,
        referenceNowMillis: Long? = null,
        selectedEventTypes: Set<ImportedEventType> = ImportedEventType.entries.toSet(),
        onProgress: ((linesRead: Int) -> Unit)? = null,
        isCancelled: () -> Boolean = { false }
    ): Result<SensorImportResult> = runCatching {
        val safeLimit = maxStoredReadings.coerceIn(1, MAX_CONFIGURABLE_READINGS)
        val firstChunk = peekFirstMeaningfulLine(reader)
            ?: throw SensorImportException(
                SensorImportDiagnostics(
                    linesRead = 0,
                    reason = "Il file selezionato è vuoto."
                )
            )

        if (firstChunk.startsWith("{") || firstChunk.startsWith("[")) {
            val rawJson = readRemainingBounded(firstChunk, reader, MAX_JSON_BYTES)
            val parsed = parseJsonWithStats(rawJson)
            if (parsed.readings.isEmpty()) {
                throw SensorImportException(
                    SensorImportDiagnostics(
                        linesRead = parsed.totalItems,
                        reason = "Nessuna lettura glicemica valida trovata nel file JSON.",
                        headerPreview = firstChunk.take(HEADER_PREVIEW_MAX_CHARS),
                        invalidDateRows = parsed.invalidDateRows,
                        invalidValueRows = parsed.invalidValueRows,
                        duplicateTimestamps = parsed.duplicateTimestamps
                    )
                )
            }
            val nowRef = referenceNowMillis ?: System.currentTimeMillis()
            val maxJsonTs = parsed.readings.maxOf { it.timestampMillis }
            val anchor = chooseAnchorMillis(maxJsonTs, nowRef)
            val cutoffMs = period.days?.let { computePeriodCutoffMillis(anchor, it) }
            val filtered = if (cutoffMs != null) {
                parsed.readings.filter { it.timestampMillis >= cutoffMs }
            } else {
                parsed.readings
            }
            val outsidePeriod = parsed.readings.size - filtered.size
            val sortedAsc = filtered.sortedBy { it.timestampMillis }
            val keptAsc = if (sortedAsc.size > safeLimit) {
                sortedAsc.takeLast(safeLimit)
            } else {
                sortedAsc
            }
            val trimmed = (sortedAsc.size - keptAsc.size).coerceAtLeast(0)
            val withArrows = attachTrendArrows(keptAsc)
            val desc = withArrows.sortedByDescending { it.timestampMillis }
            val diag = SensorImportDiagnostics(
                linesRead = parsed.totalItems,
                reason = "Importazione completata",
                detectedUnit = DetectedGlucoseUnit.MG_DL,
                convertedFromMmol = false,
                invalidDateRows = parsed.invalidDateRows,
                invalidValueRows = parsed.invalidValueRows,
                duplicateTimestamps = parsed.duplicateTimestamps,
                outsidePeriodRows = outsidePeriod,
                trimmedByLimitRows = trimmed
            )
            return@runCatching SensorImportResult(
                readings = desc,
                diagnostics = diag,
                period = period,
                maxStoredReadings = safeLimit,
                firstTimestampMillis = desc.lastOrNull()?.timestampMillis,
                lastTimestampMillis = desc.firstOrNull()?.timestampMillis,
                convertedFromMmol = false
            )
        }

        // Streaming CSV import bounded to O(safeLimit) memory via TreeMap<timestamp, PrioritizedReading>
        val dateParsers = DateParsers()
        var linesRead = 0
        var metadataLinesSkipped = 0
        var firstNonEmptyLine: String? = null
        var header: CsvHeaderInfo? = null
        var headerScanFallbackPreview: String? = null

        var nonGlucoseRows = 0
        var invalidDateRows = 0
        var invalidValueRows = 0
        var duplicateTimestamps = 0
        var duplicateEventsCount = 0
        var outsidePeriodRows = 0
        var trimmedByLimitRows = 0

        // When filtering by period we compare against anchorMillis; if caller provided
        // referenceNowMillis (from preview anchor or current time), we can filter on the fly.
        val cutoffMillis: Long? = if (period.days != null && referenceNowMillis != null) {
            computePeriodCutoffMillis(referenceNowMillis, period.days)
        } else {
            null
        }

        val wantSensorGlucose = ImportedEventType.GLUCOSE_SENSOR in selectedEventTypes
        val kept = TreeMap<Long, PrioritizedReading>()
        val keptEvents = LinkedHashMap<String, ImportedSensorEvent>(512)
        val maxEventsLimit = SensorEventCodec.MAX_CONFIGURABLE_EVENTS

        fun insertReading(reading: SensorReading, priority: Int) {
            if (!wantSensorGlucose) return
            val ts = reading.timestampMillis
            if (cutoffMillis != null && ts < cutoffMillis) {
                outsidePeriodRows++
                return
            }
            val existing = kept[ts]
            if (existing != null) {
                duplicateTimestamps++
                val shouldReplace = priority > existing.priority ||
                    (priority == existing.priority && existing.reading.trendArrow.isBlank() && reading.trendArrow.isNotBlank())
                if (shouldReplace) {
                    kept[ts] = PrioritizedReading(reading, priority)
                }
                return
            }
            if (kept.size < safeLimit) {
                kept[ts] = PrioritizedReading(reading, priority)
            } else {
                val oldestKey = kept.firstKey()
                if (ts > oldestKey) {
                    kept.pollFirstEntry()
                    kept[ts] = PrioritizedReading(reading, priority)
                    trimmedByLimitRows++
                } else {
                    trimmedByLimitRows++
                }
            }
        }

        fun insertEvent(ev: ImportedSensorEvent) {
            if (ev.type !in selectedEventTypes) return
            if (cutoffMillis != null && ev.timestampMillis < cutoffMillis) return
            val key = ev.dedupKey()
            if (keptEvents.containsKey(key)) {
                duplicateEventsCount++
                return
            }
            if (keptEvents.size < maxEventsLimit) {
                keptEvents[key] = ev
            }
        }

        fun processCsvLine(rawLine: String) {
            linesRead++
            if (linesRead % PROGRESS_INTERVAL_LINES == 0) {
                if (isCancelled()) throw CancellationException("Importazione annullata dall'utente.")
                onProgress?.invoke(linesRead)
            }
            val cleaned = stripBomAndCr(rawLine)
            if (cleaned.isBlank()) return
            if (firstNonEmptyLine == null) {
                firstNonEmptyLine = cleaned.take(HEADER_PREVIEW_MAX_CHARS)
            }

            val currentHeader = header
            if (currentHeader == null) {
                val detected = tryParseCsvHeader(cleaned, linesRead)
                if (detected != null) {
                    header = detected
                } else {
                    metadataLinesSkipped++
                    if (headerScanFallbackPreview == null) {
                        headerScanFallbackPreview = cleaned.take(HEADER_PREVIEW_MAX_CHARS)
                    }
                }
                return
            }

            val fullRow = parseCsvFullRow(cleaned, currentHeader, dateParsers)
            when (val row = fullRow.glucoseOutcome) {
                RowParseOutcome.NonGlucose -> nonGlucoseRows++
                RowParseOutcome.InvalidDate -> invalidDateRows++
                RowParseOutcome.InvalidValue -> invalidValueRows++
                is RowParseOutcome.Valid -> insertReading(row.reading, row.priority)
            }
            for (ev in fullRow.events) {
                insertEvent(ev)
            }
        }

        processCsvLine(firstChunk)
        var nextLine: String?
        while (reader.readLine().also { nextLine = it } != null) {
            processCsvLine(nextLine!!)
        }
        onProgress?.invoke(linesRead)

        val resolvedHeader = header
        if (resolvedHeader == null) {
            throw SensorImportException(
                SensorImportDiagnostics(
                    linesRead = linesRead,
                    reason = "Intestazione CSV non riconosciuta: non è stata trovata una riga con sia una colonna data/ora sia una colonna glicemia.",
                    headerPreview = headerScanFallbackPreview ?: firstNonEmptyLine,
                    metadataLinesSkipped = metadataLinesSkipped
                )
            )
        }

        // If caller didn't supply referenceNowMillis, apply period filter relative to latest kept item
        var sortedAsc = kept.values.map { it.reading }
        var filteredEvents = keptEvents.values.toList()
        if (period.days != null && cutoffMillis == null && (sortedAsc.isNotEmpty() || filteredEvents.isNotEmpty())) {
            val latestReadingTs = sortedAsc.lastOrNull()?.timestampMillis ?: 0L
            val latestEventTs = filteredEvents.maxOfOrNull { it.timestampMillis } ?: 0L
            val latestTs = maxOf(latestReadingTs, latestEventTs)
            val autoCutoff = computePeriodCutoffMillis(latestTs, period.days)
            if (sortedAsc.isNotEmpty()) {
                val oldestKeptTs = kept.firstKey()
                val filtered = sortedAsc.filter { it.timestampMillis >= autoCutoff }
                outsidePeriodRows += (sortedAsc.size - filtered.size)
                if (oldestKeptTs <= autoCutoff) {
                    outsidePeriodRows += trimmedByLimitRows
                    trimmedByLimitRows = 0
                }
                sortedAsc = filtered
            }
            if (filteredEvents.isNotEmpty()) {
                filteredEvents = filteredEvents.filter { it.timestampMillis >= autoCutoff }
            }
        }

        if (sortedAsc.isEmpty() && filteredEvents.isEmpty()) {
            val reason = if (outsidePeriodRows > 0) {
                "Nessun dato trovato nel periodo selezionato (${period.labelIt}). Prova a scegliere un periodo più ampio."
            } else {
                buildNoValidReadingsReason(
                    header = resolvedHeader,
                    nonGlucoseRows = nonGlucoseRows,
                    invalidDateRows = invalidDateRows,
                    invalidValueRows = invalidValueRows
                )
            }
            throw SensorImportException(
                SensorImportDiagnostics(
                    linesRead = linesRead,
                    reason = reason,
                    headerPreview = resolvedHeader.rawPreview,
                    headerLineNumber = resolvedHeader.lineNumber,
                    detectedUnit = resolvedHeader.detectedUnit,
                    convertedFromMmol = resolvedHeader.detectedUnit == DetectedGlucoseUnit.MMOL_L,
                    metadataLinesSkipped = metadataLinesSkipped,
                    nonGlucoseRows = nonGlucoseRows,
                    invalidDateRows = invalidDateRows,
                    invalidValueRows = invalidValueRows,
                    duplicateTimestamps = duplicateTimestamps,
                    outsidePeriodRows = outsidePeriodRows,
                    trimmedByLimitRows = trimmedByLimitRows
                )
            )
        }

        val withArrows = attachTrendArrows(sortedAsc)
        val desc = withArrows.sortedByDescending { it.timestampMillis }
        val descEvents = filteredEvents.sortedByDescending { it.timestampMillis }
        val convertedFromMmol = resolvedHeader.detectedUnit == DetectedGlucoseUnit.MMOL_L ||
            (resolvedHeader.stripGlucoseCol >= 0 && resolvedHeader.stripDetectedUnit == DetectedGlucoseUnit.MMOL_L &&
                descEvents.any { it.type == ImportedEventType.STRIP_GLUCOSE })

        val firstTs = listOfNotNull(desc.lastOrNull()?.timestampMillis, descEvents.lastOrNull()?.timestampMillis).minOrNull()
        val lastTs = listOfNotNull(desc.firstOrNull()?.timestampMillis, descEvents.firstOrNull()?.timestampMillis).maxOrNull()

        SensorImportResult(
            readings = desc,
            diagnostics = SensorImportDiagnostics(
                linesRead = linesRead,
                reason = "Importazione completata",
                headerPreview = resolvedHeader.rawPreview,
                headerLineNumber = resolvedHeader.lineNumber,
                detectedUnit = resolvedHeader.detectedUnit,
                convertedFromMmol = convertedFromMmol,
                metadataLinesSkipped = metadataLinesSkipped,
                nonGlucoseRows = nonGlucoseRows,
                invalidDateRows = invalidDateRows,
                invalidValueRows = invalidValueRows,
                duplicateTimestamps = duplicateTimestamps,
                outsidePeriodRows = outsidePeriodRows,
                trimmedByLimitRows = trimmedByLimitRows
            ),
            period = period,
            maxStoredReadings = safeLimit,
            firstTimestampMillis = firstTs,
            lastTimestampMillis = lastTs,
            convertedFromMmol = convertedFromMmol,
            importedEvents = descEvents,
            duplicateEventsCount = duplicateEventsCount,
            selectedEventTypes = selectedEventTypes
        )
    }

    fun isValidCsvHeaderSample(lines: List<String>): Boolean {
        var idx = 0
        for (raw in lines) {
            idx++
            val cleaned = stripBomAndCr(raw)
            if (cleaned.isBlank()) continue
            if (tryParseCsvHeader(cleaned, idx) != null) return true
        }
        return false
    }

    fun mergeReadingsByTimestamp(
        existing: List<SensorReading>,
        incoming: List<SensorReading>,
        maxReadings: Int = DEFAULT_MAX_STORED_READINGS
    ): SensorMergeResult {
        val safeMax = maxReadings.coerceIn(1, MAX_CONFIGURABLE_READINGS)
        val merged = TreeMap<Long, SensorReading>()
        for (r in existing) {
            merged[r.timestampMillis] = r
        }
        var newlyAdded = 0
        var alreadyPresent = 0
        var updated = 0
        for (r in incoming) {
            val prev = merged[r.timestampMillis]
            if (prev == null) {
                merged[r.timestampMillis] = r
                newlyAdded++
            } else if (prev.glucoseMgDl == r.glucoseMgDl && (prev.trendArrow == r.trendArrow || r.trendArrow.isBlank())) {
                alreadyPresent++
            } else {
                val chosenArrow = r.trendArrow.ifBlank { prev.trendArrow }
                merged[r.timestampMillis] = r.copy(trendArrow = chosenArrow)
                updated++
            }
        }
        var trimmed = 0
        while (merged.size > safeMax) {
            merged.pollFirstEntry()
            trimmed++
        }
        val desc = merged.values.toList().sortedByDescending { it.timestampMillis }
        return SensorMergeResult(
            readings = desc,
            newlyAddedCount = newlyAdded,
            alreadyPresentCount = alreadyPresent,
            updatedCount = updated,
            trimmedCount = trimmed
        )
    }

    fun buildHistoricalSummary(
        readings: List<SensorReading>,
        periodDays: Int? = null,
        referenceNowMillis: Long? = null
    ): HistoricalSensorSummary? {
        if (readings.isEmpty()) return null
        val maxTs = readings.maxOf { it.timestampMillis }
        val filtered = if (periodDays != null) {
            val anchor = referenceNowMillis?.let { chooseAnchorMillis(maxTs, it) } ?: maxTs
            val cutoff = computePeriodCutoffMillis(anchor, periodDays)
            readings.filter { it.timestampMillis >= cutoff }
        } else {
            readings
        }
        if (filtered.isEmpty()) return null

        var sum = 0L
        var minVal = Int.MAX_VALUE
        var maxVal = Int.MIN_VALUE
        var inRange = 0
        var below = 0
        var above = 0
        var firstTs = Long.MAX_VALUE
        var lastTs = Long.MIN_VALUE

        for (r in filtered) {
            val g = r.glucoseMgDl
            sum += g
            if (g < minVal) minVal = g
            if (g > maxVal) maxVal = g
            when {
                g < 70 -> below++
                g > 180 -> above++
                else -> inRange++
            }
            if (r.timestampMillis < firstTs) firstTs = r.timestampMillis
            if (r.timestampMillis > lastTs) lastTs = r.timestampMillis
        }

        val count = filtered.size
        val tirPct = ((inRange * 100.0) / count).roundToInt()
        val belowPct = ((below * 100.0) / count).roundToInt()
        val abovePct = (100 - tirPct - belowPct).coerceAtLeast(0)
        return HistoricalSensorSummary(
            count = count,
            averageMgDl = (sum.toDouble() / count).roundToInt(),
            minMgDl = minVal,
            maxMgDl = maxVal,
            timeInRangePercent = tirPct,
            belowRangePercent = belowPct,
            aboveRangePercent = abovePct,
            firstTimestampMillis = firstTs,
            lastTimestampMillis = lastTs
        )
    }

    fun chooseAnchorMillis(maxTs: Long, referenceNowMillis: Long): Long {
        return if (maxTs < referenceNowMillis - 14L * MILLIS_PER_DAY || maxTs > referenceNowMillis + MILLIS_PER_DAY) {
            maxTs
        } else {
            referenceNowMillis
        }
    }

    private fun computePeriodCutoffMillis(anchorMillis: Long, days: Int): Long {
        val startDay = (anchorMillis - days.toLong() * MILLIS_PER_DAY) / MILLIS_PER_DAY
        return startDay * MILLIS_PER_DAY
    }

    private fun attachTrendArrows(sortedAsc: List<SensorReading>): List<SensorReading> {
        val withArrows = ArrayList<SensorReading>(sortedAsc.size)
        for (reading in sortedAsc) {
            val arrow = if (reading.trendArrow.isNotBlank()) {
                reading.trendArrow
            } else {
                inferTrendArrow(withArrows.lastOrNull(), reading.glucoseMgDl, reading.timestampMillis)
            }
            withArrows.add(reading.copy(trendArrow = arrow))
        }
        return withArrows
    }

    private fun buildNoValidReadingsReason(
        header: CsvHeaderInfo,
        nonGlucoseRows: Int,
        invalidDateRows: Int,
        invalidValueRows: Int
    ): String {
        return when {
            invalidDateRows > 0 && invalidValueRows == 0 ->
                "Trovate $invalidDateRows righe ma nessun formato data/ora valido riconosciuto nella colonna data."
            invalidValueRows > 0 && invalidDateRows == 0 ->
                "Trovate $invalidValueRows righe ma nessun valore glicemico valido (${header.detectedUnit.labelIt})."
            invalidDateRows > 0 && invalidValueRows > 0 ->
                "Righe scartate: $invalidDateRows date non valide e $invalidValueRows valori glicemici non validi."
            nonGlucoseRows > 0 ->
                "Tutte le $nonGlucoseRows righe dopo l'intestazione non contengono valori di glucosio."
            else ->
                "Nessuna riga di dati glicemici trovata dopo l'intestazione."
        }
    }

    private fun peekFirstMeaningfulLine(reader: BufferedReader): String? {
        var line: String?
        while (reader.readLine().also { line = it } != null) {
            val cleaned = stripBomAndCr(line!!)
            if (cleaned.isNotBlank()) return cleaned
        }
        return null
    }

    private fun readRemainingBounded(firstLine: String, reader: BufferedReader, maxBytes: Int): String {
        val sb = StringBuilder(minOf(firstLine.length + 1024, 65_536))
        sb.append(firstLine)
        val buf = CharArray(8192)
        while (true) {
            val read = reader.read(buf)
            if (read <= 0) break
            if (sb.length + read > maxBytes) {
                throw SensorImportException(
                    SensorImportDiagnostics(
                        linesRead = 0,
                        reason = "Il file JSON supera la dimensione massima supportata (20 MB). Esporta in formato CSV."
                    )
                )
            }
            sb.append(buf, 0, read)
        }
        return sb.toString()
    }

    private fun stripBomAndCr(line: String): String {
        var s = line
        if (s.startsWith("\uFEFF")) s = s.substring(1)
        if (s.endsWith("\r")) s = s.dropLast(1)
        return s.trim()
    }

    private fun tryParseCsvHeader(line: String, lineNumber: Int): CsvHeaderInfo? {
        val delimiter = detectDelimiter(line)
        val rawHeaders = splitCsvLine(line, delimiter)
        if (rawHeaders.size < 2) return null

        val headers = rawHeaders.map { it.trim().trim('"').lowercase(Locale.ROOT) }

        // Explicitly reject LibreLink metadata/service rows such as "Dati glucosio,Generato il,..."
        val isServiceRow = headers.any {
            it == "generato il" || it == "generated on" ||
                it == "generato da" || it == "generated by" ||
                it == "dati glucosio" || it == "glucose data"
        }
        if (isServiceRow && headers.none { it.contains("timestamp") || it.contains("tipo di documento") || it.contains("record type") }) {
            return null
        }

        val timeCol = headers.indexOfFirst { h -> isTimestampHeader(h) }
        if (timeCol < 0) return null

        val recordTypeCol = headers.indexOfFirst { h -> isRecordTypeHeader(h) }
        val stripGlucoseCol = headers.indexOfFirst { h -> isStripGlucoseHeader(h) }
        val historicGlucoseCol = headers.indexOfFirst { h -> isHistoricGlucoseHeader(h) }
        val scanGlucoseCol = headers.indexOfFirst { h -> isScanGlucoseHeader(h) }
        val genericGlucoseCol = if (historicGlucoseCol < 0 && scanGlucoseCol < 0) {
            headers.indexOfFirst { h -> isGenericGlucoseHeader(h) }
        } else {
            -1
        }

        val rapidInsulinCol = headers.indexOfFirst { h -> isRapidInsulinHeader(h) }
        val nonNumericRapidInsulinCol = headers.indexOfFirst { h -> isNonNumericRapidInsulinHeader(h) }
        val basalInsulinCol = headers.indexOfFirst { h -> isBasalInsulinHeader(h) }
        val nonNumericBasalInsulinCol = headers.indexOfFirst { h -> isNonNumericBasalInsulinHeader(h) }
        val carbsGramsCol = headers.indexOfFirst { h -> isCarbsGramsHeader(h) }
        val carbsServingsCol = headers.indexOfFirst { h -> isCarbsServingsHeader(h) }
        val nonNumericFoodCol = headers.indexOfFirst { h -> isNonNumericFoodHeader(h) }
        val notesCol = headers.indexOfFirst { h -> isNotesHeader(h) }
        val ketonesCol = headers.indexOfFirst { h -> isKetonesHeader(h) }

        val hasGlucoseColumn = (historicGlucoseCol >= 0 && historicGlucoseCol != timeCol) ||
            (scanGlucoseCol >= 0 && scanGlucoseCol != timeCol) ||
            (genericGlucoseCol >= 0 && genericGlucoseCol != timeCol) ||
            (stripGlucoseCol >= 0 && stripGlucoseCol != timeCol)
        val hasAnyEventColumn = rapidInsulinCol >= 0 || basalInsulinCol >= 0 || carbsGramsCol >= 0 || ketonesCol >= 0
        if (!hasGlucoseColumn && !hasAnyEventColumn) return null

        val trendCol = headers.indexOfFirst { h ->
            h.contains("trend") || h.contains("freccia") || h.contains("direction") || h.contains("tendenza")
        }

        val glucoseHeaderTexts = buildList {
            if (historicGlucoseCol >= 0) add(headers[historicGlucoseCol])
            if (scanGlucoseCol >= 0) add(headers[scanGlucoseCol])
            if (genericGlucoseCol >= 0) add(headers[genericGlucoseCol])
        }
        val detectedUnit = detectUnitFromHeaders(glucoseHeaderTexts)
        val stripUnit = if (stripGlucoseCol >= 0) {
            detectUnitFromHeaders(listOf(headers[stripGlucoseCol]))
        } else {
            DetectedGlucoseUnit.MG_DL
        }

        return CsvHeaderInfo(
            lineNumber = lineNumber,
            rawPreview = line.take(HEADER_PREVIEW_MAX_CHARS),
            delimiter = delimiter,
            timeCol = timeCol,
            recordTypeCol = recordTypeCol,
            historicGlucoseCol = historicGlucoseCol,
            scanGlucoseCol = scanGlucoseCol,
            genericGlucoseCol = genericGlucoseCol,
            trendCol = trendCol,
            detectedUnit = detectedUnit,
            stripGlucoseCol = stripGlucoseCol,
            stripDetectedUnit = stripUnit,
            rapidInsulinCol = rapidInsulinCol,
            nonNumericRapidInsulinCol = nonNumericRapidInsulinCol,
            basalInsulinCol = basalInsulinCol,
            nonNumericBasalInsulinCol = nonNumericBasalInsulinCol,
            carbsGramsCol = carbsGramsCol,
            carbsServingsCol = carbsServingsCol,
            nonNumericFoodCol = nonNumericFoodCol,
            notesCol = notesCol,
            ketonesCol = ketonesCol
        )
    }

    private fun detectDelimiter(line: String): Char {
        var commas = 0
        var semicolons = 0
        var tabs = 0
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                !inQuotes && ch == ',' -> commas++
                !inQuotes && ch == ';' -> semicolons++
                !inQuotes && ch == '\t' -> tabs++
            }
        }
        return when {
            tabs > commas && tabs > semicolons -> '\t'
            semicolons > commas -> ';'
            else -> ','
        }
    }

    private fun isTimestampHeader(h: String): Boolean {
        if (h.isBlank() || h.contains("generat") || h.contains("serial") || h.contains("numero di serie")) {
            return false
        }
        return h.contains("timestamp del dispositivo") ||
            h.contains("device timestamp") ||
            h.contains("timestamp") ||
            h.contains("data e ora") ||
            h.contains("data/ora") ||
            h.contains("date/time") ||
            h.contains("datetime") ||
            h == "data" || h == "date" || h == "ora" || h == "time" ||
            h.startsWith("data ") || h.startsWith("date ") ||
            h.endsWith(" data") || h.endsWith(" date")
    }

    private fun isRecordTypeHeader(h: String): Boolean {
        return h.contains("tipo di documento") ||
            h.contains("tipo documento") ||
            h.contains("record type") ||
            h.contains("tipo record") ||
            h.contains("tipo registrazione") ||
            h == "type"
    }

    private fun isHistoricGlucoseHeader(h: String): Boolean {
        return h.contains("storico del glucosio") ||
            h.contains("glucosio storico") ||
            h.contains("historic glucose") ||
            h.contains("history glucose") ||
            h.contains("storico glicemia")
    }

    private fun isScanGlucoseHeader(h: String): Boolean {
        return h.contains("scansione del glucosio") ||
            h.contains("scansione glucosio") ||
            h.contains("scan glucose") ||
            h.contains("scansione glicemia")
    }

    private fun isStripGlucoseHeader(h: String): Boolean {
        if (h.contains("unit")) return false
        return h.contains("striscia") ||
            h.contains("strip glucose") ||
            h.contains("test strip")
    }

    private fun isGenericGlucoseHeader(h: String): Boolean {
        if (h == "dati glucosio" || h == "glucose data" || h.contains("unit") ||
            h.contains("striscia") || h.contains("strip")
        ) return false
        return h.contains("glucose_mgdl") ||
            h.contains("glucose_mmol") ||
            h.contains("glicemia") ||
            h.contains("glucose") ||
            h.contains("glucosio") ||
            h == "sgv"
    }

    private fun isNonNumericRapidInsulinHeader(h: String): Boolean {
        return (h.contains("non numeric") || h.contains("non-numeric")) &&
            (h.contains("rapida") || h.contains("rapid"))
    }

    private fun isRapidInsulinHeader(h: String): Boolean {
        if (isNonNumericRapidInsulinHeader(h) || h.contains("non numeric") || h.contains("non-numeric")) return false
        return h.contains("insulina rapida") ||
            h.contains("insulina ad azione rapida") ||
            h.contains("rapid-acting insulin") ||
            h.contains("rapid acting insulin") ||
            h.contains("bolus insulin") ||
            h.contains("insulina bolo")
    }

    private fun isNonNumericBasalInsulinHeader(h: String): Boolean {
        return (h.contains("non numeric") || h.contains("non-numeric")) &&
            (h.contains("prolungat") || h.contains("long-acting") || h.contains("long acting") || h.contains("basal"))
    }

    private fun isBasalInsulinHeader(h: String): Boolean {
        if (isNonNumericBasalInsulinHeader(h) || h.contains("non numeric") || h.contains("non-numeric")) return false
        return h.contains("insulina a effetto prolungato") ||
            h.contains("insulina ad effetto prolungato") ||
            h.contains("insulina ad azione prolungata") ||
            h.contains("insulina basale") ||
            h.contains("long-acting insulin") ||
            h.contains("long acting insulin") ||
            h.contains("basal insulin")
    }

    private fun isCarbsServingsHeader(h: String): Boolean {
        return (h.contains("carboidrati") || h.contains("carbohydrate")) &&
            (h.contains("porzion") || h.contains("serving"))
    }

    private fun isNonNumericFoodHeader(h: String): Boolean {
        return h.contains("cibo non numerico") ||
            h.contains("non-numeric food") ||
            h.contains("non numeric food")
    }

    private fun isCarbsGramsHeader(h: String): Boolean {
        if (isCarbsServingsHeader(h) || isNonNumericFoodHeader(h)) return false
        return h.contains("carboidrati") ||
            h.contains("carbohydrate") ||
            h == "carbs" ||
            h == "cho"
    }

    private fun isNotesHeader(h: String): Boolean {
        return h == "note" || h == "notes" || h.contains("annotazion")
    }

    private fun isKetonesHeader(h: String): Boolean {
        return h.contains("cheton") || h.contains("ketone")
    }

    private fun detectUnitFromHeaders(glucoseHeaders: List<String>): DetectedGlucoseUnit {
        val joined = glucoseHeaders.joinToString(" ")
        return if (joined.contains("mmol/l") || joined.contains("mmol")) {
            DetectedGlucoseUnit.MMOL_L
        } else {
            DetectedGlucoseUnit.MG_DL
        }
    }

    private sealed interface RowParseOutcome {
        data object NonGlucose : RowParseOutcome
        data object InvalidDate : RowParseOutcome
        data object InvalidValue : RowParseOutcome
        data class Valid(val reading: SensorReading, val priority: Int) : RowParseOutcome
    }

    private data class FullRowParseResult(
        val glucoseOutcome: RowParseOutcome,
        val events: List<ImportedSensorEvent>
    )

    private fun parseCsvFullRow(
        line: String,
        header: CsvHeaderInfo,
        dateParsers: DateParsers
    ): FullRowParseResult {
        val cols = splitCsvLine(line, header.delimiter)
        if (cols.size <= header.timeCol) return FullRowParseResult(RowParseOutcome.InvalidDate, emptyList())

        val historicRaw = cols.getOrNull(header.historicGlucoseCol)?.trim().orEmpty()
        val scanRaw = cols.getOrNull(header.scanGlucoseCol)?.trim().orEmpty()
        val genericRaw = cols.getOrNull(header.genericGlucoseCol)?.trim().orEmpty()
        val stripRaw = cols.getOrNull(header.stripGlucoseCol)?.trim().orEmpty()
        val rapidRaw = cols.getOrNull(header.rapidInsulinCol)?.trim().orEmpty()
        val nonNumRapidRaw = cols.getOrNull(header.nonNumericRapidInsulinCol)?.trim().orEmpty()
        val basalRaw = cols.getOrNull(header.basalInsulinCol)?.trim().orEmpty()
        val nonNumBasalRaw = cols.getOrNull(header.nonNumericBasalInsulinCol)?.trim().orEmpty()
        val carbsRaw = cols.getOrNull(header.carbsGramsCol)?.trim().orEmpty()
        val carbsServingsRaw = cols.getOrNull(header.carbsServingsCol)?.trim().orEmpty()
        val nonNumFoodRaw = cols.getOrNull(header.nonNumericFoodCol)?.trim().orEmpty()
        val notesRaw = cols.getOrNull(header.notesCol)?.trim().orEmpty()
        val ketonesRaw = cols.getOrNull(header.ketonesCol)?.trim().orEmpty()

        val hasAnyNonGlucoseData = stripRaw.isNotEmpty() || rapidRaw.isNotEmpty() || isTruthyFlag(nonNumRapidRaw) ||
            basalRaw.isNotEmpty() || isTruthyFlag(nonNumBasalRaw) || carbsRaw.isNotEmpty() ||
            carbsServingsRaw.isNotEmpty() || isTruthyFlag(nonNumFoodRaw) ||
            notesRaw.isNotEmpty() || ketonesRaw.isNotEmpty()

        val recordTypeRaw = cols.getOrNull(header.recordTypeCol)?.trim().orEmpty().lowercase(Locale.ROOT)
        val isScanType = recordTypeRaw == "1" || recordTypeRaw.contains("scansion") || recordTypeRaw.contains("scan")
        val isHistoricType = recordTypeRaw == "0" || recordTypeRaw.contains("storic") || recordTypeRaw.contains("historic")

        val selectedValueAndPriority: Pair<String, Int>? = when {
            isScanType && scanRaw.isNotEmpty() -> scanRaw to PRIORITY_SCAN
            isHistoricType && historicRaw.isNotEmpty() -> historicRaw to PRIORITY_HISTORIC
            isScanType && historicRaw.isNotEmpty() -> historicRaw to PRIORITY_HISTORIC
            isHistoricType && scanRaw.isNotEmpty() -> scanRaw to PRIORITY_SCAN
            historicRaw.isNotEmpty() -> historicRaw to PRIORITY_HISTORIC
            scanRaw.isNotEmpty() -> scanRaw to PRIORITY_SCAN
            genericRaw.isNotEmpty() -> genericRaw to PRIORITY_GENERIC
            else -> null
        }

        if (selectedValueAndPriority == null && !hasAnyNonGlucoseData) {
            return FullRowParseResult(RowParseOutcome.NonGlucose, emptyList())
        }

        val tsRaw = cols[header.timeCol].trim()
        val ts = dateParsers.parse(tsRaw)
            ?: return FullRowParseResult(RowParseOutcome.InvalidDate, emptyList())

        val glucoseOutcome = if (selectedValueAndPriority == null) {
            RowParseOutcome.NonGlucose
        } else {
            val mgDl = parseGlucoseToMgDl(selectedValueAndPriority.first, header.detectedUnit)
            if (mgDl == null) {
                RowParseOutcome.InvalidValue
            } else {
                val trend = if (header.trendCol in cols.indices) normalizeTrend(cols[header.trendCol]) else ""
                RowParseOutcome.Valid(
                    reading = SensorReading(timestampMillis = ts, glucoseMgDl = mgDl, trendArrow = trend),
                    priority = selectedValueAndPriority.second
                )
            }
        }

        val events = ArrayList<ImportedSensorEvent>(4)
        if (stripRaw.isNotEmpty()) {
            parseGlucoseToMgDl(stripRaw, header.stripDetectedUnit)?.let { stripMgDl ->
                events.add(ImportedSensorEvent(ts, ImportedEventType.STRIP_GLUCOSE, stripMgDl.toDouble()))
            }
        }
        val rapidVal = parseDecimalInRange(rapidRaw, minExclusive = 0.0, maxInclusive = 150.0)
        if (rapidVal != null) {
            events.add(ImportedSensorEvent(ts, ImportedEventType.RAPID_INSULIN, rapidVal))
        } else if (isTruthyFlag(nonNumRapidRaw)) {
            events.add(ImportedSensorEvent(ts, ImportedEventType.RAPID_INSULIN, null, "Insulina rapida (non numerica)"))
        }

        val basalVal = parseDecimalInRange(basalRaw, minExclusive = 0.0, maxInclusive = 200.0)
        if (basalVal != null) {
            events.add(ImportedSensorEvent(ts, ImportedEventType.BASAL_INSULIN, basalVal))
        } else if (isTruthyFlag(nonNumBasalRaw)) {
            events.add(ImportedSensorEvent(ts, ImportedEventType.BASAL_INSULIN, null, "Insulina basale (non numerica)"))
        }

        val carbsVal = parseDecimalInRange(carbsRaw, minExclusive = 0.0, maxInclusive = 600.0)
        if (carbsVal != null) {
            events.add(ImportedSensorEvent(ts, ImportedEventType.CARBS, carbsVal))
        } else {
            val servingsVal = parseDecimalInRange(carbsServingsRaw, minExclusive = 0.0, maxInclusive = 40.0)
            if (servingsVal != null) {
                events.add(ImportedSensorEvent(ts, ImportedEventType.CARBS, null, "$servingsVal porzioni"))
            } else if (isTruthyFlag(nonNumFoodRaw)) {
                events.add(ImportedSensorEvent(ts, ImportedEventType.CARBS, null, "Pasto (non numerico)"))
            }
        }

        if (notesRaw.isNotEmpty()) {
            events.add(ImportedSensorEvent(ts, ImportedEventType.NOTE, null, notesRaw.take(300)))
        }
        val ketonesVal = parseDecimalInRange(ketonesRaw, minInclusive = 0.0, maxInclusive = 20.0)
        if (ketonesVal != null) {
            events.add(ImportedSensorEvent(ts, ImportedEventType.KETONES, ketonesVal))
        }

        return FullRowParseResult(glucoseOutcome, events)
    }

    private fun isTruthyFlag(raw: String): Boolean {
        val cleaned = raw.trim().trim('"').lowercase(Locale.ROOT)
        if (cleaned.isEmpty() || cleaned == "0" || cleaned == "no" || cleaned == "false" || cleaned == "-") {
            return false
        }
        return cleaned == "1" || cleaned == "si" || cleaned == "sì" || cleaned == "yes" || cleaned == "true" || cleaned.length > 1
    }

    private fun parseDecimalInRange(
        raw: String,
        minInclusive: Double? = null,
        minExclusive: Double? = null,
        maxInclusive: Double
    ): Double? {
        val normalized = raw.trim().trim('"').replace(",", ".")
        if (normalized.isEmpty()) return null
        val v = normalized.toDoubleOrNull() ?: return null
        if (v.isNaN() || v.isInfinite()) return null
        if (minInclusive != null && v < minInclusive) return null
        if (minExclusive != null && v <= minExclusive) return null
        if (v > maxInclusive) return null
        return v
    }

    private fun parseGlucoseToMgDl(raw: String, unit: DetectedGlucoseUnit): Int? {
        val normalized = raw.trim().trim('"').replace(",", ".")
        if (normalized.isEmpty()) return null
        val numeric = normalized.toDoubleOrNull() ?: return null
        val mgDl = when (unit) {
            DetectedGlucoseUnit.MMOL_L -> (numeric * MMOL_TO_MGDL_FACTOR).roundToInt()
            DetectedGlucoseUnit.MG_DL -> numeric.roundToInt()
        }
        return mgDl.takeIf { it in 20..600 }
    }

    private data class JsonParseStats(
        val readings: List<SensorReading>,
        val totalItems: Int,
        val invalidDateRows: Int,
        val invalidValueRows: Int,
        val duplicateTimestamps: Int
    )

    private fun parseJsonWithStats(raw: String): JsonParseStats {
        val trimmed = raw.trim().removePrefix("\uFEFF")
        val arrayRaw = if (trimmed.startsWith("[")) "{\"items\":$trimmed}" else trimmed
        val root = MiniJson.parseObject(arrayRaw)
        val arr = root.optArray("readings") ?: root.optArray("items") ?: emptyList()
        val dateParsers = DateParsers()
        val map = LinkedHashMap<Long, SensorReading>()
        var invalidDate = 0
        var invalidValue = 0
        var duplicates = 0

        for (item in arr) {
            @Suppress("UNCHECKED_CAST")
            val obj = item as? Map<String, Any?> ?: continue
            val mgDl = obj.optInt("glucoseMgDl", -1).takeIf { it in 20..600 }
                ?: obj.optInt("sgv", -1).takeIf { it in 20..600 }
            if (mgDl == null) {
                invalidValue++
                continue
            }
            val rawDate = obj.optLong("timestampMillis", -1L).takeIf { it > 0L }
                ?: obj.optLong("date", -1L).takeIf { it > 0L }
            val ts = when {
                rawDate != null && rawDate in 1_000_000_000L..9_999_999_999L -> rawDate * 1000L
                rawDate != null && rawDate in MIN_VALID_EPOCH_MS..MAX_VALID_EPOCH_MS -> rawDate
                else -> dateParsers.parse(obj.optString("timestamp"))
                    ?: dateParsers.parse(obj.optString("dateString"))
            }
            if (ts == null) {
                invalidDate++
                continue
            }
            val trend = normalizeTrend(obj.optString("trend").ifBlank { obj.optString("direction") })
            if (map.containsKey(ts)) {
                duplicates++
            }
            map[ts] = SensorReading(timestampMillis = ts, glucoseMgDl = mgDl, trendArrow = trend)
        }
        return JsonParseStats(
            readings = map.values.toList(),
            totalItems = arr.size,
            invalidDateRows = invalidDate,
            invalidValueRows = invalidValue,
            duplicateTimestamps = duplicates
        )
    }

    internal fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = ArrayList<String>(24)
        val sb = StringBuilder(32)
        var inQuotes = false
        var i = 0
        val len = line.length
        while (i < len) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < len && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    result.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }

    fun formatDateRangeIt(firstTs: Long?, lastTs: Long?): String {
        if (firstTs == null || lastTs == null) return "—"
        val fmt = SimpleDateFormat("dd/MM/yyyy", Locale.ITALY)
        return "${fmt.format(Date(firstTs))} – ${fmt.format(Date(lastTs))}"
    }

    fun encodeCompact(readings: List<SensorReading>, maxReadings: Int = MAX_CONFIGURABLE_READINGS): String {
        val list = readings.sortedByDescending { it.timestampMillis }.take(maxReadings.coerceIn(1, MAX_CONFIGURABLE_READINGS))
        val sb = StringBuilder(list.size * 24)
        for (r in list) {
            sb.append(r.timestampMillis)
            sb.append(',')
            sb.append(r.glucoseMgDl)
            sb.append(',')
            sb.append(r.trendArrow.ifBlank { "→" })
            sb.append('\n')
        }
        return sb.toString()
    }

    fun decodeCompact(reader: BufferedReader, maxReadings: Int = MAX_CONFIGURABLE_READINGS): List<SensorReading> {
        val safeMax = maxReadings.coerceIn(1, MAX_CONFIGURABLE_READINGS)
        val out = ArrayList<SensorReading>()
        var line: String?
        while (reader.readLine().also { line = it } != null && out.size < safeMax) {
            val parts = line!!.split(',')
            if (parts.size < 2) continue
            val ts = parts[0].toLongOrNull()?.takeIf { it > 0L } ?: continue
            val mgDl = parts[1].toIntOrNull()?.takeIf { it in 20..600 } ?: continue
            val arrow = parts.getOrNull(2)?.ifBlank { "→" } ?: "→"
            out.add(SensorReading(ts, mgDl, arrow))
        }
        return out.sortedByDescending { it.timestampMillis }
    }

    fun encode(readings: List<SensorReading>, maxReadings: Int = DEFAULT_MAX_STORED_READINGS): String {
        val list = readings.sortedByDescending { it.timestampMillis }.take(maxReadings.coerceIn(1, MAX_CONFIGURABLE_READINGS)).map { r ->
            linkedMapOf<String, Any?>(
                "ts" to r.timestampMillis,
                "mgDl" to r.glucoseMgDl,
                "arrow" to r.trendArrow
            )
        }
        return MiniJson.encode(linkedMapOf("readings" to list))
    }

    fun decode(raw: String?, maxReadings: Int = MAX_CONFIGURABLE_READINGS): List<SensorReading> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val root = MiniJson.parseObject(raw)
            val arr = root.optArray("readings") ?: return emptyList()
            arr.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val obj = item as? Map<String, Any?> ?: return@mapNotNull null
                val ts = obj.optLong("ts", -1L).takeIf { it > 0L } ?: return@mapNotNull null
                val mgDl = obj.optInt("mgDl", -1).takeIf { it in 20..600 } ?: return@mapNotNull null
                val arrow = obj.optString("arrow", "→").ifBlank { "→" }
                SensorReading(ts, mgDl, arrow)
            }.sortedByDescending { it.timestampMillis }.take(maxReadings.coerceIn(1, MAX_CONFIGURABLE_READINGS))
        }.getOrDefault(emptyList())
    }
}
