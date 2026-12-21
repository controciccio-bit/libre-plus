package com.example.data

import com.example.data.MiniJson.optArray
import com.example.data.MiniJson.optBoolean
import com.example.data.MiniJson.optDouble
import com.example.data.MiniJson.optDoubleOrNull
import com.example.data.MiniJson.optInt
import com.example.data.MiniJson.optIntOrNull
import com.example.data.MiniJson.optLong
import com.example.data.MiniJson.optLongOrNull
import com.example.data.MiniJson.optObject
import com.example.data.MiniJson.optString
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GlucoPulseBackupPayload(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val settings: TherapySettings,
    val mealLogs: List<MealLogEntity>,
    val favoriteMeals: List<FavoriteMeal> = emptyList(),
    val parameterHistoryRaw: String? = null
) {
    val summaryIt: String
        get() = buildString {
            append("${mealLogs.size} voci di diario, ${settings.carbRatioSchedules.size} fasce orarie, ${settings.extendedBolusPresets.size} preimpostazioni personalizzate")
            if (favoriteMeals.isNotEmpty()) append(", ${favoriteMeals.size} pasti preferiti")
        }
}

object BackupManager {
    const val APP_SIGNATURE = "GlucoPulse"
    const val CURRENT_SCHEMA_VERSION = 1

    fun exportBackupJson(
        settings: TherapySettings,
        logs: List<MealLogEntity>,
        exportedAtMillis: Long = System.currentTimeMillis(),
        favoriteMeals: List<FavoriteMeal> = emptyList(),
        parameterHistoryRaw: String? = null
    ): String {
        val root = linkedMapOf<String, Any?>(
            "app" to APP_SIGNATURE,
            "schemaVersion" to CURRENT_SCHEMA_VERSION,
            "exportedAtMillis" to exportedAtMillis,
            "settings" to encodeSettings(settings),
            "mealLogs" to encodeMealLogs(logs)
        )
        if (favoriteMeals.isNotEmpty()) {
            root["favoriteMeals"] = FavoriteMealsCodec.encodeAsList(favoriteMeals)
        }
        if (!parameterHistoryRaw.isNullOrBlank()) {
            root["parameterHistoryRaw"] = parameterHistoryRaw
        }
        return MiniJson.encode(root, pretty = true)
    }

    fun parseAndValidateBackup(rawJson: String): Result<GlucoPulseBackupPayload> {
        return runCatching {
            val trimmed = rawJson.trim()
            require(trimmed.isNotEmpty()) { "Il file di backup è vuoto." }
            val root = MiniJson.parseObject(trimmed)
            val app = root.optString("app", "")
            require(app == APP_SIGNATURE) {
                "File non riconosciuto: non sembra un backup valido di GlucoPulse."
            }
            val version = root.optInt("schemaVersion", -1)
            require(version in 1..CURRENT_SCHEMA_VERSION) {
                "Versione backup non supportata ($version)."
            }
            val exportedAt = root.optLong("exportedAtMillis", 0L)
            require(exportedAt >= 0L) { "Timestamp backup non valido." }

            val settingsObj = root.optObject("settings")
                ?: throw IllegalArgumentException("Sezione parametri mancante nel backup.")
            val settings = decodeSettings(settingsObj)

            val logsArr = root.optArray("mealLogs")
                ?: throw IllegalArgumentException("Sezione diario mancante nel backup.")
            val logs = decodeMealLogs(logsArr)

            val favoriteMeals = FavoriteMealsCodec.decodeList(root.optArray("favoriteMeals"))
            val parameterHistoryRaw = root.optString("parameterHistoryRaw").takeIf { it.isNotBlank() }

            GlucoPulseBackupPayload(
                schemaVersion = version,
                exportedAtMillis = exportedAt,
                settings = settings,
                mealLogs = logs,
                favoriteMeals = favoriteMeals,
                parameterHistoryRaw = parameterHistoryRaw
            )
        }
    }

