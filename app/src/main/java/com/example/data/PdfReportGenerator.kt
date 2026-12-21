package com.example.data

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfReportTextBuilder {
    fun buildLines(
        periodDays: Int,
        settings: TherapySettings,
        logs: List<MealLogEntity>,
        parameterHistory: List<ParameterChangeEntry>,
        nowMillis: Long = System.currentTimeMillis(),
        dateFmt: SimpleDateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()),
        sensorReadings: List<SensorReading> = emptyList(),
        importedEvents: List<ImportedSensorEvent> = emptyList(),
        visitQuestions: List<String> = emptyList()
    ): List<String> {
        val cutoff = nowMillis - periodDays.toLong() * 86_400_000L
        val filtered = logs
            .filter { it.timestampMillis >= cutoff }
            .sortedByDescending { it.timestampMillis }

        val unit = settings.glucoseUnit
        val hypoCount = filtered.count { it.isHypoEvent }
        val extendedCount = filtered.count { it.isExtendedBolus && it.extendedUnits > 0.0 }
        val with2h = filtered.mapNotNull { it.postMealGlucose2hMgDl }
        val avg2h = with2h.takeIf { it.isNotEmpty() }?.average()?.toInt()
        val taggedCount = filtered.count { StructuredMealNote.parse(it.structuredNotes).isNotEmpty() }

        val lines = mutableListOf<String>()
        lines.add("GLUCOPULSE — REPORT PERSONALE PER IL DIABETOLOGO")
        lines.add("Generato il: ${dateFmt.format(Date(nowMillis))} • Periodo: ultimi $periodDays giorni")
        lines.add("Uso esclusivamente personale — stime orientative a supporto della visita medica.")
        lines.add("")
        lines.add("RIEPILOGO PERIODO")
        lines.add("• Voci totali: ${filtered.size} (boli prolungati: $extendedCount, episodi ipo: $hypoCount, con note sport/alcol/malattia: $taggedCount)")
        lines.add(
            "• Glicemia media post-pasto (2h): " +
                (avg2h?.let { BolusCalculator.formatGlucose(it, unit) + " (${with2h.size} rilevazioni)" } ?: "N/D")
        )
        lines.add("")
        lines.add("PARAMETRI ATTUALI")
        lines.add("• I:C base: 1:${settings.carbRatioGramsPerUnit} g • ISF base: ${settings.correctionFactorMgDlPerUnit} mg/dL/U • Target base: ${settings.targetGlucoseMgDl} mg/dL")
        lines.add("• Durata insulina (DIA): ${settings.insulinDurationHours} h • Modalità: ${settings.activeDeliveryMode.labelIt} • Step penna: ${settings.roundingStep.labelIt}")
        lines.add("• Soglia conferma dose alta: ${settings.highDoseConfirmationThresholdUnits} U • Soglia anti-sovrapposizione IOB: ${settings.antiStackingIobThresholdUnits} U")
        if (settings.carbRatioSchedules.isNotEmpty()) {
            settings.carbRatioSchedules.forEach { s ->
                val isfStr = s.correctionFactorMgDlPerUnit?.let { "ISF $it" } ?: "ISF base"
                val tgtStr = s.targetGlucoseMgDl?.let { "Target $it" } ?: "Target base"
                val startStr = String.format(Locale.US, "%02d:%02d", s.startMinutes / 60, s.startMinutes % 60)
                val endStr = String.format(Locale.US, "%02d:%02d", s.endMinutes / 60, s.endMinutes % 60)
                lines.add("  - Fascia ${s.label} ($startStr–$endStr): I:C 1:${s.carbRatioGramsPerUnit}g • $isfStr • $tgtStr")
            }
        }
        lines.add("")
        if (parameterHistory.isNotEmpty()) {
            lines.add("STORICO MODIFICHE PARAMETRI")
            parameterHistory.take(25).forEach { h ->
                lines.add("• ${dateFmt.format(Date(h.timestampMillis))} — ${h.parameterName}: ${h.oldValue} -> ${h.newValue}")
            }
            lines.add("")
        }
        SensorImportParser.buildHistoricalSummary(
            readings = sensorReadings,
            periodDays = periodDays,
            referenceNowMillis = nowMillis
        )?.let { sensorSummary ->
            lines.add("RIEPILOGO SENSORE STORICO IMPORTATO (SOLO CONSULTAZIONE)")
            lines.add("• Letture nel periodo: ${sensorSummary.count} (${SensorImportParser.formatDateRangeIt(sensorSummary.firstTimestampMillis, sensorSummary.lastTimestampMillis)})")
            lines.add("• Media: ${BolusCalculator.formatGlucose(sensorSummary.averageMgDl, unit)} • Min/Max: ${BolusCalculator.formatGlucose(sensorSummary.minMgDl, unit)} / ${BolusCalculator.formatGlucose(sensorSummary.maxMgDl, unit)}")
            lines.add("• Distribuzione (70–180 mg/dL): In target ${sensorSummary.timeInRangePercent}% • Sotto 70: ${sensorSummary.belowRangePercent}% • Sopra 180: ${sensorSummary.aboveRangePercent}%")
            lines.add("")
        }

        if (sensorReadings.isNotEmpty()) {
            val stats14 = SensorStatisticsEngine.compute(sensorReadings, importedEvents, 14, nowMillis)
            val stats90 = SensorStatisticsEngine.compute(sensorReadings, importedEvents, 90, nowMillis)
            lines.add("STATISTICHE SENSORE (14 E 90 GIORNI)")
            listOf(stats14, stats90).forEach { st ->
                if (st.isSufficient) {
                    val gmiStr = st.estimatedGmiPercent?.let { String.format(Locale.ITALY, "%.1f%%", it) } ?: "N/D"
                    val cvStr = st.cvPercent?.let { String.format(Locale.ITALY, "%.1f%%", it) } ?: "N/D"
                    val sdStr = st.sdMgDl?.let { String.format(Locale.ITALY, "%.1f", it) } ?: "N/D"
                    lines.add("• Finestra ${st.periodDays}g (copertura ${st.coveragePercent}%, ${st.readingsCount} letture, ${st.activeDays} gg attivi):")
                    lines.add("  TIR 70-180: ${st.tir70to180Percent}% | <70: ${st.below70Percent}% (<54: ${st.below54Percent}%) | >180: ${st.above180Percent}% (>250: ${st.above250Percent}%)")
                    lines.add("  Media: ${st.meanMgDl?.let { BolusCalculator.formatGlucose(it, unit) } ?: "N/D"} • DS: $sdStr • Variabilità CV: $cvStr • GMI stimata (stima statistica): $gmiStr")
                } else {
                    lines.add("• Finestra ${st.periodDays}g: ${st.insufficiencyReason ?: "Dati insufficienti"}")
                }
            }
            lines.add("")

            val qualityToReport = if (periodDays <= 14) stats14.dataQuality else stats90.dataQuality
            lines.add("QUALITÀ DATI SENSORE (${qualityToReport.periodDays}G)")
            lines.add("• Copertura: ${qualityToReport.coveragePercent}% (${qualityToReport.activeDays} giorni attivi, buchi >2h: ${qualityToReport.gapCount}, duplicati: ${qualityToReport.duplicateOrTightCount}, anomalie: ${qualityToReport.anomalousCount})")
            if (qualityToReport.warnings.isEmpty()) {
                lines.add("• Nessuna criticità rilevata sulla continuità e qualità dei dati.")
            } else {
                qualityToReport.warnings.forEach { w -> lines.add("• Avviso qualità: $w") }
            }
            lines.add("")
        }

        if (visitQuestions.isNotEmpty()) {
            lines.add("DOMANDE SUGGERITE PER LA VISITA")
            visitQuestions.forEach { q -> lines.add("• $q") }
            lines.add("")
        }

        lines.add("DETTAGLIO DIARIO CRONOLOGICO")
        if (filtered.isEmpty()) {
            lines.add("Nessuna voce registrata nel periodo selezionato.")
        } else {
            filtered.forEach { log ->
                val dt = dateFmt.format(Date(log.timestampMillis))
                val head = "$dt | ${log.title} (${log.category.shortLabel}) | CHO ${log.estimatedCarbsGrams}g | ${BolusCalculator.formatUnits(log.insulinUnits)}"
                lines.add(head)
                val details = mutableListOf<String>()
                log.glucoseMgDl?.let { details.add("Glic.: ${BolusCalculator.formatGlucose(it, unit)}") }
                log.postMealGlucose2hMgDl?.let { actual ->
                    val deltaStr = OutcomeComparisonHelper.computeDelta(log)?.formatShort(unit)?.let { " ($it)" }.orEmpty()
                    details.add("2h: ${BolusCalculator.formatGlucose(actual, unit)}$deltaStr")
                }
                if (log.isExtendedBolus && log.extendedUnits > 0.0) {
                    val statusLabel = if (log.deliveryModeUsed == BolusDeliveryMode.PUMP) "microinfusore" else log.secondPartStatus.labelIt
                    details.add("Prolungato ${log.immediatePercent}% (${BolusCalculator.formatUnits(log.effectiveImmediateUnits())}+${BolusCalculator.formatUnits(log.effectiveExtendedUnits())}, ${log.extendedDurationHours}h, esito: $statusLabel)")
                }
                if (log.isHypoEvent) {
                    val recheck = log.hypoRecheckGlucoseMgDl?.let { ", ricontrollo 15m: ${BolusCalculator.formatGlucose(it, unit)}" }.orEmpty()
                    details.add("IPO (${log.hypoTreatmentFood.ifBlank { "non spec." }}, ${log.hypoTreatmentCarbsGrams ?: 0}g CHO$recheck)")
                }
                val tags = StructuredMealNote.parse(log.structuredNotes)
                if (tags.isNotEmpty()) {
                    details.add("Note: ${tags.joinToString(", ") { it.labelIt }}")
                }
                log.ketonesMmolL?.let { k ->
                    details.add("Chetoni: ${String.format(Locale.ITALY, "%.1f", k)} mmol/L")
                }
                if (log.illnessDetails.isNotBlank()) {
                    details.add("Malattia: ${log.illnessDetails}")
                }
                if (log.note.isNotBlank()) {
                    details.add("Nota: ${log.note}")
                }
                if (details.isNotEmpty()) {
                    lines.add("   ${details.joinToString(" | ")}")
                }
            }
        }
        return lines
    }
}

