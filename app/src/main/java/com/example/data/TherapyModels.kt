package com.example.data

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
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

data class TherapySettings(
    val glucoseUnit: GlucoseUnit = GlucoseUnit.MG_DL,
    val carbRatioGramsPerUnit: Double = 10.0,
    val correctionFactorMgDlPerUnit: Double = 50.0,
    val targetGlucoseMgDl: Int = 110,
    val roundingStep: PenRoundingStep = PenRoundingStep.HALF
)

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
        settings: TherapySettings
    ): ReferenceBolusEstimate {
        val mealU = if (carbsGrams > 0.0 && settings.carbRatioGramsPerUnit > 0.0) {
            carbsGrams / settings.carbRatioGramsPerUnit
        } else {
            0.0
        }
        val corrU = if (currentGlucoseMgDl != null &&
            currentGlucoseMgDl > settings.targetGlucoseMgDl &&
            settings.correctionFactorMgDlPerUnit > 0.0
        ) {
            (currentGlucoseMgDl - settings.targetGlucoseMgDl) / settings.correctionFactorMgDlPerUnit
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