    private fun encodeSettings(settings: TherapySettings): Map<String, Any?> = linkedMapOf(
        "glucoseUnit" to settings.glucoseUnit.name,
        "carbRatioGramsPerUnit" to settings.carbRatioGramsPerUnit,
        "correctionFactorMgDlPerUnit" to settings.correctionFactorMgDlPerUnit,
        "targetGlucoseMgDl" to settings.targetGlucoseMgDl,
        "roundingStep" to settings.roundingStep.name,
        "insulinDurationHours" to settings.insulinDurationHours,
        "useInsulinPump" to settings.useInsulinPump,
        "highDoseConfirmationThresholdUnits" to settings.highDoseConfirmationThresholdUnits,
        "antiStackingIobThresholdUnits" to settings.antiStackingIobThresholdUnits,
        "enableTwoHourGlucoseReminder" to settings.enableTwoHourGlucoseReminder,
        "carbRatioSchedules" to settings.carbRatioSchedules.take(CarbRatioSchedule.MAX_SCHEDULES).map { slot ->
            linkedMapOf<String, Any?>(
                "id" to slot.id,
                "label" to slot.label,
                "startMinutes" to slot.startMinutes,
                "endMinutes" to slot.endMinutes,
                "carbRatioGramsPerUnit" to slot.carbRatioGramsPerUnit
            ).apply {
                slot.correctionFactorMgDlPerUnit?.let { put("correctionFactorMgDlPerUnit", it) }
                slot.targetGlucoseMgDl?.let { put("targetGlucoseMgDl", it) }
            }
        },
        "extendedBolusPresets" to settings.extendedBolusPresets.filter { !it.isBuiltIn }
            .take(ExtendedBolusPresets.MAX_CUSTOM_PRESETS)
            .map { preset ->
                linkedMapOf<String, Any?>(
                    "id" to preset.id,
                    "label" to preset.label,
                    "immediatePercent" to preset.immediatePercent,
                    "durationHours" to preset.durationHours
                )
            }
    )

    private fun decodeSettings(obj: Map<String, Any?>): TherapySettings {
        val unitName = obj.optString("glucoseUnit", GlucoseUnit.MG_DL.name)
        val unit = GlucoseUnit.entries.firstOrNull { it.name == unitName }
            ?: throw IllegalArgumentException("Unità glicemia non valida nel backup: $unitName")

        val stepName = obj.optString("roundingStep", PenRoundingStep.HALF.name)
        val step = PenRoundingStep.entries.firstOrNull { it.name == stepName }
            ?: throw IllegalArgumentException("Step penna non valido nel backup: $stepName")

        val icr = obj.optDouble("carbRatioGramsPerUnit", Double.NaN)
        require(!icr.isNaN() && icr in 1.0..100.0) { "Rapporto I:C fuori dai limiti nel backup." }

        val isf = obj.optDouble("correctionFactorMgDlPerUnit", Double.NaN)
        require(!isf.isNaN() && isf in 5.0..250.0) { "Fattore ISF fuori dai limiti nel backup." }

        val target = obj.optInt("targetGlucoseMgDl", -1)
        require(target in 70..200) { "Glicemia target fuori dai limiti nel backup." }

        val dia = obj.optInt("insulinDurationHours", 5).coerceIn(3, 6)
        val usePump = obj.optBoolean("useInsulinPump", false)
        val highThreshold = obj.optDouble("highDoseConfirmationThresholdUnits", 10.0)
            .takeIf { !it.isNaN() }?.coerceIn(1.0, 100.0) ?: 10.0
        val antiStacking = obj.optDouble("antiStackingIobThresholdUnits", 1.5)
            .takeIf { !it.isNaN() }?.coerceIn(0.1, 50.0) ?: 1.5
        val reminder2h = obj.optBoolean("enableTwoHourGlucoseReminder", true)

        val schedules = mutableListOf<CarbRatioSchedule>()
        obj.optArray("carbRatioSchedules")?.take(CarbRatioSchedule.MAX_SCHEDULES)?.forEach { item ->
            @Suppress("UNCHECKED_CAST")
            val s = item as? Map<String, Any?> ?: return@forEach
            val label = s.optString("label").trim().take(40)
            val start = s.optInt("startMinutes", -1)
            val end = s.optInt("endMinutes", -1)
            val ratio = s.optDouble("carbRatioGramsPerUnit", -1.0)
            if (label.isEmpty() || start !in 0..1439 || end !in 0..1439 || start == end || ratio !in 1.0..100.0) {
                return@forEach
            }
            val slotIsf = s.optDoubleOrNull("correctionFactorMgDlPerUnit")?.takeIf { it in 5.0..250.0 }
            val slotTarget = s.optIntOrNull("targetGlucoseMgDl")?.takeIf { it in 70..200 }
            schedules.add(
                CarbRatioSchedule(
                    id = s.optString("id").trim().ifBlank { "${start}_${end}" }.take(64),
                    label = label,
                    startMinutes = start,
                    endMinutes = end,
                    carbRatioGramsPerUnit = ratio,
                    correctionFactorMgDlPerUnit = slotIsf,
                    targetGlucoseMgDl = slotTarget
                )
            )
        }

        val presets = mutableListOf<ExtendedBolusPreset>()
        obj.optArray("extendedBolusPresets")?.take(ExtendedBolusPresets.MAX_CUSTOM_PRESETS)?.forEachIndexed { i, item ->
            @Suppress("UNCHECKED_CAST")
            val p = item as? Map<String, Any?> ?: return@forEachIndexed
            val label = p.optString("label").trim().take(40)
            if (label.isEmpty()) return@forEachIndexed
            presets.add(
                ExtendedBolusPreset(
                    id = p.optString("id").trim().ifBlank { "custom_$i" }.take(64),
                    label = label,
                    immediatePercent = p.optInt("immediatePercent", 60).coerceIn(0, 100),
                    durationHours = p.optInt("durationHours", 2).coerceIn(1, 3),
                    isBuiltIn = false
                )
            )
        }

        return TherapySettings(
            glucoseUnit = unit,
            carbRatioGramsPerUnit = icr,
            correctionFactorMgDlPerUnit = isf,
            targetGlucoseMgDl = target,
            roundingStep = step,
            insulinDurationHours = dia,
            carbRatioSchedules = schedules.sortedBy { it.startMinutes },
            useInsulinPump = usePump,
            highDoseConfirmationThresholdUnits = highThreshold,
            antiStackingIobThresholdUnits = antiStacking,
            enableTwoHourGlucoseReminder = reminder2h,
            extendedBolusPresets = presets
        )
    }