object PdfReportGenerator {
    fun generate(
        context: Context,
        periodDays: Int,
        settings: TherapySettings,
        logs: List<MealLogEntity>,
        parameterHistory: List<ParameterChangeEntry>,
        sensorReadings: List<SensorReading> = emptyList(),
        importedEvents: List<ImportedSensorEvent> = emptyList(),
        visitQuestions: List<String> = emptyList()
    ): Result<File> = runCatching {
        val lines = PdfReportTextBuilder.buildLines(
            periodDays = periodDays,
            settings = settings,
            logs = logs,
            parameterHistory = parameterHistory,
            sensorReadings = sensorReadings,
            importedEvents = importedEvents,
            visitQuestions = visitQuestions
        )
        val doc = PdfDocument()
        val pageWidth = 595 // A4 pt
        val pageHeight = 842
        val marginX = 36f
        val maxCharsPerLine = 92
        val wrappedLines = lines.flatMap { wrapText(it, maxCharsPerLine) }

        val titlePaint = Paint().apply {
            color = Color.rgb(11, 110, 105)
            textSize = 13f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val sectionPaint = Paint().apply {
            color = Color.rgb(17, 24, 39)
            textSize = 10.5f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.rgb(55, 65, 81)
            textSize = 8.8f
            isAntiAlias = true
        }

        val lineHeight = 13f
        val topY = 48f
        val bottomY = pageHeight - 40f
        var pageIndex = 1
        var y = topY
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex).create())
        var canvas = page.canvas

