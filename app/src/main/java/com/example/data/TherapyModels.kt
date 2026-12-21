package com.example.data

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

enum class GlucoseUnit(val unitLabel: String) {
    MG_DL("mg/dL"),
    MMOL_L("mmol/L")
}

enum class PenRoundingStep(val step: Double, val labelIt: String) {
    HALF(0.5, "0.5 U"),
    ONE(1.0, "1.0 U")
}

enum class DoseCategory(val labelIt: String, val shortLabel: String) {
    MEAL_BOLUS("Bolo Pasto", "Bolo"),
    CORRECTION("Correzione", "Correzione"),
    BASAL("Basale (Lenta)", "Basale"),
    MEAL_ONLY("Solo Pasto / Nota", "Pasto")
}

enum class BolusDeliveryMode(val labelIt: String) {
    PEN("Penna"),
    PUMP("Microinfusore")
}

enum class SecondPartStatus(val labelIt: String) {
    NOT_APPLICABLE("Non prevista"),
    PENDING("In attesa seconda parte"),
    DONE("Somministrata"),
    SNOOZED("Rimandata 15 min"),
    SKIPPED("Saltata"),
    EXPIRED("Promemoria scaduto senza risposta")
}

enum class SecondPartAction {
    MARK_DONE,
    SNOOZE_15M,
    SKIP
}

data class ExtendedBolusPreset(
    val id: String,
    val label: String,
    val immediatePercent: Int,
    val durationHours: Int,
    val isBuiltIn: Boolean = false
)

object ExtendedBolusPresets {
    const val MAX_CUSTOM_PRESETS = 12
    val ALLOWED_DURATIONS = listOf(1, 2, 3)
    val QUICK_PERCENTS = listOf(50, 60, 70)

    val BUILT_IN: List<ExtendedBolusPreset> = listOf(
        ExtendedBolusPreset(
            id = "builtin_pizza",
            label = "Pizza",
            immediatePercent = 50,
            durationHours = 3,
            isBuiltIn = true
        ),
        ExtendedBolusPreset(
            id = "builtin_pasto_grasso",
            label = "Pasto grasso",
            immediatePercent = 60,
            durationHours = 2,
            isBuiltIn = true
        ),
        ExtendedBolusPreset(
            id = "builtin_pasto_lento",
            label = "Pasto lento",
            immediatePercent = 70,
            durationHours = 2,
            isBuiltIn = true
        )
    )
}

data class ExtendedBolusSplit(
    val approvedTotalUnits: Double,
    val immediatePercent: Int,
    val immediateUnits: Double,
    val extendedUnits: Double,
    val durationHours: Int,
    val scheduledSecondPartAtMillis: Long
) {
    val sumMatchesTotal: Boolean
        get() = abs((immediateUnits + extendedUnits) - approvedTotalUnits) < 0.0001
}

data class SecondPartEvent(
    val status: SecondPartStatus,
    val timestampMillis: Long,
    val note: String = ""
)

data class CarbUncertaintyRange(
    val minGrams: Int,
    val maxGrams: Int,
    val marginPercent: Int
) {
    fun formatIt(): String = "$minGrams–$maxGrams g (±$marginPercent%)"
}

data class SimilarMealHistoryItem(
    val entry: MealLogEntity,
    val postMealGlucoseMgDl: Int,
    val minutesAfterMeal: Int?,
    val similarityScore: Double
)

data class CarbRatioSchedule(
    val id: String = "",
    val label: String,
    val startMinutes: Int,
    val endMinutes: Int,
    val carbRatioGramsPerUnit: Double,
    val correctionFactorMgDlPerUnit: Double? = null,
    val targetGlucoseMgDl: Int? = null
) {
    fun containsMinute(minuteOfDay: Int): Boolean {
        val normalized = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val start = startMinutes.coerceIn(0, MINUTES_PER_DAY - 1)
        val end = endMinutes.coerceIn(0, MINUTES_PER_DAY - 1)
        if (start == end) return false
        return if (start < end) {
            normalized in start until end
        } else {
            normalized >= start || normalized < end
        }
    }

    fun durationMinutes(): Int {
        val start = startMinutes.coerceIn(0, MINUTES_PER_DAY - 1)
        val end = endMinutes.coerceIn(0, MINUTES_PER_DAY - 1)
        return when {
            start == end -> MINUTES_PER_DAY
            end > start -> end - start
            else -> (MINUTES_PER_DAY - start) + end
        }
    }

    fun formatTimeRange(): String = "${formatMinutes(startMinutes)} – ${formatMinutes(endMinutes)}"

    companion object {
        const val MINUTES_PER_DAY = 24 * 60
        const val MAX_SCHEDULES = 12

        fun formatMinutes(minutes: Int): String {
            val normalized = ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
            val hour = normalized / 60
            val minute = normalized % 60
            return String.format(Locale.US, "%02d:%02d", hour, minute)
        }
    }
}

