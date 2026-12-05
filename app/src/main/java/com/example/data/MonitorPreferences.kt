package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "librepulse_preferences")

class MonitorPreferences(private val context: Context) {

    private object Keys {
        val UNIT = stringPreferencesKey("glucose_unit")
        val LOW_THRESHOLD = intPreferencesKey("low_threshold_mgdl")
        val HIGH_THRESHOLD = intPreferencesKey("high_threshold_mgdl")
        val CRITICAL_LOW = intPreferencesKey("critical_low_mgdl")
        val CRITICAL_HIGH = intPreferencesKey("critical_high_mgdl")
        val PERSISTENT_NOTIFICATION = booleanPreferencesKey("persistent_notification")
        val PUBLIC_LOCKSCREEN = booleanPreferencesKey("public_lockscreen")
        val ALERTS_ENABLED = booleanPreferencesKey("alerts_enabled")
        val DYNAMIC_ICON = booleanPreferencesKey("dynamic_statusbar_icon")
        val MONITORED_PACKAGES = stringPreferencesKey("monitored_packages")
        val SILENCED_UNTIL = longPreferencesKey("silenced_until_millis")
        val CARB_RATIO = doublePreferencesKey("carb_ratio_g_per_u")
        val CORRECTION_FACTOR = doublePreferencesKey("correction_factor_mgdl_per_u")
        val TARGET_GLUCOSE = intPreferencesKey("target_glucose_mgdl")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val unitName = prefs[Keys.UNIT] ?: GlucoseUnit.MG_DL.name
        val unit = runCatching { GlucoseUnit.valueOf(unitName) }.getOrDefault(GlucoseUnit.MG_DL)
        val defaults = UserSettings()
        UserSettings(
            unit = unit,
            lowThresholdMgDl = prefs[Keys.LOW_THRESHOLD] ?: defaults.lowThresholdMgDl,
            highThresholdMgDl = prefs[Keys.HIGH_THRESHOLD] ?: defaults.highThresholdMgDl,
            criticalLowMgDl = prefs[Keys.CRITICAL_LOW] ?: defaults.criticalLowMgDl,
            criticalHighMgDl = prefs[Keys.CRITICAL_HIGH] ?: defaults.criticalHighMgDl,
            persistentNotificationEnabled =
                prefs[Keys.PERSISTENT_NOTIFICATION] ?: defaults.persistentNotificationEnabled,
            publicLockscreenEnabled =
                prefs[Keys.PUBLIC_LOCKSCREEN] ?: defaults.publicLockscreenEnabled,
            alertsEnabled = prefs[Keys.ALERTS_ENABLED] ?: defaults.alertsEnabled,
            dynamicStatusBarIcon = prefs[Keys.DYNAMIC_ICON] ?: defaults.dynamicStatusBarIcon,
            monitoredPackagePrefixes =
                prefs[Keys.MONITORED_PACKAGES] ?: defaults.monitoredPackagePrefixes,
            silencedUntilMillis = prefs[Keys.SILENCED_UNTIL] ?: 0L,
            carbRatioGramsPerUnit = prefs[Keys.CARB_RATIO] ?: defaults.carbRatioGramsPerUnit,
            correctionFactorMgDlPerUnit = prefs[Keys.CORRECTION_FACTOR] ?: defaults.correctionFactorMgDlPerUnit,
            targetGlucoseMgDl = prefs[Keys.TARGET_GLUCOSE] ?: defaults.targetGlucoseMgDl
        )
    }

    suspend fun getCurrentSettings(): UserSettings = settingsFlow.first()

    suspend fun setUnit(unit: GlucoseUnit) {
        context.dataStore.edit { it[Keys.UNIT] = unit.name }
    }

    suspend fun setThresholds(lowMgDl: Int, highMgDl: Int) {
        context.dataStore.edit {
            it[Keys.LOW_THRESHOLD] = lowMgDl.coerceIn(50, 110)
            it[Keys.HIGH_THRESHOLD] = highMgDl.coerceIn(130, 300)
        }
    }

    suspend fun setPersistentNotificationEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PERSISTENT_NOTIFICATION] = enabled }
    }

    suspend fun setPublicLockscreenEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PUBLIC_LOCKSCREEN] = enabled }
    }

    suspend fun setAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ALERTS_ENABLED] = enabled }
    }

    suspend fun setDynamicStatusBarIcon(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DYNAMIC_ICON] = enabled }
    }

    suspend fun setMonitoredPackages(packagesCsv: String) {
        context.dataStore.edit {
            it[Keys.MONITORED_PACKAGES] = packagesCsv.trim()
        }
    }

    suspend fun silenceAlertsForMinutes(minutes: Int) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        context.dataStore.edit { it[Keys.SILENCED_UNTIL] = until }
    }

    suspend fun clearSilence() {
        context.dataStore.edit { it[Keys.SILENCED_UNTIL] = 0L }
    }

    suspend fun setBolusParameters(
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int
    ) {
        context.dataStore.edit {
            it[Keys.CARB_RATIO] = carbRatioGramsPerUnit.coerceIn(1.0, 100.0)
            it[Keys.CORRECTION_FACTOR] = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0)
            it[Keys.TARGET_GLUCOSE] = targetGlucoseMgDl.coerceIn(70, 180)
        }
    }
}
