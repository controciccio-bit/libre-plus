package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.CarbRatioSchedule
import com.example.ui.theme.LocalGlucoseColors
import java.util.Locale
import java.util.UUID

private val QUICK_SCHEDULE_LABELS = listOf(
    "Colazione",
    "Pranzo",
    "Merenda",
    "Cena",
    "Notte",
    "Sport"
)

@Composable
fun CarbRatioSchedulesCard(
    schedules: List<CarbRatioSchedule>,
    baseCarbRatio: Double,
    baseIsf: Double,
    baseTargetGlucose: Int,
    activeScheduleId: String?,
    activeEffectiveRatio: Double,
    activeEffectiveIsf: Double,
    activeEffectiveTarget: Int,
    onLoadTypicalPresets: () -> Unit,
    onAddScheduleClick: () -> Unit,
    onEditScheduleClick: (CarbRatioSchedule) -> Unit,
    onDeleteScheduleClick: (CarbRatioSchedule) -> Unit,
    onClearAllSchedulesClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val hasOverlaps = remember(schedules) { hasOverlappingSchedules(schedules) }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Parametri per Fascia Oraria",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "Ora: 1:${formatRatioDecimal(activeEffectiveRatio)} • ISF ${formatRatioDecimal(activeEffectiveIsf)} • T $activeEffectiveTarget",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "Personalizza rapporto I:C, Fattore di Correzione (ISF) e Glicemia Target per momento della giornata. Negli orari non coperti si usano i valori base (1:${formatRatioDecimal(baseCarbRatio)}g • ISF ${formatRatioDecimal(baseIsf)} • Target $baseTargetGlucose).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (schedules.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Nessuna fascia personalizzata attiva. Puoi caricare lo schema tipico (Colazione, Pranzo, Cena, Notte) e regolare I:C, ISF e Target di ogni fascia.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = onLoadTypicalPresets,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("preset_ic_schedules_btn")
                            ) {
                                Text("Fasce tipiche")
                            }
                            OutlinedButton(
                                onClick = onAddScheduleClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("add_ic_schedule_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Aggiungi")
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    schedules.forEachIndexed { index, slot ->
                        val isActive = slot.id == activeScheduleId
                        val slotIsf = slot.correctionFactorMgDlPerUnit ?: baseIsf
                        val slotTarget = slot.targetGlucoseMgDl ?: baseTargetGlucose
                        val isfSuffix = if (slot.correctionFactorMgDlPerUnit == null) " (base)" else ""
                        val targetSuffix = if (slot.targetGlucoseMgDl == null) " (base)" else ""
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            },
                            border = if (isActive) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ic_schedule_card_$index")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = slot.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (isActive) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = semantic.inRangeContainer
                                            ) {
                                                Text(
                                                    text = "Attiva ora",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = semantic.inRange,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = slot.formatTimeRange(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "I:C 1:${formatRatioDecimal(slot.carbRatioGramsPerUnit)}g • ISF ${formatRatioDecimal(slotIsf)}$isfSuffix • Target $slotTarget$targetSuffix",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onEditScheduleClick(slot) },
                                        modifier = Modifier.testTag("edit_ic_schedule_$index")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = "Modifica fascia ${slot.label}"
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteScheduleClick(slot) },
                                        modifier = Modifier.testTag("delete_ic_schedule_$index")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "Elimina fascia ${slot.label}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (hasOverlaps) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = semantic.highContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = semantic.high,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Alcune fasce orarie si sovrappongono: negli orari comuni verrà usata la fascia più specifica.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onAddScheduleClick,
                        enabled = schedules.size < CarbRatioSchedule.MAX_SCHEDULES,
                        modifier = Modifier.testTag("add_ic_schedule_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Aggiungi fascia")
                    }

                    TextButton(
                        onClick = onClearAllSchedulesClick,
                        modifier = Modifier.testTag("clear_ic_schedules_btn")
                    ) {
                        Text(
                            text = "Rimuovi tutte",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CarbRatioScheduleEditorDialog(
    initialSlot: CarbRatioSchedule?,
    defaultRatio: Double,
    defaultIsf: Double,
    defaultTargetGlucose: Int,
    onDismiss: () -> Unit,
    onConfirm: (CarbRatioSchedule) -> Unit
) {
    var label by remember(initialSlot) {
        mutableStateOf(initialSlot?.label ?: "")
    }
    var startMinutes by remember(initialSlot) {
        mutableIntStateOf(initialSlot?.startMinutes ?: (7 * 60))
    }
    var endMinutes by remember(initialSlot) {
        mutableIntStateOf(initialSlot?.endMinutes ?: (11 * 60))
    }
    var ratioText by remember(initialSlot) {
        mutableStateOf(formatRatioDecimal(initialSlot?.carbRatioGramsPerUnit ?: defaultRatio))
    }
    var isfText by remember(initialSlot) {
        mutableStateOf(
            formatRatioDecimal(initialSlot?.correctionFactorMgDlPerUnit ?: defaultIsf)
        )
    }
    var targetText by remember(initialSlot) {
        mutableStateOf((initialSlot?.targetGlucoseMgDl ?: defaultTargetGlucose).toString())
    }
    var validationError by remember { mutableStateOf<String?>(null) }
    var pickingStartTime by remember { mutableStateOf(false) }
    var pickingEndTime by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialSlot == null) "Nuova fascia oraria" else "Modifica fascia oraria",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = {
                        label = it.take(40)
                        validationError = null
                    },
                    label = { Text("Nome fascia (es. Colazione)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_label_input")
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    QUICK_SCHEDULE_LABELS.forEach { presetLabel ->
                        AssistChip(
                            onClick = {
                                label = presetLabel
                                validationError = null
                            },
                            label = { Text(presetLabel) }
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { pickingStartTime = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("schedule_start_time_btn")
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Inizio",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = CarbRatioSchedule.formatMinutes(startMinutes),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { pickingEndTime = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("schedule_end_time_btn")
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Fine",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = CarbRatioSchedule.formatMinutes(endMinutes),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = ratioText,
                    onValueChange = {
                        ratioText = it
                        validationError = null
                    },
                    label = { Text("Rapporto I:C (g CHO per 1 U)") },
                    supportingText = { Text("Intervallo consentito: 1 – 100 g/U") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_ratio_input")
                )

                OutlinedTextField(
                    value = isfText,
                    onValueChange = {
                        isfText = it
                        validationError = null
                    },
                    label = { Text("Fattore di Correzione / ISF (mg/dL per 1 U)") },
                    supportingText = {
                        Text("5 – 250 mg/dL (lascia vuoto per usare ISF base: ${formatRatioDecimal(defaultIsf)})")
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_isf_input")
                )

                OutlinedTextField(
                    value = targetText,
                    onValueChange = {
                        targetText = it.filter { ch -> ch.isDigit() }
                        validationError = null
                    },
                    label = { Text("Glicemia Target (mg/dL)") },
                    supportingText = {
                        Text("70 – 200 mg/dL (lascia vuoto per usare Target base: $defaultTargetGlucose)")
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("schedule_target_input")
                )

                validationError?.let { errorMsg ->
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanLabel = label.trim()
                    val parsedRatio = ratioText.trim().replace(',', '.').toDoubleOrNull()
                    val trimmedIsf = isfText.trim()
                    val parsedIsf = if (trimmedIsf.isEmpty()) {
                        null
                    } else {
                        trimmedIsf.replace(',', '.').toDoubleOrNull()
                    }
                    val trimmedTarget = targetText.trim()
                    val parsedTarget = if (trimmedTarget.isEmpty()) {
                        null
                    } else {
                        trimmedTarget.toIntOrNull()
                    }

                    when {
                        cleanLabel.isEmpty() -> {
                            validationError = "Inserisci un nome per la fascia oraria."
                        }
                        startMinutes == endMinutes -> {
                            validationError = "L'orario di fine deve essere diverso da quello di inizio."
                        }
                        parsedRatio == null || parsedRatio < 1.0 || parsedRatio > 100.0 -> {
                            validationError = "Inserisci un rapporto I:C valido tra 1 e 100."
                        }
                        trimmedIsf.isNotEmpty() && (parsedIsf == null || parsedIsf < 5.0 || parsedIsf > 250.0) -> {
                            validationError = "Inserisci un ISF valido tra 5 e 250 mg/dL (oppure lascia vuoto)."
                        }
                        trimmedTarget.isNotEmpty() && (parsedTarget == null || parsedTarget < 70 || parsedTarget > 200) -> {
                            validationError = "Inserisci una glicemia target valida tra 70 e 200 mg/dL (oppure lascia vuoto)."
                        }
                        else -> {
                            val slotId = initialSlot?.id?.takeIf { it.isNotBlank() }
                                ?: "slot_${UUID.randomUUID().toString().take(8)}"
                            onConfirm(
                                CarbRatioSchedule(
                                    id = slotId,
                                    label = cleanLabel,
                                    startMinutes = startMinutes,
                                    endMinutes = endMinutes,
                                    carbRatioGramsPerUnit = parsedRatio,
                                    correctionFactorMgDlPerUnit = parsedIsf,
                                    targetGlucoseMgDl = parsedTarget
                                )
                            )
                        }
                    }
                },
                modifier = Modifier.testTag("confirm_schedule_btn")
            ) {
                Text("Salva fascia")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )

    if (pickingStartTime) {
        val timeState = rememberTimePickerState(
            initialHour = startMinutes / 60,
            initialMinute = startMinutes % 60,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { pickingStartTime = false },
            title = { Text("Orario di inizio") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                Button(onClick = {
                    startMinutes = timeState.hour * 60 + timeState.minute
                    validationError = null
                    pickingStartTime = false
                }) {
                    Text("Conferma")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingStartTime = false }) {
                    Text("Annulla")
                }
            }
        )
    }

    if (pickingEndTime) {
        val timeState = rememberTimePickerState(
            initialHour = endMinutes / 60,
            initialMinute = endMinutes % 60,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { pickingEndTime = false },
            title = { Text("Orario di fine") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                Button(onClick = {
                    endMinutes = timeState.hour * 60 + timeState.minute
                    validationError = null
                    pickingEndTime = false
                }) {
                    Text("Conferma")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingEndTime = false }) {
                    Text("Annulla")
                }
            }
        )
    }
}

private fun hasOverlappingSchedules(schedules: List<CarbRatioSchedule>): Boolean {
    if (schedules.size < 2) return false
    for (minute in 0 until CarbRatioSchedule.MINUTES_PER_DAY) {
        var matches = 0
        for (slot in schedules) {
            if (slot.containsMinute(minute)) {
                matches++
                if (matches > 1) return true
            }
        }
    }
    return false
}

private fun formatRatioDecimal(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
