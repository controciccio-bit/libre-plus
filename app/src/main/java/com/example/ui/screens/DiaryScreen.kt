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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BolusCalculator
import com.example.data.DoseCategory
import com.example.data.MealLogEntity
import com.example.ui.GlucoUiState
import com.example.ui.components.MealLogEditorDialog
import com.example.ui.theme.LocalGlucoseColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun DiaryScreen(
    uiState: GlucoUiState,
    onAddManualLog: (
        title: String,
        carbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseRaw: String,
        note: String,
        timestampMillis: Long
    ) -> Unit,
    onUpdateMealLog: (
        originalEntry: MealLogEntity,
        title: String,
        carbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseRaw: String,
        note: String,
        timestampMillis: Long
    ) -> Unit,
    onDeleteLog: (MealLogEntity) -> Unit,
    onClearAll: () -> Unit,
    onExportCsv: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val logs = uiState.mealLogs
    val dateFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    var showManualDialog by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<MealLogEntity?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val startOfToday = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val todayLogs = remember(logs, startOfToday) {
        logs.filter { it.timestampMillis >= startOfToday }
    }
    val todayCarbs = remember(todayLogs) { todayLogs.sumOf { it.estimatedCarbsGrams } }
    val todayUnits = remember(todayLogs) { todayLogs.sumOf { it.insulinUnits } }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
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
                                    onClick = { onExportCsv(buildDiaryCsv(logs)) },
                                    enabled = logs.isNotEmpty(),
                                    modifier = Modifier.testTag("export_diary_csv_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Esporta")
                                }
                                if (logs.isNotEmpty()) {
                                    IconButton(
                                        onClick = { showClearConfirm = true },
                                        modifier = Modifier.testTag("clear_diary_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "Svuota diario"
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SummaryStatBox(
                                label = "Carboidrati oggi",
                                value = "$todayCarbs g",
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatBox(
                                label = "Insulina oggi",
                                value = String.format(Locale.US, "%.1f U", todayUnits),
                                modifier = Modifier.weight(1f)
                            )
                            SummaryStatBox(
                                label = "Pasti / Voci",
                                value = "${todayLogs.size}",
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Button(
                            onClick = { showManualDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("open_manual_log_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Aggiungi Voce Manuale")
                        }
                    }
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
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Restaurant,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Diario ancora vuoto",
                                style = MaterialTheme.typography.titleMedium
                            )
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("diary_entry_card_${entry.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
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

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (entry.estimatedCarbsGrams > 0) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = semantic.inRangeContainer
                                        ) {
                                            Text(
                                                text = "${entry.estimatedCarbsGrams} g CHO",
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
                                            text = "${String.format(Locale.US, "%.1f U", entry.insulinUnits)} • ${entry.category.shortLabel}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                val meta = buildString {
                                    append(dateFormatter.format(Date(entry.timestampMillis)))
                                    entry.glucoseMgDl?.let {
                                        append(" • ")
                                        append(BolusCalculator.formatGlucose(it, uiState.settings.glucoseUnit))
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
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = "Modifica voce",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteLog(entry) },
                                    modifier = Modifier.testTag("delete_log_${entry.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Elimina voce",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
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
            onConfirm = { title, carbs, units, cat, glucose, note, timestampMillis ->
                onAddManualLog(title, carbs, units, cat, glucose, note, timestampMillis)
                showManualDialog = false
            }
        )
    }

    editingEntry?.let { entry ->
        MealLogEditorDialog(
            glucoseUnit = uiState.settings.glucoseUnit,
            initialEntry = entry,
            onDismiss = { editingEntry = null },
            onConfirm = { title, carbs, units, cat, glucose, note, timestampMillis ->
                onUpdateMealLog(entry, title, carbs, units, cat, glucose, note, timestampMillis)
                editingEntry = null
            }
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Svuotare tutto il diario?") },
            text = { Text("Tutti i pasti e le dosi salvate nel tuo account cloud verranno eliminati.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearAll()
                    }
                ) {
                    Text("Elimina Tutto")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Annulla")
                }
            }
        )
    }
}

@Composable
private fun SummaryStatBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun buildDiaryCsv(logs: List<MealLogEntity>): String {
    val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
    return buildString {
        appendLine("data_ora,pasto,categoria,carboidrati_g,insulina_u,glicemia_mgdl,nota")
        logs.forEach { log ->
            val cleanTitle = log.title.replace(",", " ")
            val cleanNote = log.note.replace(",", " ")
            appendLine(
                "${isoFmt.format(Date(log.timestampMillis))},$cleanTitle,${log.category.shortLabel},${log.estimatedCarbsGrams},${log.insulinUnits},${log.glucoseMgDl ?: ""},$cleanNote"
            )
        }
    }
}
