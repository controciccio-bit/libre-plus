package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.therapyDataStore by preferencesDataStore(name = "glucopulse_preferences")

class TherapyPreferences(private val context: Context) {

    private object Keys {
        val GLUCOSE_UNIT = stringPreferencesKey("glucose_unit")
        val CARB_RATIO = doublePreferencesKey("carb_ratio_g_per_u")
        val CORRECTION_FACTOR = doublePreferencesKey("correction_factor_mgdl_per_u")
        val TARGET_GLUCOSE = intPreferencesKey("target_glucose_mgdl")
        val ROUNDING_STEP = stringPreferencesKey("rounding_step")
        val GEMINI_API_KEY = stringPreferencesKey("custom_gemini_api_key")
    }

    val settingsFlow: Flow<TherapySettings> = context.therapyDataStore.data.map { prefs ->
        val defaults = TherapySettings()
        val unit = runCatching {
            GlucoseUnit.valueOf(prefs[Keys.GLUCOSE_UNIT] ?: defaults.glucoseUnit.name)
        }.getOrDefault(defaults.glucoseUnit)
        val step = runCatching {
            PenRoundingStep.valueOf(prefs[Keys.ROUNDING_STEP] ?: defaults.roundingStep.name)
        }.getOrDefault(defaults.roundingStep)
        TherapySettings(
            glucoseUnit = unit,
            carbRatioGramsPerUnit = prefs[Keys.CARB_RATIO] ?: defaults.carbRatioGramsPerUnit,
            correctionFactorMgDlPerUnit = prefs[Keys.CORRECTION_FACTOR] ?: defaults.correctionFactorMgDlPerUnit,
            targetGlucoseMgDl = prefs[Keys.TARGET_GLUCOSE] ?: defaults.targetGlucoseMgDl,
            roundingStep = step,
            customGeminiApiKey = prefs[Keys.GEMINI_API_KEY].orEmpty()
        )
    }

    suspend fun getCurrentSettings(): TherapySettings = settingsFlow.first()

    suspend fun setGlucoseUnit(unit: GlucoseUnit) {
        context.therapyDataStore.edit { it[Keys.GLUCOSE_UNIT] = unit.name }
    }

    suspend fun setRoundingStep(step: PenRoundingStep) {
        context.therapyDataStore.edit { it[Keys.ROUNDING_STEP] = step.name }
    }

    suspend fun saveParameters(
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit
    ) {
        context.therapyDataStore.edit {
            it[Keys.CARB_RATIO] = carbRatioGramsPerUnit.coerceIn(1.0, 100.0)
            it[Keys.CORRECTION_FACTOR] = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0)
            it[Keys.TARGET_GLUCOSE] = targetGlucoseMgDl.coerceIn(70, 200)
            it[Keys.ROUNDING_STEP] = roundingStep.name
            it[Keys.GLUCOSE_UNIT] = glucoseUnit.name
        }
    }

    suspend fun saveGeminiApiKey(apiKey: String) {
        val cleaned = apiKey.trim()
        context.therapyDataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(Keys.GEMINI_API_KEY)
            } else {
                prefs[Keys.GEMINI_API_KEY] = cleaned
            }
        }
    }
}