    private fun encodeMealLogs(logs: List<MealLogEntity>): List<Map<String, Any?>> = logs.map { log ->
        linkedMapOf<String, Any?>(
            "title" to log.title,
            "recognizedItemsSummary" to log.recognizedItemsSummary,
            "estimatedCarbsGrams" to log.estimatedCarbsGrams,
            "insulinUnits" to log.insulinUnits,
            "category" to log.category.name,
            "usedCamera" to log.usedCamera,
            "note" to log.note,
            "timestampMillis" to log.timestampMillis,
            "isExtendedBolus" to log.isExtendedBolus,
            "immediatePercent" to log.immediatePercent,
            "immediateUnits" to log.immediateUnits,
            "extendedUnits" to log.extendedUnits,
            "extendedDurationHours" to log.extendedDurationHours,
            "secondPartStatus" to log.secondPartStatus.name,
            "secondPartLog" to log.secondPartLog,
            "deliveryModeUsed" to log.deliveryModeUsed.name,
            "twoHourReminderScheduled" to log.twoHourReminderScheduled
        ).apply {
            log.glucoseMgDl?.let { put("glucoseMgDl", it) }
            log.secondPartScheduledAtMillis?.let { put("secondPartScheduledAtMillis", it) }
            log.secondPartActionAtMillis?.let { put("secondPartActionAtMillis", it) }
            log.postMealGlucose2hMgDl?.let { put("postMealGlucose2hMgDl", it) }
            log.postMealGlucose2hAtMillis?.let { put("postMealGlucose2hAtMillis", it) }
            log.carbsUncertaintyMinGrams?.let { put("carbsUncertaintyMinGrams", it) }
            log.carbsUncertaintyMaxGrams?.let { put("carbsUncertaintyMaxGrams", it) }
            if (log.isHypoEvent) put("isHypoEvent", true)
            if (log.hypoTreatmentFood.isNotBlank()) put("hypoTreatmentFood", log.hypoTreatmentFood)
            log.hypoTreatmentCarbsGrams?.let { put("hypoTreatmentCarbsGrams", it) }
            log.hypoRecheckGlucoseMgDl?.let { put("hypoRecheckGlucoseMgDl", it) }
            log.hypoRecheckAtMillis?.let { put("hypoRecheckAtMillis", it) }
            if (log.hypoRecheckReminderScheduled) put("hypoRecheckReminderScheduled", true)
            if (log.structuredNotes.isNotBlank()) put("structuredNotes", log.structuredNotes)
            log.predictedGlucose2hMgDl?.let { put("predictedGlucose2hMgDl", it) }
            log.ketonesMmolL?.takeIf { !it.isNaN() && it in 0.0..15.0 }?.let { put("ketonesMmolL", it) }
            if (log.illnessDetails.isNotBlank()) put("illnessDetails", log.illnessDetails.trim().take(300))
        }
    }

