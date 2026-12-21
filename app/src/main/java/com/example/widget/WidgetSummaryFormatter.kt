package com.example.widget

import com.example.data.ActiveInsulinCalculator
import com.example.data.BolusCalculator
import com.example.data.MealLogEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class WidgetSummaryData(
    val iobText: String,
    val nextSecondPartText: String,
    val updatedAtText: String
)

object WidgetSummaryFormatter {
    const val EXTRA_OPEN_HYPO_DIALOG = "extra_open_hypo_dialog"

    fun build(
        logs: List<MealLogEntity>,
        nowMillis: Long,
        durationHours: Int,
        timeFormatter: (Long) -> String = { millis ->
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))
        }
    ): WidgetSummaryData {
        val summary = ActiveInsulinCalculator.calculateSummary(
            logs = logs,
            nowMillis = nowMillis,
            durationHours = durationHours
        )
        val iobText = String.format(Locale.US, "%.1f U", summary.totalActiveUnits)

        val nextPending = logs
            .filter { it.isPendingSecondPart() && it.effectiveExtendedUnits() > 0.0 }
            .minByOrNull { it.secondPartScheduledAtMillis ?: Long.MAX_VALUE }

        val nextText = if (nextPending != null) {
            val units = BolusCalculator.formatUnits(nextPending.effectiveExtendedUnits())
            val whenStr = nextPending.secondPartScheduledAtMillis?.let(timeFormatter) ?: "in attesa"
            "2ª parte: $units alle $whenStr"
        } else {
            "Nessuna 2ª parte programmata"
        }

        val updatedAt = "Agg. ${timeFormatter(nowMillis)}"
        return WidgetSummaryData(
            iobText = iobText,
            nextSecondPartText = nextText,
            updatedAtText = updatedAt
        )
    }
}
