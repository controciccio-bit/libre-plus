package com.example.data

import com.example.data.MiniJson.optDouble
import com.example.data.MiniJson.optLong
import com.example.data.MiniJson.optString
import java.io.BufferedReader
import kotlin.math.roundToLong

enum class ImportedEventType(val labelIt: String, val unitIt: String) {
    GLUCOSE_SENSOR("Glicemia sensore", "mg/dL"),
    STRIP_GLUCOSE("Striscia reattiva", "mg/dL"),
    RAPID_INSULIN("Insulina rapida", "U"),
    BASAL_INSULIN("Insulina prolungata/basale", "U"),
    CARBS("Carboidrati", "g"),
    NOTE("Note", ""),
    KETONES("Chetoni", "mmol/L");

    companion object {
        fun fromNameOrNull(raw: String?): ImportedEventType? =
            entries.firstOrNull { it.name == raw?.trim() }
    }
}

data class ImportedSensorEvent(
    val timestampMillis: Long,
    val type: ImportedEventType,
    val numericValue: Double? = null,
    val textValue: String = ""
) {
    fun dedupKey(): String {
        val scaled = numericValue?.let { (it * 100.0).roundToLong().toString() } ?: ""
        return "$timestampMillis|${type.name}|$scaled|${textValue.trim()}"
    }
}

data class SensorEventsMergeResult(
    val events: List<ImportedSensorEvent>,
    val newlyAddedCount: Int,
    val alreadyPresentCount: Int,
    val trimmedCount: Int
)

object SensorEventCodec {
    const val DEFAULT_MAX_STORED_EVENTS = 10_000
    const val MAX_CONFIGURABLE_EVENTS = 50_000

    fun mergeEvents(
        existing: List<ImportedSensorEvent>,
        incoming: List<ImportedSensorEvent>,
        maxEvents: Int = MAX_CONFIGURABLE_EVENTS
    ): SensorEventsMergeResult {
        val safeMax = maxEvents.coerceIn(1, MAX_CONFIGURABLE_EVENTS)
        val merged = LinkedHashMap<String, ImportedSensorEvent>(existing.size + incoming.size)
        for (ev in existing) {
            merged.putIfAbsent(ev.dedupKey(), ev)
        }
        var newlyAdded = 0
        var alreadyPresent = 0
        for (ev in incoming) {
            val key = ev.dedupKey()
            if (merged.containsKey(key)) {
                alreadyPresent++
            } else {
                merged[key] = ev
                newlyAdded++
            }
        }
        val sortedDesc = merged.values.sortedByDescending { it.timestampMillis }
        val trimmed = (sortedDesc.size - safeMax).coerceAtLeast(0)
        val capped = if (trimmed > 0) sortedDesc.take(safeMax) else sortedDesc
        return SensorEventsMergeResult(
            events = capped,
            newlyAddedCount = newlyAdded,
            alreadyPresentCount = alreadyPresent,
            trimmedCount = trimmed
        )
    }

    fun summarizeByType(events: List<ImportedSensorEvent>): Map<ImportedEventType, Int> {
        if (events.isEmpty()) return emptyMap()
        val counts = LinkedHashMap<ImportedEventType, Int>()
        for (ev in events) {
            counts[ev.type] = (counts[ev.type] ?: 0) + 1
        }
        return counts
    }

    fun encodeCompact(events: List<ImportedSensorEvent>, maxEvents: Int = MAX_CONFIGURABLE_EVENTS): String {
        val capped = events.sortedByDescending { it.timestampMillis }.take(maxEvents.coerceIn(1, MAX_CONFIGURABLE_EVENTS))
        val sb = StringBuilder(capped.size * 64)
        for (ev in capped) {
            val map = linkedMapOf<String, Any?>(
                "ts" to ev.timestampMillis,
                "t" to ev.type.name,
                "v" to ev.numericValue,
                "s" to ev.textValue
            )
            sb.append(MiniJson.encode(map))
            sb.append('\n')
        }
        return sb.toString()
    }

    fun decodeCompact(reader: BufferedReader, maxEvents: Int = MAX_CONFIGURABLE_EVENTS): List<ImportedSensorEvent> {
        val safeMax = maxEvents.coerceIn(1, MAX_CONFIGURABLE_EVENTS)
        val out = ArrayList<ImportedSensorEvent>()
        var line: String?
        while (reader.readLine().also { line = it } != null && out.size < safeMax) {
            val raw = line?.trim().orEmpty()
            if (raw.isEmpty()) continue
            val obj = runCatching { MiniJson.parseObject(raw) }.getOrNull() ?: continue
            val ts = obj.optLong("ts", -1L).takeIf { it > 0L } ?: continue
            val type = ImportedEventType.fromNameOrNull(obj.optString("t")) ?: continue
            val num = if (obj["v"] == null) null else obj.optDouble("v", Double.NaN).takeIf { !it.isNaN() }
            val text = obj.optString("s", "")
            out.add(ImportedSensorEvent(ts, type, num, text))
        }
        return out.sortedByDescending { it.timestampMillis }
    }
}
