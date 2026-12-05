package com.example.libre

import com.example.data.GlucoseFormatter
import com.example.data.TrendArrow
import kotlin.math.roundToInt

data class ParsedGlucosePayload(
    val valueMgDl: Int,
    val trendArrow: TrendArrow,
    val matchedText: String
)

/**
 * Parser locale per notifiche e broadcast di FreeStyle LibreLink / Libre 2 / app CGM compatibili.
 */
object LibreNotificationParser {

    private val mgDlExplicitRegex =
        Regex("""\b(\d{2,3})\s*(?:mg/dl|mg\\dl|mgdl)\b""", RegexOption.IGNORE_CASE)

    private val mgDlPrefixRegex =
        Regex("""\b(?:mg/dl|mg\\dl|mgdl)\s*[:\-]?\s*(\d{2,3})\b""", RegexOption.IGNORE_CASE)

    private val mmolExplicitRegex =
        Regex("""\b(\d{1,2}[.,]\d)\s*(?:mmol/l|mmol\\l|mmol)\b""", RegexOption.IGNORE_CASE)

    private val mmolPrefixRegex =
        Regex("""\b(?:mmol/l|mmol\\l|mmol)\s*[:\-]?\s*(\d{1,2}[.,]\d)\b""", RegexOption.IGNORE_CASE)

    private val trendWithNumberRegex =
        Regex("""\b(\d{2,3}|\d{1,2}[.,]\d)\s*(⇈|↑|↗|↘|↓|⇊|→|->|<-)\b""")

    private val standaloneGlucoseRegex =
        Regex("""(?:^|[\s:|(\[])(\d{2,3})(?=$|[\s.,;!)\]])""")

    private val ignoreTimeOrPercentRegex =
        Regex(
            """\b\d{1,2}:\d{2}\b|\b\d{1,3}\s*%|\b\d+\s*(?:min|minuti|ore|ora|giorni|giorno|days|hours|h|m)\b""",
            RegexOption.IGNORE_CASE
        )

    private val nonGlucoseNotificationKeywords = listOf(
        "sensore scaduto",
        "nuovo sensore",
        "inizializzazione",
        "riscaldamento",
        "riavvia",
        "sensor ends",
        "warming up",
        "signal loss",
        "perdita di segnale",
        "batteria",
        "aggiornamento",
        "attiva bluetooth",
        "bluetooth disattivato"
    )

    private val autoMatchedKeywords = listOf(
        "freestyle",
        "libre",
        "abbott",
        "glucodata",
        "dexdrip",
        "xdrip",
        "juggluco",
        "nightscout"
    )

    fun isMonitoredPackage(packageName: String, prefixesCsv: String = ""): Boolean {
        val normalizedPkg = packageName.lowercase()
        if (autoMatchedKeywords.any { normalizedPkg.contains(it) }) {
            return true
        }
        val prefixes = prefixesCsv.split(',', ';', '\n')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        return prefixes.any { prefix ->
            normalizedPkg == prefix || normalizedPkg.startsWith(prefix) || normalizedPkg.contains(prefix)
        }
    }