    private fun decodeMealLogs(arr: List<Any?>): List<MealLogEntity> {
        require(arr.size <= 5_000) { "Il backup supera il limite massimo di 5000 voci." }
        val result = mutableListOf<MealLogEntity>()
        arr.forEachIndexed { i, item ->
            @Suppress("UNCHECKED_CAST")
            val obj = item as? Map<String, Any?>
                ?: throw IllegalArgumentException("Voce diario non valida alla posizione $i.")
            val ts = obj.optLong("timestampMillis", 0L)
            require(ts > 0L) { "Timestamp non valido alla voce $i." }
            val catName = obj.optString("category", DoseCategory.MEAL_BOLUS.name)
            val category = DoseCategory.entries.firstOrNull { it.name == catName } ?: DoseCategory.MEAL_BOLUS
            val units = obj.optDouble("insulinUnits", 0.0).takeIf { !it.isNaN() }?.coerceIn(0.0, 200.0) ?: 0.0
            val isExt = obj.optBoolean("isExtendedBolus", false)
            val statusName = obj.optString("secondPartStatus", SecondPartStatus.NOT_APPLICABLE.name)
            val status = SecondPartStatus.entries.firstOrNull { it.name == statusName }
                ?: if (isExt) SecondPartStatus.PENDING else SecondPartStatus.NOT_APPLICABLE
            val modeName = obj.optString("deliveryModeUsed", BolusDeliveryMode.PEN.name)
            val mode = BolusDeliveryMode.entries.firstOrNull { it.name == modeName } ?: BolusDeliveryMode.PEN

            result.add(
                MealLogEntity(
                    id = (i + 1).toLong(),
                    title = obj.optString("title").trim().ifBlank { category.labelIt }.take(120),
                    recognizedItemsSummary = obj.optString("recognizedItemsSummary").trim().take(500),
                    estimatedCarbsGrams = obj.optInt("estimatedCarbsGrams", 0).coerceIn(0, 1000),
                    insulinUnits = units,
                    category = category,
                    glucoseMgDl = obj.optIntOrNull("glucoseMgDl")?.takeIf { it in 20..600 },
                    usedCamera = obj.optBoolean("usedCamera", false),
                    note = obj.optString("note").trim().take(500),
                    timestampMillis = ts,
                    isExtendedBolus = isExt,
                    immediatePercent = obj.optInt("immediatePercent", 100).coerceIn(0, 100),
                    immediateUnits = obj.optDouble("immediateUnits", 0.0).takeIf { !it.isNaN() }?.coerceIn(0.0, 200.0) ?: 0.0,
                    extendedUnits = obj.optDouble("extendedUnits", 0.0).takeIf { !it.isNaN() }?.coerceIn(0.0, 200.0) ?: 0.0,
                    extendedDurationHours = obj.optInt("extendedDurationHours", 0).coerceIn(0, 3),
                    secondPartScheduledAtMillis = obj.optLongOrNull("secondPartScheduledAtMillis")?.takeIf { it > 0L },
                    secondPartStatus = status,
                    secondPartActionAtMillis = obj.optLongOrNull("secondPartActionAtMillis")?.takeIf { it > 0L },
                    secondPartLog = obj.optString("secondPartLog").trim().take(500),
                    deliveryModeUsed = mode,
                    postMealGlucose2hMgDl = obj.optIntOrNull("postMealGlucose2hMgDl")?.takeIf { it in 20..600 },
                    postMealGlucose2hAtMillis = obj.optLongOrNull("postMealGlucose2hAtMillis")?.takeIf { it > 0L },
                    carbsUncertaintyMinGrams = obj.optIntOrNull("carbsUncertaintyMinGrams")?.takeIf { it in 0..1000 },
                    carbsUncertaintyMaxGrams = obj.optIntOrNull("carbsUncertaintyMaxGrams")?.takeIf { it in 0..1500 },
                    twoHourReminderScheduled = obj.optBoolean("twoHourReminderScheduled", false),
                    isHypoEvent = obj.optBoolean("isHypoEvent", false),
                    hypoTreatmentFood = obj.optString("hypoTreatmentFood").trim().take(200),
                    hypoTreatmentCarbsGrams = obj.optIntOrNull("hypoTreatmentCarbsGrams")?.takeIf { it in 0..200 },
                    hypoRecheckGlucoseMgDl = obj.optIntOrNull("hypoRecheckGlucoseMgDl")?.takeIf { it in 20..600 },
                    hypoRecheckAtMillis = obj.optLongOrNull("hypoRecheckAtMillis")?.takeIf { it > 0L },
                    hypoRecheckReminderScheduled = obj.optBoolean("hypoRecheckReminderScheduled", false),
                    structuredNotes = obj.optString("structuredNotes").trim().take(100),
                    predictedGlucose2hMgDl = obj.optIntOrNull("predictedGlucose2hMgDl")?.takeIf { it in 20..600 },
                    ketonesMmolL = obj.optDoubleOrNull("ketonesMmolL")?.takeIf { !it.isNaN() && it in 0.0..15.0 },
                    illnessDetails = obj.optString("illnessDetails").trim().take(300)
                )
            )
        }
        return result.sortedByDescending { it.timestampMillis }
    }
}

