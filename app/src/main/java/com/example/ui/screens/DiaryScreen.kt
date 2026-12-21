package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.ActiveInsulinCalculator
import com.example.data.AntiStackingEvaluator
import com.example.data.AntiStackingWarning
import com.example.data.BolusCalculator
import com.example.data.BolusDeliveryMode
import com.example.data.DiaryCsvExporter
import com.example.data.DoseCategory
import com.example.data.MealLogEntity
import com.example.data.SecondPartAction
import com.example.data.SecondPartOutcomeHelper
import com.example.data.SecondPartStatus
import com.example.data.StructuredMealNote
import com.example.data.StructuredNoteStatsCalculator
import com.example.ui.GlucoUiState
import com.example.ui.components.AntiStackingConfirmationDialog
import com.example.ui.components.MealLogEditorDialog
import com.example.ui.components.QuickHypoRecheckDialog
import com.example.ui.components.QuickTwoHourGlucoseDialog
import com.example.ui.components.StructuredNoteStatsCard
import com.example.ui.theme.LocalGlucoseColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiaryScreen(
    uiState: GlucoUiState,
    deepLinkGlucose2hCloudId: String? = null,
    onConsumeDeepLinkGlucose2h: () -> Unit = {},
    deepLinkHypoRecheckCloudId: String? = null,
    onConsumeDeepLinkHypoRecheck: () -> Unit = {},
    onAddManualLog: (
        title: String,
        carbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseRaw: String,
        note: String,
        timestampMillis: Long,
        structuredNotes: String,
        ketonesMmolL: Double?,
        illnessDetails: String
    ) -> Unit,
    onUpdateMealLog: (
        originalEntry: MealLogEntity,
        title: String,
        carbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseRaw: String,
        note: String,
        timestampMillis: Long,
        postMealGlucose2hRaw: String,
        structuredNotes: String,
        ketonesMmolL: Double?,
        illnessDetails: String
    ) -> Unit,
    onSecondPartAction: (MealLogEntity, SecondPartAction) -> Unit,
    onRecordGlucose2h: (MealLogEntity, String) -> Unit,
    onRecordHypoRecheck: (MealLogEntity, String) -> Unit = { _, _ -> },
    onDeleteLog: (MealLogEntity) -> Unit,
    onClearAll: () -> Unit,
    onExportCsv: (String) -> Unit,
    openStatsRequested: Boolean = false,
    onConsumeOpenStats: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val logs = uiState.mealLogs
    val dateFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }

    var selectedSubTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Diario, 1 = Statistiche & Pattern
    LaunchedEffect(openStatsRequested) {
        if (openStatsRequested) {
            selectedSubTab = 1
            onConsumeOpenStats()
        }
    }

    var showManualDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<MealLogEntity?>(null) }
    var glucose2hTargetEntry by remember { mutableStateOf<MealLogEntity?>(null) }
    var hypoRecheckTargetEntry by remember { mutableStateOf<MealLogEntity?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var pendingManualCorrection by remember {
        mutableStateOf<Pair<AntiStackingWarning, () -> Unit>?>(null)
    }

    val deepLinkedEntry = remember(deepLinkGlucose2hCloudId, logs) {
        if (!deepLinkGlucose2hCloudId.isNullOrBlank()) {
            logs.firstOrNull { it.cloudId == deepLinkGlucose2hCloudId }
        } else null
    }
    val deepLinkedHypoEntry = remember(deepLinkHypoRecheckCloudId, logs) {
        if (!deepLinkHypoRecheckCloudId.isNullOrBlank()) {
            logs.firstOrNull { it.cloudId == deepLinkHypoRecheckCloudId }
        } else null
    }

    val startOfToday = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val todayLogs = remember(logs, startOfToday) { logs.filter { it.timestampMillis >= startOfToday } }
    val todayCarbs = remember(todayLogs) { todayLogs.sumOf { it.estimatedCarbsGrams } }
    val todayUnits = remember(todayLogs) { todayLogs.sumOf { it.insulinUnits } }
    val structuredStats = remember(logs) { StructuredNoteStatsCalculator.calculate(logs) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedSubTab == 0,
                        onClick = { selectedSubTab = 0 },
                        label = { Text("Diario (${logs.size})") },
                        modifier = Modifier.testTag("diary_subtab_entries")
                    )
                    FilterChip(
                        selected = selectedSubTab == 1,
                        onClick = { selectedSubTab = 1 },
                        label = { Text("Statistiche & Pattern") },
                        modifier = Modifier.testTag("diary_subtab_stats")
                    )
                }
            }

            if (selectedSubTab == 1) {
                item {
                    com.example.ui.components.StatisticsAndPatternsContent(
                        sensorReadings = uiState.sensorReadings,
                        importedEvents = uiState.importedSensorEvents,
                        mealLogs = uiState.mealLogs,
                        settings = uiState.settings
                    )
                }
            } else {
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Riepilogo di Oggi",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(
                                    onClick = { onExportCsv(DiaryCsvExporter.buildCsv(logs)) },
                                    enabled = logs.isNotEmpty(),
                                    modifier = Modifier.testTag("export_diary_csv_btn")
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Esporta CSV")
                                }
                                if (logs.isNotEmpty()) {
                                    IconButton(
                                        onClick = { showClearConfirm = true },
                                        modifier = Modifier.testTag("clear_diary_btn")
                                    ) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Svuota diario")
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SummaryStatBox("Carboidrati oggi", "$todayCarbs g", Modifier.weight(1f))
                            SummaryStatBox("Insulina oggi", String.format(Locale.US, "%.1f U", todayUnits), Modifier.weight(1f))
                            SummaryStatBox("Pasti / Voci", "${todayLogs.size}", Modifier.weight(1f))
                        }

                        Button(
                            onClick = { showManualDialog = true },
                            modifier = Modifier.fillMaxWidth().testTag("open_manual_log_btn")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Aggiungi Voce Manuale")
                        }
                    }
                }
            }

            if (uiState.sensorReadings.isNotEmpty() || uiState.importedSensorEvents.isNotEmpty()) {
                item {
                    com.example.ui.components.HistoricalSensorSummaryCard(
                        readings = uiState.sensorReadings,
                        glucoseUnit = uiState.settings.glucoseUnit,
                        importedEvents = uiState.importedSensorEvents
                    )
                }
            }

            if (structuredStats.hasAnyTaggedData) {
                item {
                    StructuredNoteStatsCard(
                        summary = structuredStats,
                        glucoseUnit = uiState.settings.glucoseUnit
                    )
                }
            }

            if (logs.isEmpty()) {
                item {
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Restaurant,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Diario ancora vuoto", style = MaterialTheme.typography.titleMedium)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Analizza un pasto nella scheda Analizza o aggiungi una dose manuale.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(logs, key = { it.id }) { entry ->
                    Card(
                        onClick = { editingEntry = entry },
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth().testTag("diary_entry_card_${entry.id}")
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (entry.usedCamera) {
                                            Icon(
                                                imageVector = Icons.Filled.CameraAlt,
                                                contentDescription = "Analizzato con fotocamera",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }

                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        if (entry.estimatedCarbsGrams > 0) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = semantic.inRangeContainer
                                            ) {
                                                val rangeSuffix = if (entry.carbsUncertaintyMinGrams != null && entry.carbsUncertaintyMaxGrams != null) {
                                                    " (${entry.carbsUncertaintyMinGrams}–${entry.carbsUncertaintyMaxGrams})"
                                                } else ""
                                                Text(
                                                    text = "${entry.estimatedCarbsGrams} g CHO$rangeSuffix",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = semantic.inRange,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "${BolusCalculator.formatUnits(entry.insulinUnits)} • ${entry.category.shortLabel}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                        if (entry.isPendingSecondPart()) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = semantic.highContainer
                                            ) {
                                                Text(
                                                    text = "in attesa seconda parte",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = semantic.high,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        } else if (entry.secondPartStatus == SecondPartStatus.EXPIRED) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.errorContainer
                                            ) {
                                                Text(
                                                    text = "promemoria scaduto senza risposta",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                        if (entry.isHypoEvent) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = semantic.lowContainer
                                            ) {
                                                val recheckSuffix = entry.hypoRecheckGlucoseMgDl?.let {
                                                    " • 15m: ${BolusCalculator.formatGlucose(it, uiState.settings.glucoseUnit)}"
                                                }.orEmpty()
                                                Text(
                                                    text = "Ipoglicemia$recheckSuffix",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = semantic.low,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                        if (entry.syncPending) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant
                                            ) {
                                                Text(
                                                    text = "locale (in attesa sync)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                        entry.postMealGlucose2hMgDl?.let { post2h ->
                                            val deltaSuffix = com.example.data.OutcomeComparisonHelper.computeDelta(entry)
                                                ?.formatShort(uiState.settings.glucoseUnit)
                                                ?.let { " • $it" }.orEmpty()
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.secondaryContainer
                                            ) {
                                                Text(
                                                    text = "2h: ${BolusCalculator.formatGlucose(post2h, uiState.settings.glucoseUnit)}$deltaSuffix",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                        StructuredMealNote.parse(entry.structuredNotes).forEach { noteTag ->
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.tertiaryContainer
                                            ) {
                                                Text(
                                                    text = noteTag.labelIt,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                        entry.ketonesMmolL?.let { k ->
                                            val kContainer = if (k >= 1.5) semantic.lowContainer else if (k >= 0.6) semantic.highContainer else MaterialTheme.colorScheme.surfaceVariant
                                            val kColor = if (k >= 1.5) semantic.low else if (k >= 0.6) semantic.high else MaterialTheme.colorScheme.onSurfaceVariant
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = kContainer
                                            ) {
                                                Text(
                                                    text = "Chetoni: ${String.format(Locale.ITALY, "%.1f", k)} mmol/L",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = kColor,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }

                                    val meta = buildString {
                                        append(dateFormatter.format(Date(entry.timestampMillis)))
                                        entry.glucoseMgDl?.let {
                                            append(" • ")
                                            append(BolusCalculator.formatGlucose(it, uiState.settings.glucoseUnit))
                                        }
                                        if (entry.illnessDetails.isNotBlank()) {
                                            append(" • Malattia: ")
                                            append(entry.illnessDetails)
                                        }
                                        if (entry.note.isNotBlank()) {
                                            append(" • ")
                                            append(entry.note)
                                        }
                                    }
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Row {
                                    IconButton(
                                        onClick = { editingEntry = entry },
                                        modifier = Modifier.testTag("edit_log_${entry.id}")
                                    ) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Modifica voce", tint = MaterialTheme.colorScheme.primary)
                                    }
                                    IconButton(
                                        onClick = { onDeleteLog(entry) },
                                        modifier = Modifier.testTag("delete_log_${entry.id}")
                                    ) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Elimina voce", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }

                            // Extended bolus details & pen-mode action controls
                            if (entry.isExtendedBolus && entry.extendedUnits > 0.0) {
                                val scheduledStr = entry.secondPartScheduledAtMillis?.let {
                                    timeFormatter.format(Date(it))
                                } ?: "N/D"
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Bolo prolungato (${entry.deliveryModeUsed.labelIt}): ${entry.immediatePercent}% subito (${BolusCalculator.formatUnits(entry.effectiveImmediateUnits())}) + ${BolusCalculator.formatUnits(entry.effectiveExtendedUnits())} in ${entry.extendedDurationHours}h • 2ª parte alle $scheduledStr",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val statusText = when {
                                            entry.deliveryModeUsed == BolusDeliveryMode.PUMP -> "Stato: programmato su microinfusore"
                                            else -> {
                                                val actionTime = entry.secondPartActionAtMillis?.let {
                                                    " alle ${timeFormatter.format(Date(it))}"
                                                }.orEmpty()
                                                "Esito 2ª parte: ${entry.secondPartStatus.labelIt}$actionTime"
                                            }
                                        }
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        val history = SecondPartOutcomeHelper.parseHistoryLines(entry.secondPartLog)
                                        if (history.isNotEmpty()) {
                                            Text(
                                                text = "Storico: ${history.joinToString(" • ")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        if (entry.isPendingSecondPart()) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                FilledTonalButton(
                                                    onClick = { onSecondPartAction(entry, SecondPartAction.MARK_DONE) },
                                                    modifier = Modifier.testTag("second_part_done_${entry.id}")
                                                ) {
                                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Fatto")
                                                }
                                                OutlinedButton(
                                                    onClick = { onSecondPartAction(entry, SecondPartAction.SNOOZE_15M) },
                                                    modifier = Modifier.testTag("second_part_snooze_${entry.id}")
                                                ) {
                                                    Icon(Icons.Filled.Snooze, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("Rimanda 15m")
                                                }
                                                TextButton(
                                                    onClick = { onSecondPartAction(entry, SecondPartAction.SKIP) },
                                                    modifier = Modifier.testTag("second_part_skip_${entry.id}")
                                                ) {
                                                    Text("Salta")
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Quick action to log 15m hypo recheck on hypo events
                            if (entry.isHypoEvent) {
                                TextButton(
                                    onClick = { hypoRecheckTargetEntry = entry },
                                    modifier = Modifier.testTag("log_hypo_recheck_btn_${entry.id}")
                                ) {
                                    Icon(Icons.Filled.MonitorHeart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        if (entry.hypoRecheckGlucoseMgDl == null) "Registra glicemia ricontrollo (15 min)"
                                        else "Aggiorna ricontrollo 15m (${BolusCalculator.formatGlucose(entry.hypoRecheckGlucoseMgDl, uiState.settings.glucoseUnit)})"
                                    )
                                }
                            }

                            // Quick action to log 2h post-meal glucose on meal boluses
                            if (entry.category == DoseCategory.MEAL_BOLUS) {
                                TextButton(
                                    onClick = { glucose2hTargetEntry = entry },
                                    modifier = Modifier.testTag("log_glucose_2h_btn_${entry.id}")
                                ) {
                                    Icon(Icons.Filled.MonitorHeart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        if (entry.postMealGlucose2hMgDl == null) "Registra glicemia a 2 ore"
                                        else "Aggiorna glicemia 2h (${BolusCalculator.formatGlucose(entry.postMealGlucose2hMgDl, uiState.settings.glucoseUnit)})"
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (showManualDialog) {
        MealLogEditorDialog(
            glucoseUnit = uiState.settings.glucoseUnit,
            onDismiss = { showManualDialog = false },
            onConfirm = { title, carbs, units, cat, glucose, note, timestampMillis, _, structuredNotes, ketonesMmolL, illnessDetails ->
                val saveAction: () -> Unit = {
                    onAddManualLog(title, carbs, units, cat, glucose, note, timestampMillis, structuredNotes, ketonesMmolL, illnessDetails)
                    showManualDialog = false
                }
                val iobSummary = ActiveInsulinCalculator.calculateSummary(
                    logs = logs,
                    nowMillis = System.currentTimeMillis(),
                    durationHours = uiState.settings.insulinDurationHours
                )
                val warn = AntiStackingEvaluator.evaluate(
                    summary = iobSummary,
                    thresholdUnits = uiState.settings.antiStackingIobThresholdUnits,
                    isCorrection = cat == DoseCategory.CORRECTION && units > 0.0
                )
                if (warn != null) {
                    pendingManualCorrection = warn to saveAction
                } else {
                    saveAction()
                }
            }
        )
    }

    pendingManualCorrection?.let { (warn, proceed) ->
        AntiStackingConfirmationDialog(
            activeIobUnits = warn.activeIobUnits,
            thresholdUnits = warn.thresholdUnits,
            remainingMinutes = warn.remainingMinutes,
            correctionUnitsLabel = "questa correzione",
            onConfirm = {
                pendingManualCorrection = null
                proceed()
            },
            onDismiss = { pendingManualCorrection = null }
        )
    }

    editingEntry?.let { entry ->
        MealLogEditorDialog(
            glucoseUnit = uiState.settings.glucoseUnit,
            initialEntry = entry,
            onDismiss = { editingEntry = null },
            onConfirm = { title, carbs, units, cat, glucose, note, timestampMillis, post2h, structuredNotes, ketonesMmolL, illnessDetails ->
                onUpdateMealLog(entry, title, carbs, units, cat, glucose, note, timestampMillis, post2h, structuredNotes, ketonesMmolL, illnessDetails)
                editingEntry = null
            }
        )
    }

    val active2hEntry = glucose2hTargetEntry ?: deepLinkedEntry
    active2hEntry?.let { entry ->
        QuickTwoHourGlucoseDialog(
            mealTitle = entry.title,
            glucoseUnit = uiState.settings.glucoseUnit,
            initialValueMgDl = entry.postMealGlucose2hMgDl,
            onConfirm = { rawGlucose ->
                onRecordGlucose2h(entry, rawGlucose)
                glucose2hTargetEntry = null
                onConsumeDeepLinkGlucose2h()
            },
            onDismiss = {
                glucose2hTargetEntry = null
                onConsumeDeepLinkGlucose2h()
            }
        )
    }

    val activeHypoEntry = hypoRecheckTargetEntry ?: deepLinkedHypoEntry
    activeHypoEntry?.let { entry ->
        QuickHypoRecheckDialog(
            glucoseUnit = uiState.settings.glucoseUnit,
            initialValueMgDl = entry.hypoRecheckGlucoseMgDl,
            onConfirm = { rawGlucose ->
                onRecordHypoRecheck(entry, rawGlucose)
                hypoRecheckTargetEntry = null
                onConsumeDeepLinkHypoRecheck()
            },
            onDismiss = {
                hypoRecheckTargetEntry = null
                onConsumeDeepLinkHypoRecheck()
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Svuotare tutto il diario?") },
            text = { Text("Tutti i pasti e le dosi salvate nel tuo account cloud verranno eliminati.") },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    onClearAll()
                }) { Text("Elimina Tutto") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Annulla") }
            }
        )
    }
}

@Composable
private fun SummaryStatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}
