package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

enum class PatternCategory(val labelIt: String) {
    NOCTURNAL_DROP("Discese notturne"),
    REPEATED_POST_MEAL_HIGH("Post-pasto alto ripetuto"),
    HYPO_AFTER_HIGH_IOB_CORRECTION("Ipo dopo correzione con IOB elevata"),
    SPORT_ALCOHOL_EFFECT("Effetto sport / alcol")
}

data class DetectedPattern(
    val id: String,
    val category: PatternCategory,
    val periodDays: Int,
    val eventCount: Int,
    val title: String,
    val observationText: String,
    val supportingItems: List<String>,
    val timeWindowLabel: String? = null
)

object PatternAnalyzer {
    private const val MILLIS_PER_DAY = 86_400_000L

    fun analyze(
        sensorReadings: List<SensorReading>,
        importedEvents: List<ImportedSensorEvent>,
        mealLogs: List<MealLogEntity>,
        settings: TherapySettings,
        periodDays: Int = 90,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): List<DetectedPattern> {
        val safePeriod = periodDays.coerceIn(7, 365)
        val anchorMillis = computeEffectiveAnchor(sensorReadings, mealLogs, nowMillis)
        val cutoffMillis = anchorMillis - safePeriod.toLong() * MILLIS_PER_DAY

        val readingsInPeriod = sensorReadings
            .filter { it.timestampMillis in cutoffMillis..anchorMillis }
            .sortedBy { it.timestampMillis }
        val logsInPeriod = mealLogs
            .filter { it.timestampMillis in cutoffMillis..anchorMillis }
            .sortedBy { it.timestampMillis }
        val eventsInPeriod = importedEvents
            .filter { it.timestampMillis in cutoffMillis..anchorMillis }
            .sortedBy { it.timestampMillis }

        val patterns = mutableListOf<DetectedPattern>()
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.ITALY).apply { this.timeZone = timeZone }

        detectNocturnalDrops(readingsInPeriod, safePeriod, timeZone, fmt, patterns)
        detectRepeatedPostMealHighs(logsInPeriod, readingsInPeriod, safePeriod, fmt, patterns)
        detectHypoAfterHighIobCorrection(logsInPeriod, mealLogs, readingsInPeriod, settings, safePeriod, fmt, patterns)
        detectSportAndAlcoholEffects(logsInPeriod, eventsInPeriod, readingsInPeriod, safePeriod, fmt, patterns)