object CarbRatioPresets {
    fun standardDaySchedules(
        baseRatio: Double,
        baseCorrectionFactor: Double? = null,
        baseTargetGlucose: Int? = null
    ): List<CarbRatioSchedule> {
        val safeRatio = baseRatio.coerceIn(1.0, 100.0)
        val safeIsf = baseCorrectionFactor?.coerceIn(5.0, 250.0)
        val safeTarget = baseTargetGlucose?.coerceIn(70, 200)
        return listOf(
            CarbRatioSchedule(
                id = "preset_colazione",
                label = "Colazione",
                startMinutes = 6 * 60,
                endMinutes = 11 * 60,
                carbRatioGramsPerUnit = safeRatio,
                correctionFactorMgDlPerUnit = safeIsf,
                targetGlucoseMgDl = safeTarget
            ),
            CarbRatioSchedule(
                id = "preset_pranzo",
                label = "Pranzo",
                startMinutes = 11 * 60,
                endMinutes = 16 * 60,
                carbRatioGramsPerUnit = safeRatio,
                correctionFactorMgDlPerUnit = safeIsf,
                targetGlucoseMgDl = safeTarget
            ),
            CarbRatioSchedule(
                id = "preset_cena",
                label = "Cena",
                startMinutes = 16 * 60,
                endMinutes = 23 * 60,
                carbRatioGramsPerUnit = safeRatio,
                correctionFactorMgDlPerUnit = safeIsf,
                targetGlucoseMgDl = safeTarget
            ),
            CarbRatioSchedule(
                id = "preset_notte",
                label = "Notte",
                startMinutes = 23 * 60,
                endMinutes = 6 * 60,
                carbRatioGramsPerUnit = safeRatio,
                correctionFactorMgDlPerUnit = safeIsf,
                targetGlucoseMgDl = safeTarget
            )
        )
    }
}

