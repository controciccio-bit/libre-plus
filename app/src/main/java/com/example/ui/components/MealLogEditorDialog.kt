package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.BolusCalculator
import com.example.data.DiaryTimestampHelper
import com.example.data.DoseCategory
import com.example.data.GlucoseUnit
import com.example.data.MealLogEntity
import com.example.data.StructuredMealNote
import com.example.data.VoiceInputHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MealLogEditorDialog(
    glucoseUnit: GlucoseUnit,
    initialEntry: MealLogEntity? = null,
    onDismiss: () -> Unit,
    onConfirm: (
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
    ) -> Unit
) {
    val isEditing = initialEntry != null
    val initialCal = remember(initialEntry) {
        Calendar.getInstance().apply {
            if (initialEntry != null) timeInMillis = initialEntry.timestampMillis
        }
    }
    val todayUtcMidnight = remember {
        DiaryTimestampHelper.localTimestampToUtcMidnight(System.currentTimeMillis())
    }
    val initialDateUtcMidnight = remember(initialEntry) {
        DiaryTimestampHelper.localTimestampToUtcMidnight(initialCal.timeInMillis)
    }
    val initialGlucoseText = remember(initialEntry, glucoseUnit) {
        initialEntry?.glucoseMgDl?.let { mgDl ->
            when (glucoseUnit) {
                GlucoseUnit.MG_DL -> mgDl.toString()
                GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f", BolusCalculator.mgDlToMmol(mgDl))
            }
        }.orEmpty()
    }
    val initialPost2hText = remember(initialEntry, glucoseUnit) {
        initialEntry?.postMealGlucose2hMgDl?.let { mgDl ->
            when (glucoseUnit) {
                GlucoseUnit.MG_DL -> mgDl.toString()
                GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f", BolusCalculator.mgDlToMmol(mgDl))
            }
        }.orEmpty()
    }
    val initialUnitsText = remember(initialEntry) {
        if (initialEntry != null && initialEntry.insulinUnits > 0.0) {
            if (initialEntry.insulinUnits % 1.0 == 0.0) initialEntry.insulinUnits.toInt().toString()
            else String.format(Locale.US, "%.1f", initialEntry.insulinUnits)
        } else ""
    }
    val initialCarbsText = remember(initialEntry) {
        if (initialEntry != null && initialEntry.estimatedCarbsGrams > 0) {
            initialEntry.estimatedCarbsGrams.toString()
        } else ""
    }

    var title by remember(initialEntry) { mutableStateOf(initialEntry?.title.orEmpty()) }
    var category by remember(initialEntry) { mutableStateOf(initialEntry?.category ?: DoseCategory.MEAL_BOLUS) }
    var carbsText by remember(initialEntry) { mutableStateOf(initialCarbsText) }
    var unitsText by remember(initialEntry) { mutableStateOf(initialUnitsText) }
    var glucoseText by remember(initialEntry) { mutableStateOf(initialGlucoseText) }
    var post2hText by remember(initialEntry) { mutableStateOf(initialPost2hText) }
    val context = LocalContext.current
    var noteText by remember(initialEntry) { mutableStateOf(initialEntry?.note.orEmpty()) }
    var selectedStructuredNotes by remember(initialEntry) {
        mutableStateOf(StructuredMealNote.parse(initialEntry?.structuredNotes.orEmpty()))
    }
    var ketonesText by remember(initialEntry) {
        mutableStateOf(initialEntry?.ketonesMmolL?.let { String.format(Locale.US, "%.1f", it) }.orEmpty())
    }
    var illnessDetailsText by remember(initialEntry) {
        mutableStateOf(initialEntry?.illnessDetails.orEmpty())
    }
    var showKetonesAndIllness by remember(initialEntry) {
        mutableStateOf(
            initialEntry?.ketonesMmolL != null ||
                !initialEntry?.illnessDetails.isNullOrBlank() ||
                StructuredMealNote.MALATTIA in StructuredMealNote.parse(initialEntry?.structuredNotes.orEmpty())
        )
    }
    var voiceUnavailableHint by remember { mutableStateOf(false) }

    val voiceNoteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val transcript = VoiceInputHelper.extractTranscript(result.resultCode, result.data)
        if (transcript != null) {
            noteText = VoiceInputHelper.mergeIntoEditableField(noteText, transcript)
        }
    }

    var selectedDateUtcMillis by remember(initialEntry) { mutableLongStateOf(initialDateUtcMidnight) }
    var selectedHour by remember(initialEntry) { mutableIntStateOf(initialCal.get(Calendar.HOUR_OF_DAY)) }
    var selectedMinute by remember(initialEntry) { mutableIntStateOf(initialCal.get(Calendar.MINUTE)) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val mergedTimestampMillis = remember(selectedDateUtcMillis, selectedHour, selectedMinute) {
        DiaryTimestampHelper.mergeUtcDateAndLocalTime(selectedDateUtcMillis, selectedHour, selectedMinute)
    }
    val isFutureTimestamp = mergedTimestampMillis > System.currentTimeMillis() + 60_000L

    val dateFormatter = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val formattedDate = remember(mergedTimestampMillis) { dateFormatter.format(Date(mergedTimestampMillis)) }
    val formattedTime = remember(selectedHour, selectedMinute) {
        String.format(Locale.getDefault(), "%02d:%02d", selectedHour, selectedMinute)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEditing) "Modifica annotazione" else "Nuova annotazione") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    DoseCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.shortLabel) }
                        )
                    }
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Titolo (es. Cena, Basale sera)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_log_title_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = carbsText,
                        onValueChange = { carbsText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("CHO (g)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("manual_log_carbs_input")
                    )
                    OutlinedTextField(
                        value = unitsText,
                        onValueChange = { unitsText = it },
                        label = { Text("Insulina (U)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("manual_log_units_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = glucoseText,
                        onValueChange = { glucoseText = it },
                        label = { Text("Glicemia (${glucoseUnit.unitLabel})") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f).testTag("manual_log_glucose_input")
                    )
                    if (isEditing) {
                        OutlinedTextField(
                            value = post2hText,
                            onValueChange = { post2hText = it },
                            label = { Text("Glicemia 2h") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("manual_log_glucose_2h_input")
                        )
                    }
                }
                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("Nota (opz.)") },
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                if (VoiceInputHelper.isSpeechRecognitionAvailable(context)) {
                                    voiceUnavailableHint = false
                                    voiceNoteLauncher.launch(VoiceInputHelper.buildSpeechIntent("Detta una nota nel diario"))
                                } else {
                                    voiceUnavailableHint = true
                                }
                            },
                            modifier = Modifier.testTag("manual_log_note_voice_btn")
                        ) {
                            Icon(Icons.Filled.Mic, contentDescription = "Detta nota con la voce")
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_log_note_input")
                )
                if (voiceUnavailableHint) {
                    Text(
                        text = "Riconoscimento vocale di sistema non disponibile su questo dispositivo.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                StructuredNotesChipsRow(
                    selectedNotes = selectedStructuredNotes,
                    onToggleNote = { toggled ->
                        val next = if (toggled in selectedStructuredNotes) {
                            selectedStructuredNotes - toggled
                        } else {
                            selectedStructuredNotes + toggled
                        }
                        selectedStructuredNotes = next
                        if (StructuredMealNote.MALATTIA in next) showKetonesAndIllness = true
                    }
                )

                FilterChip(
                    selected = showKetonesAndIllness,
                    onClick = { showKetonesAndIllness = !showKetonesAndIllness },
                    label = { Text("Chetoni / Dettagli malattia") },
                    modifier = Modifier.testTag("manual_log_ketones_illness_toggle")
                )

                if (showKetonesAndIllness) {
                    OutlinedTextField(
                        value = ketonesText,
                        onValueChange = { ketonesText = it },
                        label = { Text("Chetoni (mmol/L, opz.)") },
                        placeholder = { Text("es. 0.4") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth().testTag("manual_log_ketones_input")
                    )
                    OutlinedTextField(
                        value = illnessDetailsText,
                        onValueChange = { illnessDetailsText = it },
                        label = { Text("Dettagli malattia / sintomi (opz.)") },
                        placeholder = { Text("es. febbre 38°C, nausea, idratazione") },
                        minLines = 2,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("manual_log_illness_details_input")
                    )
                }

                Text(
                    text = "Data e ora (anche passata)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1.15f).testTag("manual_log_date_btn")
                    ) {
                        Icon(Icons.Filled.CalendarToday, contentDescription = "Seleziona data", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(formattedDate, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(0.85f).testTag("manual_log_time_btn")
                    ) {
                        Icon(Icons.Filled.Schedule, contentDescription = "Seleziona ora", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(formattedTime, maxLines = 1)
                    }
                }
                if (isFutureTimestamp) {
                    Text(
                        text = "Seleziona una data e un'ora non future.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isFutureTimestamp,
                onClick = {
                    val carbs = carbsText.toIntOrNull() ?: 0
                    val units = unitsText.replace(',', '.').toDoubleOrNull() ?: 0.0
                    val ketones = ketonesText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..15.0 }
                    val illnessClean = illnessDetailsText.trim().take(300)
                    val finalStructured = if (illnessClean.isNotBlank() && StructuredMealNote.MALATTIA !in selectedStructuredNotes) {
                        selectedStructuredNotes + StructuredMealNote.MALATTIA
                    } else {
                        selectedStructuredNotes
                    }
                    onConfirm(
                        title,
                        carbs,
                        units,
                        category,
                        glucoseText,
                        noteText,
                        mergedTimestampMillis,
                        post2hText,
                        StructuredMealNote.serialize(finalStructured),
                        ketones,
                        illnessClean
                    )
                },
                modifier = Modifier.testTag("manual_log_save_btn")
            ) {
                Text(if (isEditing) "Salva modifiche" else "Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        }
    )

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = selectedDateUtcMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtcMidnight
            }
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { selectedDateUtcMillis = it }
                    showDatePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Annulla") } }
        ) { DatePicker(state = datePickerState) }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = selectedHour,
            initialMinute = selectedMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Seleziona orario") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                TextButton(onClick = {
                    selectedHour = timePickerState.hour
                    selectedMinute = timePickerState.minute
                    showTimePicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text("Annulla") } }
        )
    }
}