        return patterns
    }

    private fun computeEffectiveAnchor(
        readings: List<SensorReading>,
        logs: List<MealLogEntity>,
        nowMillis: Long
    ): Long {
        val maxTs = listOfNotNull(
            readings.maxOfOrNull { it.timestampMillis },
            logs.maxOfOrNull { it.timestampMillis }
        ).maxOrNull() ?: return nowMillis
        return SensorImportParser.chooseAnchorMillis(maxTs, nowMillis)
    }

    private fun detectNocturnalDrops(
        readingsAsc: List<SensorReading>,
        periodDays: Int,
        timeZone: TimeZone,
        fmt: SimpleDateFormat,
        out: MutableList<DetectedPattern>
    ) {
        if (readingsAsc.isEmpty()) return
        val cal = Calendar.getInstance(timeZone)
        val earlyNightEvents = LinkedHashMap<String, String>() // dayKey -> description
        val lateNightEvents = LinkedHashMap<String, String>()

        for (i in readingsAsc.indices) {
            val r = readingsAsc[i]
            cal.timeInMillis = r.timestampMillis
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            if (hour !in 0..5) continue

            val windowMap = if (hour < 3) earlyNightEvents else lateNightEvents
            val dayKey = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
            if (windowMap.containsKey(dayKey)) continue

            // Check hypo <70 OR steep drop >= 40 mg/dL within <= 2h reaching <85 mg/dL
            val isLow = r.glucoseMgDl < 70
            var dropFrom = -1
            if (!isLow && r.glucoseMgDl < 85) {
                for (j in i - 1 downTo 0) {
                    val prev = readingsAsc[j]
                    if (r.timestampMillis - prev.timestampMillis > 2 * 3_600_000L) break
                    if (prev.glucoseMgDl - r.glucoseMgDl >= 40) {
                        dropFrom = prev.glucoseMgDl
                        break
                    }
                }
            }
            if (isLow) {
                windowMap[dayKey] = "${fmt.format(Date(r.timestampMillis))}: ${r.glucoseMgDl} mg/dL"
            } else if (dropFrom > 0) {
                windowMap[dayKey] = "${fmt.format(Date(r.timestampMillis))}: discesa da $dropFrom a ${r.glucoseMgDl} mg/dL"
            }
        }

        if (earlyNightEvents.size >= 2) {
            out.add(
                DetectedPattern(
                    id = "nocturnal_00_03_${periodDays}d",
                    category = PatternCategory.NOCTURNAL_DROP,
                    periodDays = periodDays,
                    eventCount = earlyNightEvents.size,
                    title = "Discese notturne nella fascia 00:00–03:00",
                    observationText = "Osservazione dai tuoi dati: rilevate ${earlyNightEvents.size} discese notturne nella fascia 00:00–03:00 negli ultimi $periodDays giorni. Valuta questo andamento con il diabetologo.",
                    supportingItems = earlyNightEvents.values.take(5),
                    timeWindowLabel = "00:00–03:00"
                )
            )
        }
        if (lateNightEvents.size >= 2) {
            out.add(
                DetectedPattern(
                    id = "nocturnal_03_06_${periodDays}d",
                    category = PatternCategory.NOCTURNAL_DROP,
                    periodDays = periodDays,
                    eventCount = lateNightEvents.size,
                    title = "Discese notturne nella fascia 03:00–06:00",
                    observationText = "Osservazione dai tuoi dati: rilevate ${lateNightEvents.size} discese notturne nella fascia 03:00–06:00 negli ultimi $periodDays giorni. Valuta questo andamento con il diabetologo.",
                    supportingItems = lateNightEvents.values.take(5),
                    timeWindowLabel = "03:00–06:00"
                )
            )
        }
    }

    private fun detectRepeatedPostMealHighs(
        logsAsc: List<MealLogEntity>,
        readingsAsc: List<SensorReading>,
        periodDays: Int,
        fmt: SimpleDateFormat,
        out: MutableList<DetectedPattern>
    ) {
        if (logsAsc.isEmpty()) return
        val groupedHighs = LinkedHashMap<String, MutableList<Pair<String, String>>>()
        val groupTotals = HashMap<String, Int>()

        for (log in logsAsc) {
            if (log.isHypoEvent || log.estimatedCarbsGrams <= 0) continue
            val groupKey = normalizeFoodGroupKey(log.title)
            if (groupKey.isBlank()) continue
            groupTotals[groupKey] = (groupTotals[groupKey] ?: 0) + 1

            val postGlucose = log.postMealGlucose2hMgDl
                ?: findNearestSensorGlucose(readingsAsc, log.timestampMillis + 2 * 3_600_000L, windowHalfWidthMs = 35 * 60_000L)
            if (postGlucose != null && postGlucose >= 180) {
                val list = groupedHighs.getOrPut(groupKey) { mutableListOf() }
                val label = log.title.trim().take(40)
                list.add(label to "${fmt.format(Date(log.timestampMillis))} ($label, ${log.estimatedCarbsGrams}g CHO): post-pasto $postGlucose mg/dL")
            }
        }

        groupedHighs.forEach { (key, highItems) ->
            if (highItems.size >= 2) {
                val totalForGroup = groupTotals[key] ?: highItems.size
                val displayName = highItems.first().first.replaceFirstChar { it.uppercase() }
                out.add(
                    DetectedPattern(
                        id = "post_meal_high_${key}_${periodDays}d",
                        category = PatternCategory.REPEATED_POST_MEAL_HIGH,
                        periodDays = periodDays,
                        eventCount = highItems.size,
                        title = "Post-pasto alto ripetuto: $displayName",
                        observationText = "Osservazione dai tuoi dati: dopo \"$displayName\" la glicemia a ~2h è risultata ≥ 180 mg/dL in ${highItems.size} episodi su $totalForGroup negli ultimi $periodDays giorni. Valuta questo schema con il diabetologo.",
                        supportingItems = highItems.map { it.second }.take(5)
                    )
                )
            }
        }
    }

    private fun detectHypoAfterHighIobCorrection(
        logsInPeriodAsc: List<MealLogEntity>,
        allLogs: List<MealLogEntity>,
        readingsAsc: List<SensorReading>,
        settings: TherapySettings,
        periodDays: Int,
        fmt: SimpleDateFormat,
        out: MutableList<DetectedPattern>
    ) {
        val corrections = logsInPeriodAsc.filter {
            !it.isHypoEvent && it.category == DoseCategory.CORRECTION && it.insulinUnits > 0.0
        }
        if (corrections.isEmpty()) return

        val thresholdIob = settings.antiStackingIobThresholdUnits.coerceAtLeast(0.5)
        val matched = mutableListOf<String>()

        for (corr in corrections) {
            val beforeLogs = allLogs.filter { it.timestampMillis < corr.timestampMillis }
            val iobBefore = ActiveInsulinCalculator.calculateSummary(
                logs = beforeLogs,
                nowMillis = corr.timestampMillis,
                durationHours = settings.insulinDurationHours
            ).totalActiveUnits
            if (iobBefore < thresholdIob) continue

            val hypoDeadline = corr.timestampMillis + 3 * 3_600_000L
            val hypoFromLogs = allLogs.firstOrNull {
                it.timestampMillis in (corr.timestampMillis + 1)..hypoDeadline &&
                    (it.isHypoEvent || (it.glucoseMgDl != null && it.glucoseMgDl < 70))
            }
            val hypoFromSensor = readingsAsc.firstOrNull {
                it.timestampMillis in (corr.timestampMillis + 1)..hypoDeadline && it.glucoseMgDl < 70
            }
            val hypoVal = hypoFromLogs?.glucoseMgDl ?: hypoFromSensor?.glucoseMgDl
            if (hypoVal != null || hypoFromLogs != null) {
                val iobFormatted = String.format(Locale.US, "%.1f", iobBefore)
                val valStr = hypoVal?.let { "$it mg/dL" } ?: "episodio ipo"
                matched.add("${fmt.format(Date(corr.timestampMillis))}: correzione ${corr.insulinUnits} U con IOB $iobFormatted U → $valStr entro 3h")
            }
        }

        if (matched.size >= 2) {
            out.add(
                DetectedPattern(
                    id = "hypo_high_iob_corr_${periodDays}d",
                    category = PatternCategory.HYPO_AFTER_HIGH_IOB_CORRECTION,
                    periodDays = periodDays,
                    eventCount = matched.size,
                    title = "Ipo dopo correzioni con IOB elevata",
                    observationText = "Osservazione dai tuoi dati: in ${matched.size} occasioni negli ultimi $periodDays giorni si è verificata un'ipoglicemia entro 3h da una correzione effettuata con insulina attiva ≥ ${thresholdIob} U. Confrontati con il diabetologo.",
                    supportingItems = matched.take(5)
                )
            )
        }
    }

    private fun detectSportAndAlcoholEffects(
        logsAsc: List<MealLogEntity>,
        eventsAsc: List<ImportedSensorEvent>,
        readingsAsc: List<SensorReading>,
        periodDays: Int,
        fmt: SimpleDateFormat,
        out: MutableList<DetectedPattern>
    ) {
        val baselineAvg = logsAsc.mapNotNull { it.postMealGlucose2hMgDl }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.roundToInt()
            ?: readingsAsc.takeIf { it.isNotEmpty() }?.map { it.glucoseMgDl }?.average()?.roundToInt()

        val sportSamples = mutableListOf<Pair<Int, String>>()
        val alcoholSamples = mutableListOf<Pair<Int, String>>()

        for (log in logsAsc) {
            val tags = StructuredMealNote.parse(log.structuredNotes)
            val noteLow = log.note.lowercase(Locale.ROOT)
            val isSport = StructuredMealNote.SPORT in tags || containsAnyKeyword(noteLow, SPORT_KEYWORDS)
            val isAlcohol = StructuredMealNote.ALCOL in tags || containsAnyKeyword(noteLow, ALCOHOL_KEYWORDS)
            if (!isSport && !isAlcohol) continue

            val followUp = log.postMealGlucose2hMgDl
                ?: findNearestSensorGlucose(readingsAsc, log.timestampMillis + 2 * 3_600_000L, 45 * 60_000L)
                ?: log.glucoseMgDl
                ?: continue
            val desc = "${fmt.format(Date(log.timestampMillis))} (${log.title}): ${followUp} mg/dL"
            if (isSport) sportSamples.add(followUp to desc)
            if (isAlcohol) alcoholSamples.add(followUp to desc)
        }

        // Also check imported CSV notes containing sport/alcohol keywords
        for (ev in eventsAsc) {
            if (ev.type != ImportedEventType.NOTE) continue
            val noteLow = ev.textValue.lowercase(Locale.ROOT)
            val isSport = containsAnyKeyword(noteLow, SPORT_KEYWORDS)
            val isAlcohol = containsAnyKeyword(noteLow, ALCOHOL_KEYWORDS)
            if (!isSport && !isAlcohol) continue

            val followUp = findMinOrNearestPostGlucose(readingsAsc, ev.timestampMillis) ?: continue
            val desc = "${fmt.format(Date(ev.timestampMillis))} (nota \"${ev.textValue.take(28)}\"): $followUp mg/dL entro 4h"
            if (isSport) sportSamples.add(followUp to desc)
            if (isAlcohol) alcoholSamples.add(followUp to desc)
        }

        if (sportSamples.size >= 2) {
            val avg = sportSamples.map { it.first }.average().roundToInt()
            val lows = sportSamples.count { it.first < 70 }
            val baselineNote = baselineAvg?.let { " (media generale periodica: $it mg/dL)" }.orEmpty()
            val lowNote = if (lows > 0) ", con $lows valori < 70 mg/dL" else ""
            out.add(
                DetectedPattern(
                    id = "sport_effect_${periodDays}d",
                    category = PatternCategory.SPORT_ALCOHOL_EFFECT,
                    periodDays = periodDays,
                    eventCount = sportSamples.size,
                    title = "Andamento glicemico associato a Sport",
                    observationText = "Osservazione dai tuoi dati: nei ${sportSamples.size} eventi con nota Sport negli ultimi $periodDays giorni la glicemia successiva media è stata $avg mg/dL$baselineNote$lowNote. Valuta questo andamento con il diabetologo.",
                    supportingItems = sportSamples.map { it.second }.take(5)
                )
            )
        }

        if (alcoholSamples.size >= 2) {
            val avg = alcoholSamples.map { it.first }.average().roundToInt()
            val lows = alcoholSamples.count { it.first < 70 }
            val baselineNote = baselineAvg?.let { " (media generale periodica: $it mg/dL)" }.orEmpty()
            val lowNote = if (lows > 0) ", con $lows valori < 70 mg/dL" else ""
            out.add(
                DetectedPattern(
                    id = "alcohol_effect_${periodDays}d",
                    category = PatternCategory.SPORT_ALCOHOL_EFFECT,
                    periodDays = periodDays,
                    eventCount = alcoholSamples.size,
                    title = "Andamento glicemico associato ad Alcol",
                    observationText = "Osservazione dai tuoi dati: nei ${alcoholSamples.size} eventi con nota Alcol negli ultimi $periodDays giorni la glicemia successiva media è stata $avg mg/dL$baselineNote$lowNote. Valuta questo andamento con il diabetologo.",
                    supportingItems = alcoholSamples.map { it.second }.take(5)
                )
            )
        }
    }

    private fun normalizeFoodGroupKey(title: String): String {
        val stopWords = setOf("con", "al", "alla", "alle", "ai", "di", "del", "della", "e", "ed", "in", "su", "sul", "serale", "pranzo", "cena", "colazione")
        val tokens = title.lowercase(Locale.ROOT)
            .replace(Regex("[^a-zàèéìòù0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in stopWords }
        return tokens.firstOrNull().orEmpty()
    }

    private fun findNearestSensorGlucose(
        readingsAsc: List<SensorReading>,
        targetTs: Long,
        windowHalfWidthMs: Long
    ): Int? {
        var best: SensorReading? = null
        var bestDist = Long.MAX_VALUE
        for (r in readingsAsc) {
            val dist = kotlin.math.abs(r.timestampMillis - targetTs)
            if (dist <= windowHalfWidthMs && dist < bestDist) {
                bestDist = dist
                best = r
            }
        }
        return best?.glucoseMgDl
    }

    private fun findMinOrNearestPostGlucose(
        readingsAsc: List<SensorReading>,
        startTs: Long
    ): Int? {
        val window = readingsAsc.filter {
            it.timestampMillis in (startTs + 15 * 60_000L)..(startTs + 4 * 3_600_000L)
        }
        if (window.isEmpty()) return null
        return window.minOf { it.glucoseMgDl }
    }

    private fun containsAnyKeyword(text: String, keywords: List<String>): Boolean =
        keywords.any { text.contains(it) }

    private val SPORT_KEYWORDS = listOf("sport", "corsa", "palestra", "bici", "nuoto", "calcio", "camminat", "allenament", "run", "gym")
    private val ALCOHOL_KEYWORDS = listOf("alcol", "birra", "vino", "spritz", "aperitiv", "cocktail", "amaro", "wine", "beer", "alcohol")
}
