package com.example.data

import kotlinx.coroutines.flow.Flow

class GlucoPulseRepository(
    private val mealLogDao: MealLogDao,
    val preferences: TherapyPreferences
) {
    val recentLogs: Flow<List<MealLogEntity>> = mealLogDao.observeRecentLogs(100)
    val settings: Flow<TherapySettings> = preferences.settingsFlow

    suspend fun saveMealLog(
        title: String,
        recognizedItemsSummary: String,
        estimatedCarbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseMgDl: Int?,
        usedCamera: Boolean,
        note: String,
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        mealLogDao.insert(
            MealLogEntity(
                title = title.trim().ifBlank { category.labelIt },
                recognizedItemsSummary = recognizedItemsSummary.trim(),
                estimatedCarbsGrams = estimatedCarbsGrams.coerceIn(0, 1000),
                insulinUnits = insulinUnits.coerceIn(0.0, 200.0),
                category = category,
                glucoseMgDl = glucoseMgDl?.takeIf { it in 20..600 },
                usedCamera = usedCamera,
                note = note.trim(),
                timestampMillis = timestampMillis
            )
        )
    }

    suspend fun updateMealLog(entry: MealLogEntity) {
        mealLogDao.update(
            entry.copy(
                title = entry.title.trim().ifBlank { entry.category.labelIt },
                recognizedItemsSummary = entry.recognizedItemsSummary.trim(),
                estimatedCarbsGrams = entry.estimatedCarbsGrams.coerceIn(0, 1000),
                insulinUnits = entry.insulinUnits.coerceIn(0.0, 200.0),
                glucoseMgDl = entry.glucoseMgDl?.takeIf { it in 20..600 },
                note = entry.note.trim()
            )
        )
    }

    suspend fun getRecentLogsSince(sinceMillis: Long): List<MealLogEntity> =
        mealLogDao.getLogsSince(sinceMillis)

    suspend fun deleteLog(id: Long) {
        mealLogDao.deleteById(id)
    }

    suspend fun clearAllLogs() {
        mealLogDao.deleteAll()
    }
}