object DiaryCsvExporter {
    fun buildCsv(logs: List<MealLogEntity>): String {
        val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        val header = listOf(
            "data_ora",
            "pasto",
            "categoria",
            "modalita",
            "carboidrati_g",
            "incertezza_cho_min_g",
            "incertezza_cho_max_g",
            "insulina_totale_u",
            "bolo_prolungato",
            "percentuale_immediata",
            "unita_immediate_u",
            "unita_prolungate_u",
            "durata_ore",
            "orario_previsto_seconda_parte",
            "esito_seconda_parte",
            "orario_esito_seconda_parte",
            "storico_seconda_parte",
            "glicemia_iniziale_mgdl",
            "glicemia_2h_mgdl",
            "glicemia_prevista_2h_mgdl",
            "orario_glicemia_2h",
            "evento_ipo",
            "correzione_ipo",
            "cho_ipo_g",
            "glicemia_ricontrollo_15m_mgdl",
            "orario_ricontrollo_15m",
            "note_strutturate",
            "chetoni_mmoll",
            "dettagli_malattia",
            "nota"
        ).joinToString(",")

        return buildString {
            appendLine(header)
            logs.forEach { log ->
                val isExt = log.isExtendedBolus && log.extendedUnits > 0.0
                val row = listOf(
                    isoFmt.format(Date(log.timestampMillis)),
                    log.title,
                    log.category.shortLabel,
                    log.deliveryModeUsed.labelIt,
                    log.estimatedCarbsGrams.toString(),
                    log.carbsUncertaintyMinGrams?.toString().orEmpty(),
                    log.carbsUncertaintyMaxGrams?.toString().orEmpty(),
                    String.format(Locale.US, "%.1f", log.insulinUnits),
                    if (isExt) "si" else "no",
                    if (isExt) log.immediatePercent.toString() else "100",
                    String.format(Locale.US, "%.1f", log.effectiveImmediateUnits()),
                    String.format(Locale.US, "%.1f", log.effectiveExtendedUnits()),
                    if (isExt) log.extendedDurationHours.toString() else "0",
                    if (isExt) log.secondPartScheduledAtMillis?.let { isoFmt.format(Date(it)) }.orEmpty() else "",
                    if (isExt) {
                        if (log.deliveryModeUsed == BolusDeliveryMode.PUMP) "Programmato microinfusore"
                        else log.secondPartStatus.labelIt
                    } else "",
                    if (isExt) log.secondPartActionAtMillis?.let { isoFmt.format(Date(it)) }.orEmpty() else "",
                    log.secondPartLog,
                    log.glucoseMgDl?.toString().orEmpty(),
                    log.postMealGlucose2hMgDl?.toString().orEmpty(),
                    log.predictedGlucose2hMgDl?.toString().orEmpty(),
                    log.postMealGlucose2hAtMillis?.let { isoFmt.format(Date(it)) }.orEmpty(),
                    if (log.isHypoEvent) "si" else "no",
                    log.hypoTreatmentFood,
                    log.hypoTreatmentCarbsGrams?.toString().orEmpty(),
                    log.hypoRecheckGlucoseMgDl?.toString().orEmpty(),
                    log.hypoRecheckAtMillis?.let { isoFmt.format(Date(it)) }.orEmpty(),
                    log.structuredNotes,
                    log.ketonesMmolL?.let { String.format(Locale.US, "%.1f", it) }.orEmpty(),
                    log.illnessDetails,
                    log.note
                ).joinToString(",") { escapeCsv(it) }
                appendLine(row)
            }
        }
    }

    private fun escapeCsv(raw: String): String {
        val cleaned = raw.replace("\r", " ").replace("\n", " ")
        return if (cleaned.contains(',') || cleaned.contains('"')) {
            "\"${cleaned.replace("\"", "\"\"")}\""
        } else {
            cleaned
        }
    }
}
