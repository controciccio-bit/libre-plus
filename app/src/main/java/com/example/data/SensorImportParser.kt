package com.example.data

import com.example.data.MiniJson.optArray
import com.example.data.MiniJson.optInt
import com.example.data.MiniJson.optLong
import com.example.data.MiniJson.optString
import java.text.SimpleDateFormat
import java.util.Locale

data class SensorReading(
    val timestampMillis: Long,
    val glucoseMgDl: Int,
    val trendArrow: String = "→"
) {
    fun trendLabelIt(): String = when (trendArrow) {
        "↑↑" -> "Salita rapida"
        "↑" -> "In salita"
        "↗" -> "Lieve salita"
        "→" -> "Stabile"
        "↘" -> "Lieve discesa"
        "↓" -> "In discesa"
        "↓↓" -> "Discesa rapida"
        else -> "Stabile"
    }
}

object SensorImportParser {
    const val MAX_STORED_READINGS = 200

    fun inferTrendArrow(previous: SensorReading?, currentMgDl: Int, currentTsMillis: Long): String {
        if (previous == null) return "→"
        val dtMinutes = (currentTsMillis - previous.timestampMillis) / 60_000.0
        if (dtMinutes <= 0.5 || dtMinutes > 35.0) return "→"
        val ratePerMin = (currentMgDl - previous.glucoseMgDl) / dtMinutes
        return when {
            ratePerMin >= 3.0 -> "↑↑"
            ratePerMin >= 2.0 -> "↑"
            ratePerMin >= 1.0 -> "↗"
            ratePerMin <= -3.0 -> "↓↓"
            ratePerMin <= -2.0 -> "↓"
            ratePerMin <= -1.0 -> "↘"
            else -> "→"
        }
    }

    fun normalizeTrend(raw: String): String {
        val cleaned = raw.trim()
        return when (cleaned.lowercase(Locale.ROOT)) {
            "↑↑", "doubleup", "double_up" -> "↑↑"
            "↑", "singleup", "single_up" -> "↑"
            "↗", "fortyfiveup", "forty_five_up" -> "↗"
            "→", "flat" -> "→"
            "↘", "fortyfivedown", "forty_five_down" -> "↘"
            "↓", "singledown", "single_down" -> "↓"
            "↓↓", "doubledown", "double_down" -> "↓↓"
            else -> ""
        }
    }