        wrappedLines.forEach { line ->
            if (y > bottomY) {
                canvas.drawText("GlucoPulse — Pagina $pageIndex", marginX, (pageHeight - 18).toFloat(), bodyPaint)
                doc.finishPage(page)
                pageIndex++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageIndex).create())
                canvas = page.canvas
                y = topY
            }
            val paint = when {
                line.startsWith("GLUCOPULSE —") -> titlePaint
                line in setOf(
                    "RIEPILOGO PERIODO",
                    "PARAMETRI ATTUALI",
                    "STORICO MODIFICHE PARAMETRI",
                    "RIEPILOGO SENSORE STORICO IMPORTATO (SOLO CONSULTAZIONE)",
                    "STATISTICHE SENSORE (14 E 90 GIORNI)",
                    "QUALITÀ DATI SENSORE (14G)",
                    "QUALITÀ DATI SENSORE (90G)",
                    "DOMANDE SUGGERITE PER LA VISITA",
                    "DETTAGLIO DIARIO CRONOLOGICO"
                ) -> sectionPaint
                else -> bodyPaint
            }
            canvas.drawText(line, marginX, y, paint)
            y += if (paint == titlePaint) 18f else lineHeight
        }

        canvas.drawText("GlucoPulse — Pagina $pageIndex", marginX, (pageHeight - 18).toFloat(), bodyPaint)
        doc.finishPage(page)

        val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val outFile = File(reportsDir, "glucopulse_report_${periodDays}gg_$stamp.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        outFile
    }

    private fun wrapText(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val result = mutableListOf<String>()
        var remaining = text
        while (remaining.length > maxChars) {
            val breakAt = remaining.lastIndexOf(' ', maxChars).takeIf { it > 20 } ?: maxChars
            result.add(remaining.substring(0, breakAt))
            remaining = "   " + remaining.substring(breakAt).trimStart()
        }
        if (remaining.isNotBlank()) result.add(remaining)
        return result
    }
}
