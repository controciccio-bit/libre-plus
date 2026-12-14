package com.example.data

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.exp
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
    val carbRatioSchedules: List<CarbRatioSchedule> = emptyList()
) {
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
        return ((rawUnits * factor).roundToInt() / factor).coerceAtLeast(0.0)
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
        val corrU = if (currentGlucoseMgDl != null &&
            currentGlucoseMgDl > effectiveTarget &&
            effectiveIsf > 0.0
        ) {
            (currentGlucoseMgDl - effectiveTarget) / effectiveIsf
        } else {
            0.0
        }
        val safeTotal = if (currentGlucoseMgDl != null && currentGlucoseMgDl < 70) {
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

data class PredictedGlucosePoint(
    val minutesAfterMeal: Int,
    val predictedGlucoseMgDl: Int
)

object GlycemicCurveEstimator {
    private val STANDARD_TIME_MARKS = listOf(0, 30, 60, 90, 120, 150, 180)

    fun buildFallbackCurve(
        carbsGrams: Int,
        baselineMgDl: Int,
        speedLabel: String
    ): List<PredictedGlucosePoint> {
        val safeBaseline = baselineMgDl.coerceIn(50, 400)
        // Approximate unbolused excursion (~1.4 mg/dL per gram of CHO, capped realistically)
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
    val minutesUntilZero: Long
)

data class ActiveInsulinPoint(
    val minutesFromNow: Int,
    val totalUnits: Double
)

data class ActiveInsulinSummary(
    val totalActiveUnits: Double,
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

    fun calculateSummary(
        logs: List<MealLogEntity>,
        nowMillis: Long,
        durationHours: Int
    ): ActiveInsulinSummary {
        val clampedDurationHours = durationHours.coerceIn(3, 6)
        val durationMinutes = clampedDurationHours * 60L

        val contributions = logs.mapNotNull { entry ->
            if (entry.category != DoseCategory.MEAL_BOLUS && entry.category != DoseCategory.CORRECTION) {
                return@mapNotNull null
            }
            if (entry.insulinUnits <= 0.0) return@mapNotNull null

            val elapsedMinutes = ((nowMillis - entry.timestampMillis) / 60_000.0)
            if (elapsedMinutes < 0.0 || elapsedMinutes >= durationMinutes) {
                return@mapNotNull null
            }

            val fraction = remainingFraction(elapsedMinutes, clampedDurationHours)
            val remaining = entry.insulinUnits * fraction
            if (remaining < 0.02) return@mapNotNull null

            ActiveInsulinDoseContribution(
                entry = entry,
                elapsedMinutes = elapsedMinutes.roundToInt().toLong(),
                remainingFraction = fraction,
                remainingUnits = (remaining * 100.0).roundToInt() / 100.0,
                minutesUntilZero = (durationMinutes - elapsedMinutes).roundToInt().toLong().coerceAtLeast(0L)
            )
        }.sortedByDescending { it.entry.timestampMillis }

        val totalActive = contributions.sumOf { it.remainingUnits }
        val maxMinutesLeft = contributions.maxOfOrNull { it.minutesUntilZero } ?: 0L

        val stepMinutes = 15
        val totalSteps = (durationMinutes / stepMinutes).toInt()
        val projection = (0..totalSteps).map { stepIdx ->
            val offsetMin = stepIdx * stepMinutes
            val futureMillis = nowMillis + offsetMin * 60_000L
            val futureTotal = logs.sumOf { entry ->
                if ((entry.category != DoseCategory.MEAL_BOLUS && entry.category != DoseCategory.CORRECTION) ||
                    entry.insulinUnits <= 0.0
                ) {
                    0.0
                } else {
                    val elapsed = (futureMillis - entry.timestampMillis) / 60_000.0
                    if (elapsed < 0.0 || elapsed >= durationMinutes) {
                        0.0
                    } else {
                        entry.insulinUnits * remainingFraction(elapsed, clampedDurationHours)
                    }
                }
            }
            ActiveInsulinPoint(
                minutesFromNow = offsetMin,
                totalUnits = (futureTotal * 100.0).roundToInt() / 100.0
            )
        }

        return ActiveInsulinSummary(
            totalActiveUnits = (totalActive * 100.0).roundToInt() / 100.0,
            durationHours = clampedDurationHours,
            estimatedMinutesToZero = maxMinutesLeft,
            activeDoses = contributions,
            projectionPoints = projection
        )
    }
}