    fun parseFileContent(rawContent: String): Result<List<SensorReading>> = runCatching {
        val trimmed = rawContent.trim()
        require(trimmed.isNotEmpty()) { "Il file selezionato è vuoto." }
        val readings = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            parseJson(trimmed)
        } else {
            parseCsv(trimmed)
        }
        require(readings.isNotEmpty()) {
            "Nessuna lettura glicemica valida trovata nel file (atteso CSV/LibreView o JSON)."
        }
        val sorted = readings.sortedBy { it.timestampMillis }
        val withArrows = mutableListOf<SensorReading>()
        sorted.forEach { reading ->
            val arrow = if (reading.trendArrow.isNotBlank()) reading.trendArrow
            else inferTrendArrow(withArrows.lastOrNull(), reading.glucoseMgDl, reading.timestampMillis)
            withArrows.add(reading.copy(trendArrow = arrow))
        }
        withArrows.sortedByDescending { it.timestampMillis }.take(MAX_STORED_READINGS)
    }

    private fun parseJson(raw: String): List<SensorReading> {
        val trimmed = raw.trim()
        val arrayRaw = if (trimmed.startsWith("[")) "{\"items\":$trimmed}" else trimmed
        val root = MiniJson.parseObject(arrayRaw)
        val arr = root.optArray("readings") ?: root.optArray("items") ?: emptyList()
        return arr.mapNotNull { item ->
            @Suppress("UNCHECKED_CAST")
            val obj = item as? Map<String, Any?> ?: return@mapNotNull null
            val mgDl = obj.optInt("glucoseMgDl", -1).takeIf { it in 20..600 }
                ?: obj.optInt("sgv", -1).takeIf { it in 20..600 }
                ?: return@mapNotNull null
            val ts = obj.optLong("timestampMillis", -1L).takeIf { it > 0L }
                ?: obj.optLong("date", -1L).takeIf { it > 0L }
                ?: parseTimestampString(obj.optString("timestamp"))
                ?: return@mapNotNull null
            val trend = normalizeTrend(obj.optString("trend").ifBlank { obj.optString("direction") })
            SensorReading(timestampMillis = ts, glucoseMgDl = mgDl, trendArrow = trend)
        }
    }

    private fun parseCsv(raw: String): List<SensorReading> {
        val lines = raw.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 2) return emptyList()

        // Find header line (LibreView CSV often has 1-2 metadata lines before header)
        val headerIdx = lines.indexOfFirst { line ->
            val l = line.lowercase(Locale.ROOT)
            l.contains("glucose") || l.contains("glucosio") || l.contains("mg/dl") || l.contains("timestamp")
        }
        if (headerIdx < 0 || headerIdx >= lines.lastIndex) return emptyList()

        val delimiter = if (lines[headerIdx].count { it == ';' } > lines[headerIdx].count { it == ',' }) ';' else ','
        val headers = splitCsvLine(lines[headerIdx], delimiter).map { it.trim().lowercase(Locale.ROOT) }

        val timeCol = headers.indexOfFirst {
            it.contains("timestamp") || it.contains("data") || it.contains("date") || it.contains("ora")
        }
        val glucoseCol = headers.indexOfFirst {
            it.contains("glucose_mgdl") || it.contains("glucosio storico") ||
                it.contains("historic glucose") || it.contains("scansione glucosio") ||
                it.contains("scan glucose") || it.contains("glucose") || it.contains("glucosio")
        }
        val trendCol = headers.indexOfFirst { it.contains("trend") || it.contains("freccia") || it.contains("direction") }
        if (timeCol < 0 || glucoseCol < 0) return emptyList()

        val out = mutableListOf<SensorReading>()
        for (i in (headerIdx + 1) until lines.size) {
            val cols = splitCsvLine(lines[i], delimiter)
            if (cols.size <= maxOf(timeCol, glucoseCol)) continue
            val ts = parseTimestampString(cols[timeCol].trim()) ?: continue
            val mgDl = cols[glucoseCol].trim().replace(",", ".").toDoubleOrNull()?.toInt()
                ?.takeIf { it in 20..600 } ?: continue
            val trend = if (trendCol in cols.indices) normalizeTrend(cols[trendCol]) else ""
            out.add(SensorReading(timestampMillis = ts, glucoseMgDl = mgDl, trendArrow = trend))
        }
        return out
    }

    private fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == delimiter && !inQuotes -> {
                    result.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
        }
        result.add(sb.toString())
        return result
    }

    private fun parseTimestampString(raw: String): Long? {
        val cleaned = raw.trim().replace("\"", "")
        if (cleaned.isEmpty()) return null
        cleaned.toLongOrNull()?.takeIf { it > 1_000_000_000_000L }?.let { return it }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "dd-MM-yyyy HH:mm",
            "dd/MM/yyyy HH:mm",
            "MM-dd-yyyy HH:mm"
        )
        for (pattern in patterns) {
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(cleaned)?.time
            }.getOrNull()?.let { return it }
        }
        return null
    }

    fun encode(readings: List<SensorReading>): String {
        val list = readings.sortedByDescending { it.timestampMillis }.take(MAX_STORED_READINGS).map { r ->
            linkedMapOf<String, Any?>(
                "ts" to r.timestampMillis,
                "mgDl" to r.glucoseMgDl,
                "arrow" to r.trendArrow
            )
        }
        return MiniJson.encode(linkedMapOf("readings" to list))
    }

    fun decode(raw: String?): List<SensorReading> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val root = MiniJson.parseObject(raw)
            val arr = root.optArray("readings") ?: return emptyList()
            arr.mapNotNull { item ->
                @Suppress("UNCHECKED_CAST")
                val obj = item as? Map<String, Any?> ?: return@mapNotNull null
                val ts = obj.optLong("ts", -1L).takeIf { it > 0L } ?: return@mapNotNull null
                val mgDl = obj.optInt("mgDl", -1).takeIf { it in 20..600 } ?: return@mapNotNull null
                val arrow = obj.optString("arrow", "→").ifBlank { "→" }
                SensorReading(ts, mgDl, arrow)
            }.sortedByDescending { it.timestampMillis }.take(MAX_STORED_READINGS)
        }.getOrDefault(emptyList())
    }
}
