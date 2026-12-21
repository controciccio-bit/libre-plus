package com.example.data

import kotlin.math.roundToInt

data class StructuredNoteStatItem(
    val note: StructuredMealNote,
    val totalEntries: Int,
    val entriesWith2hGlucose: Int,
    val average2hGlucoseMgDl: Int?
)

data class StructuredNoteStatsSummary(
    val items: List<StructuredNoteStatItem>,
    val baselineEntriesWith2hGlucose: Int,
    val baselineAverage2hGlucoseMgDl: Int?
) {
    val hasAnyTaggedData: Boolean
        get() = items.any { it.totalEntries > 0 }
}

object StructuredNoteStatsCalculator {
    fun calculate(logs: List<MealLogEntity>): StructuredNoteStatsSummary {
        val mealLogs = logs.filter { !it.isHypoEvent && it.category == DoseCategory.MEAL_BOLUS }
        val untaggedWith2h = mealLogs.filter {
            StructuredMealNote.parse(it.structuredNotes).isEmpty() && it.postMealGlucose2hMgDl != null
        }
        val baselineAvg = untaggedWith2h.mapNotNull { it.postMealGlucose2hMgDl }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.roundToInt()

        val items = StructuredMealNote.entries.map { note ->
            val tagged = mealLogs.filter { note in StructuredMealNote.parse(it.structuredNotes) }
            val with2h = tagged.mapNotNull { it.postMealGlucose2hMgDl }
            StructuredNoteStatItem(
                note = note,
                totalEntries = tagged.size,
                entriesWith2hGlucose = with2h.size,
                average2hGlucoseMgDl = with2h.takeIf { it.isNotEmpty() }?.average()?.roundToInt()
            )
        }

        return StructuredNoteStatsSummary(
            items = items,
            baselineEntriesWith2hGlucose = untaggedWith2h.size,
            baselineAverage2hGlucoseMgDl = baselineAvg
        )
    }
}
