package com.example.data

import java.util.Locale
import kotlin.math.roundToInt

enum class TrendArrow(val symbol: String, val labelIt: String, val angleDegrees: Float) {
    RISING_FAST("↑", "Salita rapida", -90f),
    RISING("↗", "In salita", -45f),
    STABLE("→", "Stabile", 0f),
    FALLING("↘", "In discesa", 45f),
    FALLING_FAST("↓", "Discesa rapida", 90f),
    UNKNOWN("•", "Andamento n.d.", 0f)
}

enum class ReadingSource(val labelIt: String, val shortLabel: String) {
    LIBRELINK_NOTIFICATION("LibreLink 2 (Notifica Locale)", "LibreLink 2"),
    LOCAL_BROADCAST("LibreLink 2 (Broadcast Locale)", "Broadcast"),
    NFC_SENSOR("Sensore NFC Libre", "NFC"),
    BLE_SENSOR("Bluetooth LE Locale", "BLE"),
    MANUAL_TEST("Test Locale", "Test")
}

enum class GlucoseUnit(val unitLabel: String) {
    MG_DL("mg/dL"),
    MMOL_L("mmol/L")
}

enum class GlucoseStatus(val labelIt: String) {
    CRITICAL_LOW("Ipoglicemia critica"),
    LOW("Ipoglicemia"),
    IN_RANGE("Nel target"),
    HIGH("Iperglicemia"),
    CRITICAL_HIGH("Iperglicemia elevata")
}

enum class InsulinType(val labelIt: String, val shortLabel: String) {
    RAPID("Rapida (Bolo)", "Rapida"),
    BASAL("Basale (Lenta)", "Basale"),
    CORRECTION("Correzione", "Correzione"),
    OTHER("Nota / Pasto", "Nota")
}

data class UserSettings(
    val unit: GlucoseUnit = GlucoseUnit.MG_DL,
    val lowThresholdMgDl: Int = 70,
    val highThresholdMgDl: Int = 180,
    val criticalLowMgDl: Int = 55,
    val criticalHighMgDl: Int = 250,
    val persistentNotificationEnabled: Boolean = true,
    val publicLockscreenEnabled: Boolean = true,
    val alertsEnabled: Boolean = true,
    val dynamicStatusBarIcon: Boolean = true,
    val monitoredPackagePrefixes: String =
        "com.freestylelibre,com.librelink,com.abbott,glucodata,dexdrip,juggluco",
    val silencedUntilMillis: Long = 0L,
    val carbRatioGramsPerUnit: Double = 10.0,
    val correctionFactorMgDlPerUnit: Double = 50.0,
    val targetGlucoseMgDl: Int = 110
)

object GlucoseFormatter {
    fun mgDlToMmol(mgDl: Int): Double = mgDl / 18.0182

    fun mmolToMgDl(mmol: Double): Int = (mmol * 18.0182).roundToInt()

    fun formatValue(valueMgDl: Int, unit: GlucoseUnit): String {
        return when (unit) {
            GlucoseUnit.MG_DL -> valueMgDl.toString()
            GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f", mgDlToMmol(valueMgDl))
        }
    }

    fun formatWithUnit(valueMgDl: Int, unit: GlucoseUnit): String {
        return "${formatValue(valueMgDl, unit)} ${unit.unitLabel}"
    }

    fun formatDelta(deltaMgDl: Int?, unit: GlucoseUnit): String? {
        if (deltaMgDl == null) return null
        return when (unit) {
            GlucoseUnit.MG_DL -> if (deltaMgDl >= 0) "+$deltaMgDl" else "$deltaMgDl"
            GlucoseUnit.MMOL_L -> {
                val deltaMmol = deltaMgDl / 18.0182
                val sign = if (deltaMmol >= 0) "+" else ""
                String.format(Locale.US, "%s%.1f", sign, deltaMmol)
            }
        }
    }

    fun evaluateStatus(valueMgDl: Int, settings: UserSettings): GlucoseStatus {
        return when {
            valueMgDl <= settings.criticalLowMgDl -> GlucoseStatus.CRITICAL_LOW
            valueMgDl < settings.lowThresholdMgDl -> GlucoseStatus.LOW
            valueMgDl >= settings.criticalHighMgDl -> GlucoseStatus.CRITICAL_HIGH
            valueMgDl > settings.highThresholdMgDl -> GlucoseStatus.HIGH
            else -> GlucoseStatus.IN_RANGE
        }
    }

    fun formatElapsedTime(timestampMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diffSeconds = ((nowMillis - timestampMillis) / 1000L).coerceAtLeast(0L)
        return when {
            diffSeconds < 45L -> "Adesso"
            diffSeconds < 60L -> "${diffSeconds}s fa"
            diffSeconds < 3600L -> "${diffSeconds / 60L} min fa"
            diffSeconds < 86400L -> "${diffSeconds / 3600L} h fa"
            else -> "${diffSeconds / 86400L} g fa"
        }
    }
}