    fun parseNotificationText(vararg parts: CharSequence?): ParsedGlucosePayload? {
        val cleanedParts = parts
            .mapNotNull { it?.toString()?.replace('\u00A0', ' ')?.replace('\u202F', ' ')?.trim() }
            .filter { it.isNotEmpty() }

        if (cleanedParts.isEmpty()) return null

        // Unisce con spazi semplici così anche TextView separate ("118" e "mg/dL") risultano adiacenti
        val combined = cleanedParts.joinToString(" ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        val lower = combined.lowercase()
        val hasExplicitUnit = mgDlExplicitRegex.containsMatchIn(combined) ||
            mgDlPrefixRegex.containsMatchIn(combined) ||
            mmolExplicitRegex.containsMatchIn(combined) ||
            mmolPrefixRegex.containsMatchIn(combined)

        if (!hasExplicitUnit && nonGlucoseNotificationKeywords.any { lower.contains(it) }) {
            return null
        }

        val arrow = detectTrendArrow(combined)

        // 1. Valore seguito da mg/dL (es. "118 mg/dL" o "118" + "mg/dL" in RemoteViews)
        mgDlExplicitRegex.find(combined)?.let { match ->
            val value = match.groupValues[1].toIntOrNull()
            if (value != null && value in 20..600) {
                return ParsedGlucosePayload(value, arrow, match.value)
            }
        }

        // 2. Unità seguita da valore (es. "mg/dL 118")
        mgDlPrefixRegex.find(combined)?.let { match ->
            val value = match.groupValues[1].toIntOrNull()
            if (value != null && value in 20..600) {
                return ParsedGlucosePayload(value, arrow, match.value)
            }
        }

        // 3. Valore seguito da mmol/L (es. "6,4 mmol/L" o "6.4 mmol/L")
        mmolExplicitRegex.find(combined)?.let { match ->
            val mmol = match.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (mmol != null && mmol in 1.1..33.3) {
                return ParsedGlucosePayload(GlucoseFormatter.mmolToMgDl(mmol), arrow, match.value)
            }
        }

        // 4. Unità mmol/L seguita da valore
        mmolPrefixRegex.find(combined)?.let { match ->
            val mmol = match.groupValues[1].replace(',', '.').toDoubleOrNull()
            if (mmol != null && mmol in 1.1..33.3) {
                return ParsedGlucosePayload(GlucoseFormatter.mmolToMgDl(mmol), arrow, match.value)
            }
        }

        // 5. Numero seguito da freccia di tendenza (es. "114 ↗" o "6.3 →")
        trendWithNumberRegex.find(combined)?.let { match ->
            val rawNum = match.groupValues[1].replace(',', '.')
            val inlineArrow = detectTrendArrow(match.groupValues[2])
            if (rawNum.contains('.')) {
                val mmol = rawNum.toDoubleOrNull()
                if (mmol != null && mmol in 1.1..33.3) {
                    return ParsedGlucosePayload(GlucoseFormatter.mmolToMgDl(mmol), inlineArrow, match.value)
                }
            } else {
                val mgDl = rawNum.toIntOrNull()
                if (mgDl != null && mgDl in 25..500) {
                    return ParsedGlucosePayload(mgDl, inlineArrow, match.value)
                }
            }
        }

        // 6. Fallback contestuale per notifiche Abbott italiane ("Glucosio basso: 68", "Valore: 112")
        val sanitized = ignoreTimeOrPercentRegex.replace(combined, " ")
        val contextSuggestsGlucose = lower.contains("glucos") ||
            lower.contains("glicem") ||
            lower.contains("glucose") ||
            lower.contains("libre") ||
            lower.contains("zucchero") ||
            lower.contains("valore") ||
            lower.contains("basso") ||
            lower.contains("alto") ||
            lower.contains("low") ||
            lower.contains("high") ||
            arrow != TrendArrow.UNKNOWN

        if (contextSuggestsGlucose) {
            standaloneGlucoseRegex.findAll(sanitized).forEach { match ->
                val candidate = match.groupValues[1].toIntOrNull()
                if (candidate != null && candidate in 35..450) {
                    return ParsedGlucosePayload(candidate, arrow, match.groupValues[1])
                }
            }
        }

        return null
    }

    fun detectTrendArrow(text: String): TrendArrow {
        return when {
            text.contains("⇈") || text.contains("↑↑") || text.contains("↑") -> TrendArrow.RISING_FAST
            text.contains("↗") || text.contains("↗️") -> TrendArrow.RISING
            text.contains("→") || text.contains("➡️") || text.contains("->") -> TrendArrow.STABLE
            text.contains("↘") || text.contains("↘️") -> TrendArrow.FALLING
            text.contains("⇊") || text.contains("↓↓") || text.contains("↓") -> TrendArrow.FALLING_FAST
            else -> {
                val lower = text.lowercase()
                when {
                    lower.contains("rapidamente in aumento") ||
                        lower.contains("salita rapida") ||
                        lower.contains("rising quickly") -> TrendArrow.RISING_FAST
                    lower.contains("in aumento") ||
                        lower.contains("in salita") ||
                        lower.contains("rising") -> TrendArrow.RISING
                    lower.contains("rapidamente in diminuzione") ||
                        lower.contains("discesa rapida") ||
                        lower.contains("falling quickly") -> TrendArrow.FALLING_FAST
                    lower.contains("in diminuzione") ||
                        lower.contains("in discesa") ||
                        lower.contains("in calo") ||
                        lower.contains("falling") -> TrendArrow.FALLING
                    lower.contains("stabile") ||
                        lower.contains("stable") ||
                        lower.contains("steady") -> TrendArrow.STABLE
                    else -> TrendArrow.UNKNOWN
                }
            }
        }
    }

    fun slopeToTrendArrow(slopePerMinute: Double): TrendArrow {
        return when {
            slopePerMinute >= 2.0 -> TrendArrow.RISING_FAST
            slopePerMinute >= 1.0 -> TrendArrow.RISING
            slopePerMinute <= -2.0 -> TrendArrow.FALLING_FAST
            slopePerMinute <= -1.0 -> TrendArrow.FALLING
            else -> TrendArrow.STABLE
        }
    }

    fun rawLibreSlopeToTrendArrow(rawTrendCode: Int): TrendArrow {
        return when (rawTrendCode) {
            5 -> TrendArrow.RISING_FAST
            4 -> TrendArrow.RISING
            3 -> TrendArrow.STABLE
            2 -> TrendArrow.FALLING
            1 -> TrendArrow.FALLING_FAST
            else -> TrendArrow.UNKNOWN
        }
    }

    fun normalizeGlucoseValue(raw: Double): Int {
        return if (raw in 1.0..34.0) {
            (raw * 18.0182).roundToInt()
        } else {
            raw.roundToInt()
        }
    }
}
