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
import org.json.JSONArray
import org.json.JSONObject

private val Context.therapyDataStore by preferencesDataStore(name = "glucopulse_preferences")

class TherapyPreferences(private val context: Context) {

    private object Keys {
        val GLUCOSE_UNIT = stringPreferencesKey("glucose_unit")
        val CARB_RATIO = doublePreferencesKey("carb_ratio_g_per_u")
        val CORRECTION_FACTOR = doublePreferencesKey("correction_factor_mgdl_per_u")
        val TARGET_GLUCOSE = intPreferencesKey("target_glucose_mgdl")
        val ROUNDING_STEP = stringPreferencesKey("rounding_step")
        val INSULIN_DURATION_HOURS = intPreferencesKey("insulin_duration_hours")
        val CARB_RATIO_SCHEDULES = stringPreferencesKey("carb_ratio_schedules_json")
    }

    val settingsFlow: Flow<TherapySettings> = context.therapyDataStore.data.map { prefs ->
        val defaults = TherapySettings()
        val unit = runCatching {
            GlucoseUnit.valueOf(prefs[Keys.GLUCOSE_UNIT] ?: defaults.glucoseUnit.name)
        }.getOrDefault(defaults.glucoseUnit)
        val step = runCatching {
            PenRoundingStep.valueOf(prefs[Keys.ROUNDING_STEP] ?: defaults.roundingStep.name)
        }.getOrDefault(defaults.roundingStep)
        val schedules = decodeSchedulesJson(prefs[Keys.CARB_RATIO_SCHEDULES])
        TherapySettings(
            glucoseUnit = unit,
            carbRatioGramsPerUnit = prefs[Keys.CARB_RATIO] ?: defaults.carbRatioGramsPerUnit,
            correctionFactorMgDlPerUnit = prefs[Keys.CORRECTION_FACTOR] ?: defaults.correctionFactorMgDlPerUnit,
            targetGlucoseMgDl = prefs[Keys.TARGET_GLUCOSE] ?: defaults.targetGlucoseMgDl,
            roundingStep = step,
            insulinDurationHours = (prefs[Keys.INSULIN_DURATION_HOURS] ?: defaults.insulinDurationHours).coerceIn(3, 6),
            carbRatioSchedules = schedules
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
        glucoseUnit: GlucoseUnit,
        carbRatioSchedules: List<CarbRatioSchedule> = emptyList()
    ) {
        context.therapyDataStore.edit {
            it[Keys.CARB_RATIO] = carbRatioGramsPerUnit.coerceIn(1.0, 100.0)
            it[Keys.CORRECTION_FACTOR] = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0)
            it[Keys.TARGET_GLUCOSE] = targetGlucoseMgDl.coerceIn(70, 200)
            it[Keys.ROUNDING_STEP] = roundingStep.name
            it[Keys.GLUCOSE_UNIT] = glucoseUnit.name
            it[Keys.CARB_RATIO_SCHEDULES] = encodeSchedulesJson(carbRatioSchedules)
        }
    }

    suspend fun setInsulinDurationHours(hours: Int) {
        context.therapyDataStore.edit {
            it[Keys.INSULIN_DURATION_HOURS] = hours.coerceIn(3, 6)
        }
    }

    private fun encodeSchedulesJson(schedules: List<CarbRatioSchedule>): String {
        val arr = JSONArray()
        schedules
            .filter {
                it.label.isNotBlank() &&
                    it.startMinutes in 0 until CarbRatioSchedule.MINUTES_PER_DAY &&
                    it.endMinutes in 0 until CarbRatioSchedule.MINUTES_PER_DAY &&
                    it.startMinutes != it.endMinutes
            }
            .take(CarbRatioSchedule.MAX_SCHEDULES)
            .sortedBy { it.startMinutes }
            .forEach { slot ->
                arr.put(
                    JSONObject().apply {
                        put("id", slot.id.trim().ifBlank { "${slot.startMinutes}_${slot.endMinutes}" }.take(64))
                        put("label", slot.label.trim().take(40))
                        put("startMinutes", slot.startMinutes)
                        put("endMinutes", slot.endMinutes)
                        put("carbRatioGramsPerUnit", slot.carbRatioGramsPerUnit.coerceIn(1.0, 100.0))
                        slot.correctionFactorMgDlPerUnit?.let { isf ->
                            put("correctionFactorMgDlPerUnit", isf.coerceIn(5.0, 250.0))
                        }
                        slot.targetGlucoseMgDl?.let { target ->
                            put("targetGlucoseMgDl", target.coerceIn(70, 200))
                        }
                    }
                )
            }
        return arr.toString()
    }

    private fun decodeSchedulesJson(raw: String?): List<CarbRatioSchedule> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val label = obj.optString("label").trim().take(40)
                val start = obj.optInt("startMinutes", -1)
                val end = obj.optInt("endMinutes", -1)
                val ratio = obj.optDouble("carbRatioGramsPerUnit", -1.0)
                if (label.isEmpty() ||
                    start !in 0 until CarbRatioSchedule.MINUTES_PER_DAY ||
                    end !in 0 until CarbRatioSchedule.MINUTES_PER_DAY ||
                    start == end ||
                    ratio !in 1.0..100.0
                ) {
                    return@mapNotNull null
                }
                val isf = if (obj.has("correctionFactorMgDlPerUnit") && !obj.isNull("correctionFactorMgDlPerUnit")) {
                    obj.optDouble("correctionFactorMgDlPerUnit", -1.0).takeIf { it in 5.0..250.0 }
                } else {
                    null
                }
                val target = if (obj.has("targetGlucoseMgDl") && !obj.isNull("targetGlucoseMgDl")) {
                    obj.optInt("targetGlucoseMgDl", -1).takeIf { it in 70..200 }
                } else {
                    null
                }
                CarbRatioSchedule(
                    id = obj.optString("id").trim().ifBlank { "${start}_${end}" }.take(64),
                    label = label,
                    startMinutes = start,
                    endMinutes = end,
                    carbRatioGramsPerUnit = ratio,
                    correctionFactorMgDlPerUnit = isf,
                    targetGlucoseMgDl = target
                )
            }.take(CarbRatioSchedule.MAX_SCHEDULES).sortedBy { it.startMinutes }
        }.getOrDefault(emptyList())
    }
}
