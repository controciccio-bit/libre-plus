package com.example.data

import com.example.data.MiniJson.optArray
import com.example.data.MiniJson.optLong
import com.example.data.MiniJson.optString
import java.util.Locale

data class ParameterChangeEntry(
    val timestampMillis: Long,
    val parameterName: String,
    val oldValue: String,
    val newValue: String
)

object ParameterChangeTracker {
    private fun fmt(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.US, "%.1f", v)

    fun diff(
        old: TherapySettings,
        new: TherapySettings,
        timestampMillis: Long = System.currentTimeMillis()
    ): List<ParameterChangeEntry> {
        val changes = mutableListOf<ParameterChangeEntry>()
        if (old.carbRatioGramsPerUnit != new.carbRatioGramsPerUnit) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Rapporto I:C",
                    "1:${fmt(old.carbRatioGramsPerUnit)}g",
                    "1:${fmt(new.carbRatioGramsPerUnit)}g"
                )
            )
        }
        if (old.correctionFactorMgDlPerUnit != new.correctionFactorMgDlPerUnit) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "ISF",
                    "${fmt(old.correctionFactorMgDlPerUnit)} mg/dL/U",
                    "${fmt(new.correctionFactorMgDlPerUnit)} mg/dL/U"
                )
            )
        }
        if (old.targetGlucoseMgDl != new.targetGlucoseMgDl) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Glicemia Target",
                    "${old.targetGlucoseMgDl} mg/dL",
                    "${new.targetGlucoseMgDl} mg/dL"
                )
            )
        }
        if (old.insulinDurationHours != new.insulinDurationHours) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Durata insulina (DIA)",
                    "${old.insulinDurationHours} h",
                    "${new.insulinDurationHours} h"
                )
            )
        }
        if (old.roundingStep != new.roundingStep) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Arrotondamento penna",
                    old.roundingStep.labelIt,
                    new.roundingStep.labelIt
                )
            )
        }
        if (old.glucoseUnit != new.glucoseUnit) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Unità glicemia",
                    old.glucoseUnit.unitLabel,
                    new.glucoseUnit.unitLabel
                )
            )
        }
        if (old.useInsulinPump != new.useInsulinPump) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Modalità erogazione",
                    old.activeDeliveryMode.labelIt,
                    new.activeDeliveryMode.labelIt
                )
            )
        }
        if (old.highDoseConfirmationThresholdUnits != new.highDoseConfirmationThresholdUnits) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Soglia conferma dose alta",
                    "${fmt(old.highDoseConfirmationThresholdUnits)} U",
                    "${fmt(new.highDoseConfirmationThresholdUnits)} U"
                )
            )
        }
        if (old.antiStackingIobThresholdUnits != new.antiStackingIobThresholdUnits) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Soglia anti-sovrapposizione IOB",
                    "${fmt(old.antiStackingIobThresholdUnits)} U",
                    "${fmt(new.antiStackingIobThresholdUnits)} U"
                )
            )
        }
        if (old.enableTwoHourGlucoseReminder != new.enableTwoHourGlucoseReminder) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Promemoria glicemia 2h",
                    if (old.enableTwoHourGlucoseReminder) "Attivo" else "Spento",
                    if (new.enableTwoHourGlucoseReminder) "Attivo" else "Spento"
                )
            )
        }
        if (old.carbRatioSchedules != new.carbRatioSchedules) {
            changes.add(
                ParameterChangeEntry(
                    timestampMillis,
                    "Fasce orarie",
                    "${old.carbRatioSchedules.size} fasce",
                    "${new.carbRatioSchedules.size} fasce"
                )
            )
        }
        return changes
    }
}

object ParameterChangeCodec {
    const val MAX_HISTORY_ENTRIES = 100

    fun encode(entries: List<ParameterChangeEntry>): String {
        val list = entries
            .sortedByDescending { it.timestampMillis }
            .take(MAX_HISTORY_ENTRIES)
            .map { e ->
                linkedMapOf<String, Any?>(
                    "ts" to e.timestampMillis,
                    "name" to e.parameterName.take(80),
                    "old" to e.oldValue.take(80),
                    "new" to e.newValue.take(80)
                )
            }
        return MiniJson.encode(linkedMapOf("entries" to list))
    }

    fun decode(raw: String?): List<ParameterChangeEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val root = MiniJson.parseObject(raw)
            val arr = root.optArray("entries") ?: return emptyList()
            arr.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val obj = item as? Map<String, Any?> ?: return@mapNotNull null
                val name = obj.optString("name").trim()
                if (name.isEmpty()) return@mapNotNull null
                ParameterChangeEntry(
                    timestampMillis = obj.optLong("ts", 0L),
                    parameterName = name,
                    oldValue = obj.optString("old"),
                    newValue = obj.optString("new")
                )
            }.sortedByDescending { it.timestampMillis }.take(MAX_HISTORY_ENTRIES)
        }.getOrDefault(emptyList())
    }
}
