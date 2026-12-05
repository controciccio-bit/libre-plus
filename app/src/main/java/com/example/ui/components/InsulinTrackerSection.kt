package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.ai.InsulinAiState
import com.example.data.GlucoseFormatter
import com.example.data.GlucoseReadingEntity
import com.example.data.InsulinNoteEntity
import com.example.data.InsulinType
import com.example.data.UserSettings
import com.example.ui.theme.LocalGlucoseColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InsulinNotesCard(
    notes: List<InsulinNoteEntity>,
    onAddNote: (units: Double, type: InsulinType, carbsGrams: Int?, note: String) -> Unit,
    onDeleteNote: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedType by remember { mutableStateOf(InsulinType.RAPID) }
    var unitsText by remember { mutableStateOf("") }
    var carbsText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    val timeFormatter = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("insulin_notes_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.EditNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Note e Tracciamento Insulina",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                InsulinType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = type },
                        label = { Text(type.labelIt) },
                        modifier = Modifier.testTag("insulin_type_${type.name.lowercase()}")
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = unitsText,
                    onValueChange = { unitsText = it },
                    label = { Text("Unità (U)") },
                    placeholder = { Text("es. 4.5") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("insulin_units_input")
                )

                OutlinedTextField(
                    value = carbsText,
                    onValueChange = { carbsText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Carboidrati (g)") },
                    placeholder = { Text("opz.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("insulin_carbs_input")
                )
            }

            OutlinedTextField(
                value = noteText,
                onValueChange = { noteText = it },
                label = { Text("Nota (pasto, attività, osservazioni)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("insulin_note_input")
            )

            Button(
                onClick = {
                    val parsedUnits = unitsText.replace(',', '.').toDoubleOrNull() ?: 0.0
                    val parsedCarbs = carbsText.toIntOrNull()
                    onAddNote(parsedUnits, selectedType, parsedCarbs, noteText)
                    if (parsedUnits > 0.0 || (parsedCarbs != null && parsedCarbs > 0) || noteText.isNotBlank()) {
                        unitsText = ""
                        carbsText = ""
                        noteText = ""
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_insulin_note_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Salva Nota Insulina")
            }

            if (notes.isEmpty()) {
                Text(
                    text = "Nessuna nota salvata. Registra qui dosi di insulina, pasti o attività per averli sempre a portata di mano.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Ultime annotazioni",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    notes.take(6).forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Medication,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        val headline = buildString {
                                            if (entry.units > 0.0) {
                                                append(String.format(Locale.US, "%.1f U • ", entry.units))
                                            }
                                            append(entry.insulinType.shortLabel)
                                            entry.carbsGrams?.let { append(" • ${it}g CHO") }
                                        }
                                        Text(
                                            text = headline,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        val meta = buildString {
                                            append(timeFormatter.format(Date(entry.timestampMillis)))
                                            entry.glucoseMgDlAtEntry?.let { append(" • $it mg/dL") }
                                            if (entry.note.isNotBlank()) append(" • ${entry.note}")
                                        }
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onDeleteNote(entry.id) },
                                    modifier = Modifier.testTag("delete_insulin_note_${entry.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Elimina nota",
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
}

@Composable
fun InsulinAiAssistantCard(
    latestReading: GlucoseReadingEntity?,
    settings: UserSettings,
    aiState: InsulinAiState,
    onCalculate: (
        mealOrCarbsInput: String,
        carbRatio: Double,
        correctionFactor: Double,
        targetGlucose: Int,
        extraNote: String
    ) -> Unit,
    onRegisterSuggestedDose: (units: Double, carbsInput: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    var mealInput by remember { mutableStateOf("") }
    var extraNote by remember { mutableStateOf("") }
    var carbRatioText by remember(settings.carbRatioGramsPerUnit) {
        mutableStateOf(formatCleanDecimal(settings.carbRatioGramsPerUnit))
    }
    var correctionFactorText by remember(settings.correctionFactorMgDlPerUnit) {
        mutableStateOf(formatCleanDecimal(settings.correctionFactorMgDlPerUnit))
    }
    var targetGlucoseText by remember(settings.targetGlucoseMgDl) {
        mutableStateOf(settings.targetGlucoseMgDl.toString())
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("insulin_ai_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Assistente AI Insulina",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "Stima orientativa",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            val contextText = if (latestReading != null) {
                "Usa lettura attuale: ${GlucoseFormatter.formatWithUnit(latestReading.valueMgDl, settings.unit)} ${latestReading.trendArrow.symbol} e le note recenti delle ultime 6 ore."
            } else {
                "Nessuna lettura recente dal sensore: puoi comunque stimare il bolo sui carboidrati."
            }
            Text(
                text = contextText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = mealInput,
                onValueChange = { mealInput = it },
                label = { Text("Pasto o carboidrati (g o descrizione)") },
                placeholder = { Text("es. 60g oppure pasta e mela") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_meal_input")
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = carbRatioText,
                    onValueChange = { carbRatioText = it },
                    label = { Text("1U / g CHO") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_carb_ratio_input")
                )
                OutlinedTextField(
                    value = correctionFactorText,
                    onValueChange = { correctionFactorText = it },
                    label = { Text("Corr. mg/dL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_correction_factor_input")
                )
                OutlinedTextField(
                    value = targetGlucoseText,
                    onValueChange = { targetGlucoseText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Target") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_target_glucose_input")
                )
            }

            OutlinedTextField(
                value = extraNote,
                onValueChange = { extraNote = it },
                label = { Text("Contesto extra (opz., es. attività fisica)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_extra_note_input")
            )

            Button(
                onClick = {
                    val icr = carbRatioText.replace(',', '.').toDoubleOrNull() ?: settings.carbRatioGramsPerUnit
                    val isf = correctionFactorText.replace(',', '.').toDoubleOrNull()
                        ?: settings.correctionFactorMgDlPerUnit
                    val target = targetGlucoseText.toIntOrNull() ?: settings.targetGlucoseMgDl
                    onCalculate(mealInput, icr, isf, target, extraNote)
                },
                enabled = aiState !is InsulinAiState.Loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("calculate_insulin_ai_btn")
            ) {
                if (aiState is InsulinAiState.Loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Calcolo AI in corso...")
                } else {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Calcola Stima con AI")
                }
            }

            when (aiState) {
                is InsulinAiState.Error -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_error_banner")
                    ) {
                        Text(
                            text = aiState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                is InsulinAiState.Success -> {
                    val advice = aiState.advice
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_result_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Dose indicativa stimata",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.1f U", advice.suggestedUnits),
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Pasto %.1f U • Corr. %.1f U",
                                        advice.mealUnits,
                                        advice.correctionUnits
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Text(
                                text = advice.explanationIt,
                                style = MaterialTheme.typography.bodyMedium
                            )

                            if (advice.warningsIt.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = semantic.highContainer
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Filled.WarningAmber,
                                                contentDescription = null,
                                                tint = semantic.high,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Attenzione",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = semantic.high
                                            )
                                        }
                                        advice.warningsIt.forEach { warning ->
                                            Text(
                                                text = "• $warning",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    onRegisterSuggestedDose(advice.suggestedUnits, mealInput)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("apply_ai_dose_btn")
                            ) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Registra %.1f U nelle note",
                                        advice.suggestedUnits
                                    )
                                )
                            }
                        }
                    }
                }
                else -> Unit
            }

            Text(
                text = "Avviso medico: questa stima è un supporto informativo basato sui parametri inseriti e non sostituisce il parere del medico o diabetologo.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatCleanDecimal(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", value)
    }
}
