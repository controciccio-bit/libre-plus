package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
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
        val USE_INSULIN_PUMP = booleanPreferencesKey("use_insulin_pump")
        val HIGH_DOSE_THRESHOLD = doublePreferencesKey("high_dose_confirmation_threshold_u")
        val ANTI_STACKING_THRESHOLD = doublePreferencesKey("anti_stacking_iob_threshold_u")
        val ENABLE_2H_REMINDER = booleanPreferencesKey("enable_two_hour_glucose_reminder")
        val EXTENDED_BOLUS_PRESETS = stringPreferencesKey("extended_bolus_presets_json")
        val FAVORITE_MEALS = stringPreferencesKey("favorite_meals_json")
        val PARAMETER_HISTORY = stringPreferencesKey("parameter_change_history_json")
        val LAST_AUTO_BACKUP_MILLIS = androidx.datastore.preferences.core.longPreferencesKey("last_auto_backup_millis")
        val AUTO_BACKUP_URI = stringPreferencesKey("auto_backup_uri")
        val SENSOR_READINGS = stringPreferencesKey("imported_sensor_readings_json")
        val SENSOR_MAX_READINGS_LIMIT = intPreferencesKey("sensor_max_readings_limit")
        val LIBREVIEW_TREE_URI = stringPreferencesKey("libreview_download_tree_uri")
        val LIBREVIEW_TREE_LABEL = stringPreferencesKey("libreview_download_tree_label")
        val LIBREVIEW_LAST_IMPORT_JSON = stringPreferencesKey("libreview_last_imported_file_json")
        val ADVICE_FAVORITE_CARD_IDS = stringPreferencesKey("advice_favorite_card_ids")
        val ADVICE_CONTEXTUAL_ENABLED = booleanPreferencesKey("advice_contextual_enabled")
        val ADVICE_MUTED_CATEGORIES = stringPreferencesKey("advice_muted_categories")
        val ADVICE_NOTIFIED_SIGNATURES = stringPreferencesKey("advice_notified_signatures")
        val DEVICE_REMINDERS_JSON = stringPreferencesKey("device_reminders_json")
        val EMERGENCY_CARD_JSON = stringPreferencesKey("emergency_card_json")
    }

    val favoriteMealsFlow: Flow<List<FavoriteMeal>> = context.therapyDataStore.data.map { prefs ->
        FavoriteMealsCodec.decode(prefs[Keys.FAVORITE_MEALS])
    }

    val parameterHistoryRawFlow: Flow<String?> = context.therapyDataStore.data.map { prefs ->
        prefs[Keys.PARAMETER_HISTORY]
    }

    val lastAutoBackupMillisFlow: Flow<Long> = context.therapyDataStore.data.map { prefs ->
        prefs[Keys.LAST_AUTO_BACKUP_MILLIS] ?: 0L
    }

    val autoBackupUriFlow: Flow<String?> = context.therapyDataStore.data.map { prefs ->
        prefs[Keys.AUTO_BACKUP_URI]?.takeIf { it.isNotBlank() }
    }

    val sensorReadingsRawFlow: Flow<String?> = context.therapyDataStore.data.map { prefs ->
        prefs[Keys.SENSOR_READINGS]
    }

    val sensorMaxReadingsLimitFlow: Flow<Int> = context.therapyDataStore.data.map { prefs ->
        (prefs[Keys.SENSOR_MAX_READINGS_LIMIT] ?: SensorImportParser.DEFAULT_MAX_STORED_READINGS)
            .coerceIn(500, SensorImportParser.MAX_CONFIGURABLE_READINGS)
    }

    val libreViewTreeUriFlow: Flow<String?> = context.therapyDataStore.data.map { prefs ->
        prefs[Keys.LIBREVIEW_TREE_URI]?.takeIf { it.isNotBlank() }
    }

    val libreViewTreeLabelFlow: Flow<String?> = context.therapyDataStore.data.map { prefs ->
        prefs[Keys.LIBREVIEW_TREE_LABEL]?.takeIf { it.isNotBlank() }
    }

    val libreViewLastImportedFileFlow: Flow<LastImportedSensorFile?> = context.therapyDataStore.data.map { prefs ->
        LastImportedSensorFile.decode(prefs[Keys.LIBREVIEW_LAST_IMPORT_JSON])
    }

    val advicePreferencesFlow: Flow<AdvicePreferencesState> = context.therapyDataStore.data.map { prefs ->
        val favs = (prefs[Keys.ADVICE_FAVORITE_CARD_IDS] ?: "")
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        val muted = (prefs[Keys.ADVICE_MUTED_CATEGORIES] ?: "")
            .split("|")
            .mapNotNull { token ->
                val cleaned = token.trim()
                PatternCategory.entries.firstOrNull { it.name == cleaned }
            }
            .toSet()
        val notified = (prefs[Keys.ADVICE_NOTIFIED_SIGNATURES] ?: "")
            .split("|")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        AdvicePreferencesState(
            favoriteCardIds = favs,
            contextualAlertsEnabled = prefs[Keys.ADVICE_CONTEXTUAL_ENABLED] ?: true,
            mutedCategories = muted,
            notifiedSignatures = notified
        )
    }

    val deviceReminderConfigFlow: Flow<DeviceReminderConfig> = context.therapyDataStore.data.map { prefs ->
        DeviceReminderPlanner.decodeJson(prefs[Keys.DEVICE_REMINDERS_JSON])
    }

    val emergencyCardDataFlow: Flow<EmergencyCardData> = context.therapyDataStore.data.map { prefs ->
        EmergencyCardCodec.decodeJson(prefs[Keys.EMERGENCY_CARD_JSON])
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
        val presets = decodePresetsJson(prefs[Keys.EXTENDED_BOLUS_PRESETS])
        TherapySettings(
            glucoseUnit = unit,
            carbRatioGramsPerUnit = prefs[Keys.CARB_RATIO] ?: defaults.carbRatioGramsPerUnit,
            correctionFactorMgDlPerUnit = prefs[Keys.CORRECTION_FACTOR] ?: defaults.correctionFactorMgDlPerUnit,
            targetGlucoseMgDl = prefs[Keys.TARGET_GLUCOSE] ?: defaults.targetGlucoseMgDl,
            roundingStep = step,
            insulinDurationHours = (prefs[Keys.INSULIN_DURATION_HOURS] ?: defaults.insulinDurationHours).coerceIn(3, 6),
            carbRatioSchedules = schedules,
            useInsulinPump = prefs[Keys.USE_INSULIN_PUMP] ?: defaults.useInsulinPump,
            highDoseConfirmationThresholdUnits = (prefs[Keys.HIGH_DOSE_THRESHOLD]
                ?: defaults.highDoseConfirmationThresholdUnits).coerceIn(1.0, 100.0),
            antiStackingIobThresholdUnits = (prefs[Keys.ANTI_STACKING_THRESHOLD]
                ?: defaults.antiStackingIobThresholdUnits).coerceIn(0.1, 50.0),
            enableTwoHourGlucoseReminder = prefs[Keys.ENABLE_2H_REMINDER]
                ?: defaults.enableTwoHourGlucoseReminder,
            extendedBolusPresets = presets
        )
    }

    suspend fun getCurrentSettings(): TherapySettings = settingsFlow.first()

    suspend fun saveFullSettings(settings: TherapySettings) {
        context.therapyDataStore.edit {
            it[Keys.CARB_RATIO] = settings.carbRatioGramsPerUnit.coerceIn(1.0, 100.0)
            it[Keys.CORRECTION_FACTOR] = settings.correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0)
            it[Keys.TARGET_GLUCOSE] = settings.targetGlucoseMgDl.coerceIn(70, 200)
            it[Keys.ROUNDING_STEP] = settings.roundingStep.name
            it[Keys.GLUCOSE_UNIT] = settings.glucoseUnit.name
            it[Keys.INSULIN_DURATION_HOURS] = settings.insulinDurationHours.coerceIn(3, 6)
            it[Keys.CARB_RATIO_SCHEDULES] = encodeSchedulesJson(settings.carbRatioSchedules)
            it[Keys.USE_INSULIN_PUMP] = settings.useInsulinPump
            it[Keys.HIGH_DOSE_THRESHOLD] = settings.highDoseConfirmationThresholdUnits.coerceIn(1.0, 100.0)
            it[Keys.ANTI_STACKING_THRESHOLD] = settings.antiStackingIobThresholdUnits.coerceIn(0.1, 50.0)
            it[Keys.ENABLE_2H_REMINDER] = settings.enableTwoHourGlucoseReminder
            it[Keys.EXTENDED_BOLUS_PRESETS] = encodePresetsJson(settings.extendedBolusPresets)
        }
    }

    suspend fun saveParameters(
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit,
        carbRatioSchedules: List<CarbRatioSchedule> = emptyList(),
        useInsulinPump: Boolean? = null,
        highDoseConfirmationThresholdUnits: Double? = null,
        enableTwoHourGlucoseReminder: Boolean? = null,
        extendedBolusPresets: List<ExtendedBolusPreset>? = null
    ) {
        context.therapyDataStore.edit {
            it[Keys.CARB_RATIO] = carbRatioGramsPerUnit.coerceIn(1.0, 100.0)
            it[Keys.CORRECTION_FACTOR] = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0)
            it[Keys.TARGET_GLUCOSE] = targetGlucoseMgDl.coerceIn(70, 200)
            it[Keys.ROUNDING_STEP] = roundingStep.name
            it[Keys.GLUCOSE_UNIT] = glucoseUnit.name
            it[Keys.CARB_RATIO_SCHEDULES] = encodeSchedulesJson(carbRatioSchedules)
            useInsulinPump?.let { flag -> it[Keys.USE_INSULIN_PUMP] = flag }
            highDoseConfirmationThresholdUnits?.let { t ->
                it[Keys.HIGH_DOSE_THRESHOLD] = t.coerceIn(1.0, 100.0)
            }
            enableTwoHourGlucoseReminder?.let { flag -> it[Keys.ENABLE_2H_REMINDER] = flag }
            extendedBolusPresets?.let { list -> it[Keys.EXTENDED_BOLUS_PRESETS] = encodePresetsJson(list) }
        }
    }

    suspend fun setInsulinDurationHours(hours: Int) {
        context.therapyDataStore.edit {
            it[Keys.INSULIN_DURATION_HOURS] = hours.coerceIn(3, 6)
        }
    }

    suspend fun saveExtendedBolusPresets(presets: List<ExtendedBolusPreset>) {
        context.therapyDataStore.edit {
            it[Keys.EXTENDED_BOLUS_PRESETS] = encodePresetsJson(presets)
        }
    }

    suspend fun saveSafetyAndModePreferences(
        useInsulinPump: Boolean,
        highDoseThresholdUnits: Double,
        enableTwoHourGlucoseReminder: Boolean,
        antiStackingThresholdUnits: Double? = null
    ) {
        context.therapyDataStore.edit {
            it[Keys.USE_INSULIN_PUMP] = useInsulinPump
            it[Keys.HIGH_DOSE_THRESHOLD] = highDoseThresholdUnits.coerceIn(1.0, 100.0)
            antiStackingThresholdUnits?.let { t ->
                it[Keys.ANTI_STACKING_THRESHOLD] = t.coerceIn(0.1, 50.0)
            }
            it[Keys.ENABLE_2H_REMINDER] = enableTwoHourGlucoseReminder
        }
    }

    suspend fun saveFavoriteMeals(meals: List<FavoriteMeal>) {
        context.therapyDataStore.edit {
            it[Keys.FAVORITE_MEALS] = FavoriteMealsCodec.encode(meals)
        }
    }

    suspend fun getFavoriteMeals(): List<FavoriteMeal> = favoriteMealsFlow.first()

    suspend fun saveParameterHistoryRaw(rawJson: String) {
        context.therapyDataStore.edit {
            it[Keys.PARAMETER_HISTORY] = rawJson
        }
    }

    suspend fun getParameterHistoryRaw(): String? = parameterHistoryRawFlow.first()

    suspend fun setLastAutoBackupMillis(millis: Long) {
        context.therapyDataStore.edit {
            it[Keys.LAST_AUTO_BACKUP_MILLIS] = millis
        }
    }

    suspend fun setAutoBackupUri(uri: String?) {
        context.therapyDataStore.edit {
            if (uri.isNullOrBlank()) it.remove(Keys.AUTO_BACKUP_URI)
            else it[Keys.AUTO_BACKUP_URI] = uri
        }
    }

    suspend fun getAutoBackupUri(): String? = autoBackupUriFlow.first()

    suspend fun getLegacySensorReadingsRaw(): String? = sensorReadingsRawFlow.first()

    suspend fun saveSensorReadingsRaw(rawJson: String) {
        context.therapyDataStore.edit {
            it[Keys.SENSOR_READINGS] = rawJson
        }
    }

    suspend fun saveSensorMaxReadingsLimit(limit: Int) {
        context.therapyDataStore.edit {
            it[Keys.SENSOR_MAX_READINGS_LIMIT] = limit.coerceIn(500, SensorImportParser.MAX_CONFIGURABLE_READINGS)
        }
    }

    suspend fun saveLibreViewFolder(uriString: String?, label: String?) {
        context.therapyDataStore.edit {
            if (uriString.isNullOrBlank()) {
                it.remove(Keys.LIBREVIEW_TREE_URI)
                it.remove(Keys.LIBREVIEW_TREE_LABEL)
            } else {
                it[Keys.LIBREVIEW_TREE_URI] = uriString
                it[Keys.LIBREVIEW_TREE_LABEL] = label?.takeIf { s -> s.isNotBlank() } ?: "Cartella selezionata"
            }
        }
    }

    suspend fun saveLibreViewLastImportedFile(record: LastImportedSensorFile?) {
        context.therapyDataStore.edit {
            if (record == null) {
                it.remove(Keys.LIBREVIEW_LAST_IMPORT_JSON)
            } else {
                it[Keys.LIBREVIEW_LAST_IMPORT_JSON] = LastImportedSensorFile.encode(record)
            }
        }
    }

    suspend fun toggleFavoriteAdviceCard(cardId: String) {
        context.therapyDataStore.edit { prefs ->
            val current = (prefs[Keys.ADVICE_FAVORITE_CARD_IDS] ?: "")
                .split("|")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            if (!current.add(cardId)) current.remove(cardId)
            prefs[Keys.ADVICE_FAVORITE_CARD_IDS] = current.joinToString("|")
        }
    }

    suspend fun setAdviceContextualAlertsEnabled(enabled: Boolean) {
        context.therapyDataStore.edit { prefs ->
            prefs[Keys.ADVICE_CONTEXTUAL_ENABLED] = enabled
        }
    }

    suspend fun toggleMutedAdviceCategory(category: PatternCategory) {
        context.therapyDataStore.edit { prefs ->
            val current = (prefs[Keys.ADVICE_MUTED_CATEGORIES] ?: "")
                .split("|")
                .mapNotNull { t -> PatternCategory.entries.firstOrNull { it.name == t.trim() } }
                .toMutableSet()
            if (!current.add(category)) current.remove(category)
            prefs[Keys.ADVICE_MUTED_CATEGORIES] = current.joinToString("|") { it.name }
        }
    }

    suspend fun markAdviceSignatureNotified(signature: String) {
        if (signature.isBlank()) return
        context.therapyDataStore.edit { prefs ->
            val current = (prefs[Keys.ADVICE_NOTIFIED_SIGNATURES] ?: "")
                .split("|")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableList()
            if (signature !in current) {
                current.add(signature)
                if (current.size > 100) current.removeAt(0)
                prefs[Keys.ADVICE_NOTIFIED_SIGNATURES] = current.joinToString("|")
            }
        }
    }

    suspend fun clearNotifiedAdviceHistory() {
        context.therapyDataStore.edit { prefs ->
            prefs.remove(Keys.ADVICE_NOTIFIED_SIGNATURES)
        }
    }

    suspend fun getDeviceReminderConfig(): DeviceReminderConfig = deviceReminderConfigFlow.first()

    suspend fun saveDeviceReminderConfig(config: DeviceReminderConfig) {
        context.therapyDataStore.edit { prefs ->
            prefs[Keys.DEVICE_REMINDERS_JSON] = DeviceReminderPlanner.encodeJson(config)
        }
    }

    suspend fun saveEmergencyCardData(card: EmergencyCardData) {
        context.therapyDataStore.edit { prefs ->
            prefs[Keys.EMERGENCY_CARD_JSON] = EmergencyCardCodec.encodeJson(card)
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
                } else null
                val target = if (obj.has("targetGlucoseMgDl") && !obj.isNull("targetGlucoseMgDl")) {
                    obj.optInt("targetGlucoseMgDl", -1).takeIf { it in 70..200 }
                } else null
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

    private fun encodePresetsJson(presets: List<ExtendedBolusPreset>): String {
        val arr = JSONArray()
        presets
            .filter { !it.isBuiltIn && it.label.isNotBlank() }
            .take(ExtendedBolusPresets.MAX_CUSTOM_PRESETS)
            .forEach { preset ->
                arr.put(
                    JSONObject().apply {
                        put("id", preset.id.trim().ifBlank { "custom_${preset.label.hashCode()}" }.take(64))
                        put("label", preset.label.trim().take(40))
                        put("immediatePercent", preset.immediatePercent.coerceIn(0, 100))
                        put("durationHours", preset.durationHours.coerceIn(1, 3))
                    }
                )
            }
        return arr.toString()
    }

    private fun decodePresetsJson(raw: String?): List<ExtendedBolusPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val label = obj.optString("label").trim().take(40)
                if (label.isEmpty()) return@mapNotNull null
                ExtendedBolusPreset(
                    id = obj.optString("id").trim().ifBlank { "custom_$idx" }.take(64),
                    label = label,
                    immediatePercent = obj.optInt("immediatePercent", 60).coerceIn(0, 100),
                    durationHours = obj.optInt("durationHours", 2).coerceIn(1, 3),
                    isBuiltIn = false
                )
            }.take(ExtendedBolusPresets.MAX_CUSTOM_PRESETS)
        }.getOrDefault(emptyList())
    }
}
