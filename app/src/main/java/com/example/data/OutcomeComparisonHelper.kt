package com.example.data

import java.util.Locale

data class OutcomeDelta(
    val predictedMgDl: Int,
    val actualMgDl: Int,
    val deltaMgDl: Int
) {
    fun formatShort(unit: GlucoseUnit): String {
        val sign = if (deltaMgDl > 0) "+" else ""
        val deltaFormatted = when (unit) {
            GlucoseUnit.MG_DL -> "$sign$deltaMgDl"
            GlucoseUnit.MMOL_L -> String.format(Locale.US, "%s%.1f", sign, deltaMgDl / 18.0)
        }
        return "prev. ${BolusCalculator.formatGlucose(predictedMgDl, unit)} ($deltaFormatted)"
    }
}

object OutcomeComparisonHelper {
    fun computeDelta(entry: MealLogEntity): OutcomeDelta? {
        val predicted = entry.predictedGlucose2hMgDl?.takeIf { it in 20..600 } ?: return null
        val actual = entry.postMealGlucose2hMgDl?.takeIf { it in 20..600 } ?: return null
        return OutcomeDelta(
            predictedMgDl = predicted,
            actualMgDl = actual,
            deltaMgDl = actual - predicted
        )
    }

    fun formatHistoricalObservation(
        item: SimilarMealHistoryItem,
        glucoseUnit: GlucoseUnit
    ): String {
        val entry = item.entry
        val splitPart = if (entry.isExtendedBolus && entry.extendedUnits > 0.0) {
            "bolo prolungato ${entry.immediatePercent}%/${100 - entry.immediatePercent}% (${entry.extendedDurationHours}h)"
        } else {
            "bolo unico (${BolusCalculator.formatUnits(entry.insulinUnits)})"
        }
        val glucosePart = "glicemia ${item.minutesAfterMeal?.let { "${it}m" } ?: "2–3h"}: ${
            BolusCalculator.formatGlucose(item.postMealGlucoseMgDl, glucoseUnit)
        }"
        val deltaPart = computeDelta(entry)?.let { " • ${it.formatShort(glucoseUnit)}" }.orEmpty()
        return "$splitPart • $glucosePart$deltaPart"
    }
}