data class TherapySettings(
    val glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    val carbRatioGramsPerUnit: Double = 10.0,
    val correctionFactorMgDlPerUnit: Double = 50.0,
    val targetGlucoseMgDl: Int = 110,
    val roundingStep: PenRoundingStep = PenRoundingStep.HALF,
    val insulinDurationHours: Int = 5,
    val carbRatioSchedules: List<CarbRatioSchedule> = emptyList(),
    val useInsulinPump: Boolean = false,
    val highDoseConfirmationThresholdUnits: Double = 10.0,
    val antiStackingIobThresholdUnits: Double = 1.5,
    val enableTwoHourGlucoseReminder: Boolean = true,
    val extendedBolusPresets: List<ExtendedBolusPreset> = emptyList()
) {
    val activeDeliveryMode: BolusDeliveryMode
        get() = if (useInsulinPump) BolusDeliveryMode.PUMP else BolusDeliveryMode.PEN

    fun allExtendedBolusPresets(): List<ExtendedBolusPreset> =
        ExtendedBolusPresets.BUILT_IN + extendedBolusPresets.filter { !it.isBuiltIn }

    fun resolveActiveScheduleForTimestamp(
        timestampMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): CarbRatioSchedule? {
        if (carbRatioSchedules.isEmpty()) return null
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = timestampMillis }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return carbRatioSchedules
            .filter { it.carbRatioGramsPerUnit in 1.0..100.0 && it.containsMinute(minuteOfDay) }
            .minByOrNull { it.durationMinutes() }
    }

    fun resolveCarbRatioForTimestamp(
        timestampMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Double {
        val active = resolveActiveScheduleForTimestamp(timestampMillis, timeZone)
        return (active?.carbRatioGramsPerUnit ?: carbRatioGramsPerUnit).coerceIn(1.0, 100.0)
    }

    fun resolveCorrectionFactorForTimestamp(
        timestampMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Double {
        val active = resolveActiveScheduleForTimestamp(timestampMillis, timeZone)
        return (active?.correctionFactorMgDlPerUnit ?: correctionFactorMgDlPerUnit).coerceIn(5.0, 250.0)
    }

    fun resolveTargetGlucoseForTimestamp(
        timestampMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Int {
        val active = resolveActiveScheduleForTimestamp(timestampMillis, timeZone)
        return (active?.targetGlucoseMgDl ?: targetGlucoseMgDl).coerceIn(70, 200)
    }
}

data class ReferenceBolusEstimate(
    val mealUnits: Double,
    val correctionUnits: Double,
    val totalRoundedUnits: Double
)

object BolusCalculator {
    const val HYPOGLYCEMIA_THRESHOLD_MG_DL = 70

    fun mgDlToMmol(mgDl: Int): Double = mgDl / 18.0182

    fun mmolToMgDl(mmol: Double): Int = (mmol * 18.0182).roundToInt()

    fun formatGlucose(mgDl: Int, unit: GlucoseUnit): String = when (unit) {
        GlucoseUnit.MG_DL -> "$mgDl mg/dL"
        GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f mmol/L", mgDlToMmol(mgDl))
    }

    fun parseGlucoseInputToMgDl(raw: String, unit: GlucoseUnit): Int? {
        val clean = raw.trim().replace(',', '.')
        if (clean.isEmpty()) return null
        val numeric = clean.toDoubleOrNull() ?: return null
        val mgDl = when (unit) {
            GlucoseUnit.MG_DL -> numeric.roundToInt()
            GlucoseUnit.MMOL_L -> mmolToMgDl(numeric)
        }
        return mgDl.takeIf { it in 20..600 }
    }

    fun roundDose(rawUnits: Double, step: PenRoundingStep): Double {
        if (rawUnits <= 0.0 || rawUnits.isNaN()) return 0.0
        val factor = 1.0 / step.step
        val rounded = (rawUnits * factor).roundToInt() / factor
        return ((rounded * 100.0).roundToInt() / 100.0).coerceAtLeast(0.0)
    }

    fun isHypoglycemia(currentGlucoseMgDl: Int?): Boolean =
        currentGlucoseMgDl != null && currentGlucoseMgDl < HYPOGLYCEMIA_THRESHOLD_MG_DL

    fun isBelowTarget(
        currentGlucoseMgDl: Int?,
        settings: TherapySettings,
        timestampMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        if (currentGlucoseMgDl == null) return false
        return currentGlucoseMgDl < settings.resolveTargetGlucoseForTimestamp(timestampMillis, timeZone)
    }

    fun computeCarbUncertaintyRange(
        totalCarbsGrams: Int,
        confidenceLabel: String
    ): CarbUncertaintyRange {
        val safeCarbs = totalCarbsGrams.coerceAtLeast(0)
        val marginPct = when (confidenceLabel.trim().lowercase(Locale.ROOT)) {
            "alta" -> 10
            "bassa" -> 25
            else -> 15
        }
        if (safeCarbs == 0) {
            return CarbUncertaintyRange(0, 0, marginPct)
        }
        val delta = max(2, (safeCarbs * marginPct / 100.0).roundToInt())
        return CarbUncertaintyRange(
            minGrams = (safeCarbs - delta).coerceAtLeast(0),
            maxGrams = safeCarbs + delta,
            marginPercent = marginPct
        )
    }

    fun calculateReference(
        carbsGrams: Double,
        currentGlucoseMgDl: Int?,
        settings: TherapySettings,
        timestampMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): ReferenceBolusEstimate {
        val effectiveCarbRatio = settings.resolveCarbRatioForTimestamp(timestampMillis, timeZone)
        val effectiveIsf = settings.resolveCorrectionFactorForTimestamp(timestampMillis, timeZone)
        val effectiveTarget = settings.resolveTargetGlucoseForTimestamp(timestampMillis, timeZone)
        val mealU = if (carbsGrams > 0.0 && effectiveCarbRatio > 0.0) {
            carbsGrams / effectiveCarbRatio
        } else {
            0.0
        }
        // Strictly never add correction units when current glucose is at or below target
        val corrU = if (currentGlucoseMgDl != null &&
            currentGlucoseMgDl > effectiveTarget &&
            effectiveIsf > 0.0
        ) {
            (currentGlucoseMgDl - effectiveTarget) / effectiveIsf
        } else {
            0.0
        }
        val safeTotal = if (currentGlucoseMgDl != null && currentGlucoseMgDl < HYPOGLYCEMIA_THRESHOLD_MG_DL) {
            roundDose((mealU - 0.5).coerceAtLeast(0.0), settings.roundingStep)
        } else {
            roundDose(mealU + corrU, settings.roundingStep)
        }
        return ReferenceBolusEstimate(
            mealUnits = (mealU * 10.0).roundToInt() / 10.0,
            correctionUnits = (corrU * 10.0).roundToInt() / 10.0,
            totalRoundedUnits = safeTotal
        )
    }

    fun formatUnits(units: Double): String = String.format(Locale.US, "%.1f U", units)
}

object ExtendedBolusCalculator {
    /**
     * Splits [totalUnits] into immediate and extended parts rounded to [step].
     * Guarantees that `immediateUnits + extendedUnits == approvedTotalUnits` with zero unit loss or gain.
     */
    fun splitDose(
        totalUnits: Double,
        immediatePercent: Int,
        step: PenRoundingStep,
        durationHours: Int,
        startTimeMillis: Long = System.currentTimeMillis()
    ): ExtendedBolusSplit {
        val clampedDuration = durationHours.coerceIn(1, 3)
        val clampedPercent = immediatePercent.coerceIn(0, 100)
        val approvedTotal = BolusCalculator.roundDose(totalUnits.coerceAtLeast(0.0), step)
        val scheduledAt = startTimeMillis + clampedDuration * 3_600_000L

        if (approvedTotal <= 0.0) {
            return ExtendedBolusSplit(
                approvedTotalUnits = 0.0,
                immediatePercent = clampedPercent,
                immediateUnits = 0.0,
                extendedUnits = 0.0,
                durationHours = clampedDuration,
                scheduledSecondPartAtMillis = scheduledAt
            )
        }

        // Convert to integer step ticks so rounding is mathematically exact with no floating-point drift
        val stepTicksPerUnit = (1.0 / step.step).roundToInt().coerceAtLeast(1)
        val totalTicks = (approvedTotal * stepTicksPerUnit).roundToInt()
        val immediateTicks = ((totalTicks * clampedPercent) / 100.0).roundToInt().coerceIn(0, totalTicks)
        val extendedTicks = totalTicks - immediateTicks

        val immediateUnits = ((immediateTicks.toDouble() / stepTicksPerUnit) * 100.0).roundToInt() / 100.0
        val extendedUnits = ((extendedTicks.toDouble() / stepTicksPerUnit) * 100.0).roundToInt() / 100.0

        return ExtendedBolusSplit(
            approvedTotalUnits = approvedTotal,
            immediatePercent = clampedPercent,
            immediateUnits = immediateUnits,
            extendedUnits = extendedUnits,
            durationHours = clampedDuration,
            scheduledSecondPartAtMillis = scheduledAt
        )
    }
}

object SecondPartOutcomeHelper {
    const val SNOOZE_DURATION_MILLIS = 15 * 60_000L

    fun applyAction(
        entry: MealLogEntity,
        action: SecondPartAction,
        nowMillis: Long = System.currentTimeMillis()
    ): MealLogEntity {
        if (!entry.isExtendedBolus || entry.extendedUnits <= 0.0) return entry
        val timeFmt = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
        val timeStr = timeFmt.format(java.util.Date(nowMillis))
        return when (action) {
            SecondPartAction.MARK_DONE -> {
                val eventLabel = "Fatto alle $timeStr"
                entry.copy(
                    secondPartStatus = SecondPartStatus.DONE,
                    secondPartActionAtMillis = nowMillis,
                    secondPartLog = appendEvent(entry.secondPartLog, eventLabel)
                )
            }
            SecondPartAction.SNOOZE_15M -> {
                val newScheduled = nowMillis + SNOOZE_DURATION_MILLIS
                val nextStr = timeFmt.format(java.util.Date(newScheduled))
                val eventLabel = "Rimandata 15m alle $timeStr (nuovo orario $nextStr)"
                entry.copy(
                    secondPartStatus = SecondPartStatus.PENDING,
                    secondPartScheduledAtMillis = newScheduled,
                    secondPartActionAtMillis = nowMillis,
                    secondPartLog = appendEvent(entry.secondPartLog, eventLabel)
                )
            }
            SecondPartAction.SKIP -> {
                val eventLabel = "Saltata alle $timeStr"
                entry.copy(
                    secondPartStatus = SecondPartStatus.SKIPPED,
                    secondPartActionAtMillis = nowMillis,
                    secondPartLog = appendEvent(entry.secondPartLog, eventLabel)
                )
            }
        }
    }

    fun markExpired(
        entry: MealLogEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): MealLogEntity {
        if (!entry.isExtendedBolus || entry.extendedUnits <= 0.0) return entry
        if (entry.secondPartStatus == SecondPartStatus.DONE ||
            entry.secondPartStatus == SecondPartStatus.SKIPPED ||
            entry.secondPartStatus == SecondPartStatus.EXPIRED
        ) {
            return entry
        }
        val timeFmt = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
        val timeStr = timeFmt.format(java.util.Date(nowMillis))
        val eventLabel = "Promemoria scaduto senza risposta (rilevato alle $timeStr)"
        return entry.copy(
            secondPartStatus = SecondPartStatus.EXPIRED,
            secondPartActionAtMillis = nowMillis,
            secondPartLog = appendEvent(entry.secondPartLog, eventLabel)
        )
    }

    fun parseHistoryLines(rawLog: String): List<String> =
        rawLog.split("|").map { it.trim() }.filter { it.isNotEmpty() }

    private fun appendEvent(existing: String, event: String): String {
        val current = parseHistoryLines(existing)
        val combined = (current + event).takeLast(8)
        return combined.joinToString("|").take(500)
    }
}

sealed interface ReminderRescheduleAction {
    data class ScheduleSecondPart(val entry: MealLogEntity, val triggerAtMillis: Long) : ReminderRescheduleAction
    data class NotifyOverdueUnder2h(val entry: MealLogEntity, val scheduledAtMillis: Long) : ReminderRescheduleAction
    data class MarkExpiredOver2h(val entry: MealLogEntity) : ReminderRescheduleAction
    data class ScheduleGlucose2h(val entry: MealLogEntity, val triggerAtMillis: Long) : ReminderRescheduleAction
}

object ReminderReschedulePlanner {
    const val REPEAT_INTERVAL_MILLIS = 30 * 60_000L
    const val OVERDUE_EXPIRATION_MILLIS = 2 * 3_600_000L
    const val TWO_HOURS_MILLIS = 2 * 3_600_000L

    fun shouldRepeatSecondPart(entry: MealLogEntity, nowMillis: Long): Boolean {
        if (!entry.isPendingSecondPart()) return false
        val scheduled = entry.secondPartScheduledAtMillis ?: return false
        val overdueMillis = nowMillis - scheduled
        return overdueMillis < OVERDUE_EXPIRATION_MILLIS
    }

    fun plan(
        logs: List<MealLogEntity>,
        nowMillis: Long
    ): List<ReminderRescheduleAction> {
        val actions = mutableListOf<ReminderRescheduleAction>()
        logs.forEach { entry ->
            if (entry.isPendingSecondPart()) {
                val scheduled = entry.secondPartScheduledAtMillis
                    ?: (entry.timestampMillis + entry.extendedDurationHours.coerceIn(1, 3) * 3_600_000L)
                when {
                    scheduled > nowMillis + 5_000L -> {
                        actions.add(ReminderRescheduleAction.ScheduleSecondPart(entry, scheduled))
                    }
                    nowMillis - scheduled < OVERDUE_EXPIRATION_MILLIS -> {
                        actions.add(ReminderRescheduleAction.NotifyOverdueUnder2h(entry, scheduled))
                    }
                    else -> {
                        actions.add(ReminderRescheduleAction.MarkExpiredOver2h(entry))
                    }
                }
            }

            if (entry.twoHourReminderScheduled && entry.postMealGlucose2hMgDl == null) {
                val glucose2hAt = entry.timestampMillis + TWO_HOURS_MILLIS
                if (glucose2hAt > nowMillis + 5_000L) {
                    actions.add(ReminderRescheduleAction.ScheduleGlucose2h(entry, glucose2hAt))
                }
            }
        }
        return actions
    }
}

data class PredictedGlucosePoint(
    val minutesAfterMeal: Int,
    val predictedGlucoseMgDl: Int
)

data class GlycemicCurveComparison(
    val noBolusCurve: List<PredictedGlucosePoint>,
    val singleBolusCurve: List<PredictedGlucosePoint>,
    val extendedBolusCurve: List<PredictedGlucosePoint>
)

object GlycemicCurveEstimator {
    private val STANDARD_TIME_MARKS = listOf(0, 30, 60, 90, 120, 150, 180)

    fun buildFallbackCurve(
        carbsGrams: Int,
        baselineMgDl: Int,
        speedLabel: String
    ): List<PredictedGlucosePoint> {
        val safeBaseline = baselineMgDl.coerceIn(50, 400)
        val estimatedPeakDelta = (carbsGrams.coerceAtLeast(0) * 1.35).coerceIn(10.0, 175.0)
        val normalizedSpeed = speedLabel.lowercase(Locale.ROOT)
        val weights = when {
            "rapido" in normalizedSpeed -> listOf(0.0, 0.72, 1.0, 0.78, 0.50, 0.28, 0.14)
            "lento" in normalizedSpeed -> listOf(0.0, 0.22, 0.52, 0.80, 1.0, 0.90, 0.72)
            else -> listOf(0.0, 0.45, 0.86, 1.0, 0.78, 0.52, 0.30)
        }
        return STANDARD_TIME_MARKS.mapIndexed { idx, minutes ->
            val value = (safeBaseline + estimatedPeakDelta * weights[idx]).roundToInt().coerceIn(40, 450)
            PredictedGlucosePoint(minutesAfterMeal = minutes, predictedGlucoseMgDl = value)
        }
    }

    /**
     * Computes a 3-hour visual comparison between:
     * - [noBolusCurve]: raw carbohydrate absorption curve
     * - [singleBolusCurve]: full approved dose injected at t = 0
     * - [extendedBolusCurve]: split dose with immediate part at t = 0 and extended part
     *   either infused continuously (pump) or delivered as a second injection at t = duration (pen).
     */
    fun buildComparisonCurves(
        baseCurveNoBolus: List<PredictedGlucosePoint>,
        split: ExtendedBolusSplit,
        isfMgDlPerUnit: Double,
        insulinDurationHours: Int,
        deliveryMode: BolusDeliveryMode
    ): GlycemicCurveComparison {
        val sortedBase = baseCurveNoBolus.sortedBy { it.minutesAfterMeal }
        val safeIsf = isfMgDlPerUnit.coerceIn(10.0, 200.0)
        val safeDia = insulinDurationHours.coerceIn(3, 6)

        val singleCurve = sortedBase.map { pt ->
            val t = pt.minutesAfterMeal.toDouble()
            val absorbedUnits = split.approvedTotalUnits *
                (1.0 - ActiveInsulinCalculator.remainingFraction(t, safeDia))
            val adjusted = (pt.predictedGlucoseMgDl - absorbedUnits * safeIsf)
                .roundToInt()
                .coerceIn(40, 450)
            PredictedGlucosePoint(pt.minutesAfterMeal, adjusted)
        }

        val extendedCurve = sortedBase.map { pt ->
            val t = pt.minutesAfterMeal.toDouble()
            val immediateAbsorbed = split.immediateUnits *
                (1.0 - ActiveInsulinCalculator.remainingFraction(t, safeDia))
            val extendedAbsorbed = when (deliveryMode) {
                BolusDeliveryMode.PUMP -> {
                    split.extendedUnits * distributedAbsorbedFraction(
                        elapsedMinutes = t,
                        infusionDurationMinutes = split.durationHours * 60.0,
                        diaHours = safeDia
                    )
                }
                BolusDeliveryMode.PEN -> {
                    val secondAtMin = split.durationHours * 60.0
                    if (t <= secondAtMin) {
                        0.0
                    } else {
                        split.extendedUnits *
                            (1.0 - ActiveInsulinCalculator.remainingFraction(t - secondAtMin, safeDia))
                    }
                }
            }
            val totalAbsorbed = immediateAbsorbed + extendedAbsorbed
            val adjusted = (pt.predictedGlucoseMgDl - totalAbsorbed * safeIsf)
                .roundToInt()
                .coerceIn(40, 450)
            PredictedGlucosePoint(pt.minutesAfterMeal, adjusted)
        }

        return GlycemicCurveComparison(
            noBolusCurve = sortedBase,
            singleBolusCurve = singleCurve,
            extendedBolusCurve = extendedCurve
        )
    }

    internal fun distributedAbsorbedFraction(
        elapsedMinutes: Double,
        infusionDurationMinutes: Double,
        diaHours: Int
    ): Double {
        if (elapsedMinutes <= 0.0) return 0.0
        val safeInfusion = infusionDurationMinutes.coerceAtLeast(15.0)
        val steps = 24
        val stepSize = safeInfusion / steps
        var absorbed = 0.0
        for (i in 0 until steps) {
            val releaseTime = (i + 0.5) * stepSize
            if (elapsedMinutes > releaseTime) {
                absorbed += (1.0 - ActiveInsulinCalculator.remainingFraction(elapsedMinutes - releaseTime, diaHours)) / steps
            }
        }
        return absorbed.coerceIn(0.0, 1.0)
    }
}

object MealHistoryMatcher {
    private val STOP_WORDS = setOf(
        "con", "di", "da", "in", "al", "alla", "alle", "all", "del", "della", "delle",
        "dello", "dei", "degli", "il", "lo", "la", "i", "gli", "le", "un", "una", "uno",
        "e", "ed", "o", "per", "sul", "sulla", "pasto", "porzione", "media", "medio",
        "piccolo", "piccola", "grande", "grammi", "gr", "g", "piatto", "mezzo", "mezza"
    )

    fun findSimilarMealsWithPostGlucose(
        queryText: String,
        logs: List<MealLogEntity>,
        excludeCloudId: String? = null,
        maxResults: Int = 3
    ): List<SimilarMealHistoryItem> {
        val queryTokens = tokenize(queryText)
        if (queryTokens.isEmpty()) return emptyList()
        val normalizedQuery = queryText.lowercase(Locale.ROOT).trim()

        return logs
            .asSequence()
            .filter { entry ->
                entry.postMealGlucose2hMgDl != null &&
                    entry.postMealGlucose2hMgDl in 20..600 &&
                    (excludeCloudId.isNullOrBlank() || entry.cloudId != excludeCloudId)
            }
            .mapNotNull { entry ->
                val targetText = "${entry.title} ${entry.recognizedItemsSummary}"
                val targetTokens = tokenize(targetText)
                if (targetTokens.isEmpty()) return@mapNotNull null

                val intersection = queryTokens.intersect(targetTokens).size.toDouble()
                val union = queryTokens.union(targetTokens).size.toDouble()
                val jaccard = if (union > 0.0) intersection / union else 0.0

                val normalizedTitle = entry.title.lowercase(Locale.ROOT).trim()
                val substringBonus = when {
                    normalizedTitle.isNotEmpty() && normalizedQuery.contains(normalizedTitle) -> 0.35
                    normalizedQuery.length >= 4 && normalizedTitle.contains(normalizedQuery) -> 0.35
                    else -> 0.0
                }
                val score = (jaccard + substringBonus).coerceAtMost(1.0)
                if (score < 0.28 || intersection == 0.0 && substringBonus == 0.0) {
                    return@mapNotNull null
                }

                val minutesAfter = entry.postMealGlucose2hAtMillis?.let { postAt ->
                    if (postAt >= entry.timestampMillis) {
                        ((postAt - entry.timestampMillis) / 60_000L).toInt()
                    } else {
                        null
                    }
                }
                SimilarMealHistoryItem(
                    entry = entry,
                    postMealGlucoseMgDl = entry.postMealGlucose2hMgDl!!,
                    minutesAfterMeal = minutesAfter,
                    similarityScore = score
                )
            }
            .sortedWith(
                compareByDescending<SimilarMealHistoryItem> { it.similarityScore }
                    .thenByDescending { it.entry.timestampMillis }
            )
            .take(maxResults)
            .toList()
    }

    internal fun tokenize(text: String): Set<String> {
        return text.lowercase(Locale.ROOT)
            .replace(Regex("[^a-zàèéìòù0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { token ->
                token.length >= 3 &&
                    token !in STOP_WORDS &&
                    !token.all { it.isDigit() } &&
                    !token.matches(Regex("^\\d+g$"))
            }
            .toSet()
    }
}

object DiaryTimestampHelper {
    fun localTimestampToUtcMidnight(localMillis: Long): Long {
        val localCal = Calendar.getInstance().apply { timeInMillis = localMillis }
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(Calendar.YEAR, localCal.get(Calendar.YEAR))
            set(Calendar.MONTH, localCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, localCal.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    fun mergeUtcDateAndLocalTime(
        utcDateMillis: Long,
        hourOfDay: Int,
        minute: Int,
        localTimeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = utcDateMillis
        }
        return Calendar.getInstance(localTimeZone).apply {
            clear()
            set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
            set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
            set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
            set(Calendar.HOUR_OF_DAY, hourOfDay.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}

data class ActiveInsulinDoseContribution(
    val entry: MealLogEntity,
    val elapsedMinutes: Long,
    val remainingFraction: Double,
    val remainingUnits: Double,
    val immediateRemainingUnits: Double,
    val extendedRemainingUnits: Double,
    val minutesUntilZero: Long
)

data class ActiveInsulinPoint(
    val minutesFromNow: Int,
    val totalUnits: Double
)

data class ActiveInsulinSummary(
    val totalActiveUnits: Double,
    val immediateActiveUnits: Double,
    val extendedActiveUnits: Double,
    val programmedExtendedUnits: Double = 0.0,
    val programmedExtendedCount: Int = 0,
    val durationHours: Int,
    val estimatedMinutesToZero: Long,
    val activeDoses: List<ActiveInsulinDoseContribution>,
    val projectionPoints: List<ActiveInsulinPoint>
)

object ActiveInsulinCalculator {
    fun remainingFraction(elapsedMinutes: Double, durationHours: Int): Double {
        val durationMin = (durationHours.coerceIn(3, 6) * 60).toDouble()
        if (elapsedMinutes <= 0.0) return 1.0
        if (elapsedMinutes >= durationMin) return 0.0

        val peakMin = durationMin * 0.25
        val tau = peakMin * (1.0 - peakMin / durationMin) / (1.0 - 2.0 * peakMin / durationMin)
        val a = (2.0 * tau) / durationMin
        val s = 1.0 / (1.0 - a + (1.0 + a) * exp(-durationMin / tau))

        val term = ((elapsedMinutes * elapsedMinutes) / (tau * durationMin * (1.0 - a)) -
            (elapsedMinutes / tau) - 1.0) * exp(-elapsedMinutes / tau) + 1.0
        val iob = 1.0 - s * (1.0 - a) * term
        return iob.coerceIn(0.0, 1.0)
    }

    /**
     * Remaining IOB from an extended pump infusion of [extendedUnits] delivered continuously
     * over [infusionDurationMinutes] starting at [startMillis], evaluated at [evalMillis].
     * Only micro-doses already released by [evalMillis] enter active insulin (no double counting).
     */
    internal fun extendedPumpRemainingUnits(
        extendedUnits: Double,
        startMillis: Long,
        infusionDurationMinutes: Double,
        evalMillis: Long,
        diaHours: Int
    ): Double {
        if (extendedUnits <= 0.0) return 0.0
        val elapsedMin = (evalMillis - startMillis) / 60_000.0
        val safeInfusion = infusionDurationMinutes.coerceAtLeast(15.0)
        val diaMin = diaHours.coerceIn(3, 6) * 60.0
        if (elapsedMin < 0.0 || elapsedMin >= safeInfusion + diaMin) return 0.0

        val sliceMinutes = 5.0
        val numSlices = (safeInfusion / sliceMinutes).roundToInt().coerceAtLeast(1)
        val actualSliceMin = safeInfusion / numSlices
        val dosePerSlice = extendedUnits / numSlices

        var active = 0.0
        for (i in 0 until numSlices) {
            val releaseOffsetMin = i * actualSliceMin
            val sliceElapsedMin = elapsedMin - releaseOffsetMin
            if (sliceElapsedMin >= 0.0 && sliceElapsedMin < diaMin) {
                active += dosePerSlice * remainingFraction(sliceElapsedMin, diaHours)
            }
        }
        return active
    }

    private fun computePartsAt(
        entry: MealLogEntity,
        evalMillis: Long,
        diaHours: Int
    ): Pair<Double, Double> {
        if (entry.category != DoseCategory.MEAL_BOLUS && entry.category != DoseCategory.CORRECTION) {
            return 0.0 to 0.0
        }
        if (entry.insulinUnits <= 0.0) return 0.0 to 0.0

        val diaMinutes = diaHours.coerceIn(3, 6) * 60.0

        if (!entry.isExtendedBolus || entry.extendedUnits <= 0.0) {
            val elapsed = (evalMillis - entry.timestampMillis) / 60_000.0
            val immRem = if (elapsed >= 0.0 && elapsed < diaMinutes) {
                entry.insulinUnits * remainingFraction(elapsed, diaHours)
            } else {
                0.0
            }
            return immRem to 0.0
        }

        // Split dose: strictly use immediateUnits for part 1 and extendedUnits for part 2 (zero double count)
        val immUnits = entry.effectiveImmediateUnits()
        val extUnits = entry.effectiveExtendedUnits()

        val immElapsed = (evalMillis - entry.timestampMillis) / 60_000.0
        val immRem = if (immUnits > 0.0 && immElapsed >= 0.0 && immElapsed < diaMinutes) {
            immUnits * remainingFraction(immElapsed, diaHours)
        } else {
            0.0
        }

        val extRem = when (entry.deliveryModeUsed) {
            BolusDeliveryMode.PUMP -> {
                val durMin = entry.extendedDurationHours.coerceIn(1, 3) * 60.0
                extendedPumpRemainingUnits(
                    extendedUnits = extUnits,
                    startMillis = entry.timestampMillis,
                    infusionDurationMinutes = durMin,
                    evalMillis = evalMillis,
                    diaHours = diaHours
                )
            }
            BolusDeliveryMode.PEN -> {
                // In pen mode, the second part enters IOB ONLY once actually administered (DONE).
                if (entry.secondPartStatus != SecondPartStatus.DONE) {
                    0.0
                } else {
                    val secondStart = entry.secondPartActionAtMillis
                        ?: entry.secondPartScheduledAtMillis
                        ?: (entry.timestampMillis + entry.extendedDurationHours.coerceIn(1, 3) * 3_600_000L)
                    val extElapsed = (evalMillis - secondStart) / 60_000.0
                    if (extElapsed >= 0.0 && extElapsed < diaMinutes) {
                        extUnits * remainingFraction(extElapsed, diaHours)
                    } else {
                        0.0
                    }
                }
            }
        }

        return immRem to extRem
    }

    private fun minutesUntilZeroForEntry(
        entry: MealLogEntity,
        nowMillis: Long,
        diaHours: Int
    ): Long {
        val diaMinutes = diaHours.coerceIn(3, 6) * 60L
        val immEnd = entry.timestampMillis + diaMinutes * 60_000L

        val extEnd = if (!entry.isExtendedBolus || entry.extendedUnits <= 0.0) {
            0L
        } else {
            when (entry.deliveryModeUsed) {
                BolusDeliveryMode.PUMP -> {
                    entry.timestampMillis + (entry.extendedDurationHours.coerceIn(1, 3) * 60L + diaMinutes) * 60_000L
                }
                BolusDeliveryMode.PEN -> {
                    if (entry.secondPartStatus == SecondPartStatus.DONE) {
                        val secondStart = entry.secondPartActionAtMillis
                            ?: entry.secondPartScheduledAtMillis
                            ?: (entry.timestampMillis + entry.extendedDurationHours.coerceIn(1, 3) * 3_600_000L)
                        secondStart + diaMinutes * 60_000L
                    } else {
                        0L
                    }
                }
            }
        }

        val maxEnd = max(immEnd, extEnd)
        return ((maxEnd - nowMillis) / 60_000.0).roundToInt().toLong().coerceAtLeast(0L)
    }

    fun calculateSummary(
        logs: List<MealLogEntity>,
        nowMillis: Long,
        durationHours: Int
    ): ActiveInsulinSummary {
        val clampedDurationHours = durationHours.coerceIn(3, 6)
        val durationMinutes = clampedDurationHours * 60L

        val contributions = logs.mapNotNull { entry ->
            val (immRem, extRem) = computePartsAt(entry, nowMillis, clampedDurationHours)
            val totalRem = immRem + extRem
            if (totalRem < 0.02) return@mapNotNull null

            val elapsedMinutes = ((nowMillis - entry.timestampMillis) / 60_000.0)
                .roundToInt()
                .toLong()
                .coerceAtLeast(0L)

            val activeBaseUnits = when {
                !entry.isExtendedBolus -> entry.insulinUnits
                entry.deliveryModeUsed == BolusDeliveryMode.PUMP -> entry.insulinUnits
                entry.secondPartStatus == SecondPartStatus.DONE -> entry.insulinUnits
                else -> entry.effectiveImmediateUnits()
            }.coerceAtLeast(0.01)

            val remainingFrac = (totalRem / activeBaseUnits).coerceIn(0.0, 1.0)

            ActiveInsulinDoseContribution(
                entry = entry,
                elapsedMinutes = elapsedMinutes,
                remainingFraction = remainingFrac,
                remainingUnits = (totalRem * 100.0).roundToInt() / 100.0,
                immediateRemainingUnits = (immRem * 100.0).roundToInt() / 100.0,
                extendedRemainingUnits = (extRem * 100.0).roundToInt() / 100.0,
                minutesUntilZero = minutesUntilZeroForEntry(entry, nowMillis, clampedDurationHours)
            )
        }.sortedByDescending { it.entry.timestampMillis }

        val totalActive = contributions.sumOf { it.remainingUnits }
        val immActive = contributions.sumOf { it.immediateRemainingUnits }
        val extActive = contributions.sumOf { it.extendedRemainingUnits }
        val maxMinutesLeft = contributions.maxOfOrNull { it.minutesUntilZero } ?: 0L

        val maxProjectionMin = max(durationMinutes, maxMinutesLeft).coerceAtMost(9 * 60L)
        val stepMinutes = 15
        val totalSteps = (maxProjectionMin / stepMinutes).toInt()
        val projection = (0..totalSteps).map { stepIdx ->
            val offsetMin = stepIdx * stepMinutes
            val futureMillis = nowMillis + offsetMin * 60_000L
            val futureTotal = logs.sumOf { entry ->
                val (immRem, extRem) = computePartsAt(entry, futureMillis, clampedDurationHours)
                immRem + extRem
            }
            ActiveInsulinPoint(
                minutesFromNow = offsetMin,
                totalUnits = (futureTotal * 100.0).roundToInt() / 100.0
            )
        }

        val pendingProgrammedLogs = logs.filter { it.isPendingSecondPart() && it.effectiveExtendedUnits() > 0.0 }
        val programmedExtUnits = pendingProgrammedLogs.sumOf { it.effectiveExtendedUnits() }

        return ActiveInsulinSummary(
            totalActiveUnits = (totalActive * 100.0).roundToInt() / 100.0,
            immediateActiveUnits = (immActive * 100.0).roundToInt() / 100.0,
            extendedActiveUnits = (extActive * 100.0).roundToInt() / 100.0,
            programmedExtendedUnits = (programmedExtUnits * 100.0).roundToInt() / 100.0,
            programmedExtendedCount = pendingProgrammedLogs.size,
            durationHours = clampedDurationHours,
            estimatedMinutesToZero = maxMinutesLeft,
            activeDoses = contributions,
            projectionPoints = projection
        )
    }
}

enum class StructuredMealNote(val labelIt: String) {
    SPORT("Sport"),
    ALCOL("Alcol"),
    MALATTIA("Malattia");

    companion object {
        fun parse(raw: String): Set<StructuredMealNote> {
            if (raw.isBlank()) return emptySet()
            return raw.split(",")
                .mapNotNull { token ->
                    val cleaned = token.trim().uppercase(Locale.ROOT)
                    entries.firstOrNull { it.name == cleaned }
                }
                .toSet()
        }

        fun serialize(notes: Set<StructuredMealNote>): String =
            entries.filter { it in notes }.joinToString(",") { it.name }
    }
}

data class AntiStackingWarning(
    val activeIobUnits: Double,
    val thresholdUnits: Double,
    val remainingMinutes: Long
)

object AntiStackingEvaluator {
    fun evaluate(
        summary: ActiveInsulinSummary,
        thresholdUnits: Double,
        isCorrection: Boolean
    ): AntiStackingWarning? {
        if (!isCorrection) return null
        val safeThreshold = thresholdUnits.coerceIn(0.1, 50.0)
        return if (summary.totalActiveUnits > safeThreshold) {
            AntiStackingWarning(
                activeIobUnits = summary.totalActiveUnits,
                thresholdUnits = safeThreshold,
                remainingMinutes = summary.estimatedMinutesToZero
            )
        } else {
            null
        }
    }
}

object HypoEventHelper {
    const val RECHECK_DELAY_MILLIS = 15 * 60_000L

    fun isValidHypoEntry(glucoseMgDl: Int?, carbsGrams: Int?): Boolean {
        if (glucoseMgDl == null || glucoseMgDl !in 20..600) return false
        if (carbsGrams != null && carbsGrams !in 0..200) return false
        return true
    }

    fun formatRecheckCountdown(minutesRemaining: Long): String =
        if (minutesRemaining <= 0L) "ora" else "tra $minutesRemaining min"
}
