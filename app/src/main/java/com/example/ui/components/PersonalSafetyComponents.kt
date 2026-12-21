package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.BolusCalculator
import com.example.data.GlucoseUnit
import com.example.data.SimilarMealHistoryItem
import com.example.ui.theme.LocalGlucoseColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GlucoseSafetyAlertBanner(
    currentGlucoseMgDl: Int,
    targetGlucoseMgDl: Int,
    glucoseUnit: GlucoseUnit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val isHypo = BolusCalculator.isHypoglycemia(currentGlucoseMgDl)
    val isBelowTarget = currentGlucoseMgDl < targetGlucoseMgDl
    if (!isHypo && !isBelowTarget) return

    val bg = if (isHypo) semantic.lowContainer else semantic.highContainer
    val fg = if (isHypo) semantic.low else semantic.high
    val title = if (isHypo) {
        "ATTENZIONE: Zona Ipoglicemia (${BolusCalculator.formatGlucose(currentGlucoseMgDl, glucoseUnit)})"
    } else {
        "Glicemia sotto il target (${BolusCalculator.formatGlucose(currentGlucoseMgDl, glucoseUnit)} < ${
            BolusCalculator.formatGlucose(targetGlucoseMgDl, glucoseUnit)
        })"
    }
    val body = if (isHypo) {
        "Valuta di trattare prima l'ipoglicemia secondo il tuo protocollo medico. Nessuna quota di correzione applicata."
    } else {
        "Per sicurezza non viene aggiunta alcuna quota di correzione quando la glicemia è sotto il target."
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bg,
        modifier = modifier
            .fillMaxWidth()
            .testTag(if (isHypo) "hypo_warning_banner" else "below_target_warning_banner")
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = fg
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun SimilarMealsHistoryCard(
    items: List<SimilarMealHistoryItem>,
    glucoseUnit: GlucoseUnit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return
    val semantic = LocalGlucoseColors.current
    val dateFmt = remember { SimpleDateFormat("dd/MM", Locale.getDefault()) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("similar_meals_history_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Storico pasti simili (glicemia a 2–3 ore)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            items.forEach { item ->
                val dateLabel = dateFmt.format(Date(item.entry.timestampMillis))
                val postColor = when {
                    item.postMealGlucoseMgDl < 70 -> semantic.low
                    item.postMealGlucoseMgDl > 180 -> semantic.high
                    else -> semantic.inRange
                }
                val observation = com.example.data.OutcomeComparisonHelper.formatHistoricalObservation(item, glucoseUnit)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${item.entry.title} ($dateLabel • ${item.entry.estimatedCarbsGrams}g CHO)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Ultime volte: $observation",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = BolusCalculator.formatGlucose(item.postMealGlucoseMgDl, glucoseUnit),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = postColor
                    )
                }
            }
            Text(
                text = "Osservazione storica personale: nessun parametro o dose viene modificato automaticamente.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun HighDoseConfirmationDialog(
    doseUnits: Double,
    thresholdUnits: Double,
    mealTitle: String,
    isExtended: Boolean,
    immediateUnits: Double,
    extendedUnits: Double,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalGlucoseColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = semantic.high
            )
        },
        title = { Text("Conferma dose elevata") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Stai per salvare ${BolusCalculator.formatUnits(doseUnits)} per \"$mealTitle\", sopra la tua soglia personale di sicurezza (${BolusCalculator.formatUnits(thresholdUnits)}).",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (isExtended) {
                    Text(
                        text = "Divisione prevista: ${BolusCalculator.formatUnits(immediateUnits)} subito + ${BolusCalculator.formatUnits(extendedUnits)} prolungate.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = "Controlla carboidrati, insulina attiva residua e glicemia attuale prima di confermare.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = semantic.high),
                modifier = Modifier.testTag("confirm_high_dose_btn")
            ) {
                Text("Conferma e salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}

@Composable
fun QuickTwoHourGlucoseDialog(
    mealTitle: String,
    glucoseUnit: GlucoseUnit,
    initialValueMgDl: Int? = null,
    onConfirm: (glucoseRaw: String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialText = remember(initialValueMgDl, glucoseUnit) {
        initialValueMgDl?.let { mgDl ->
            when (glucoseUnit) {
                GlucoseUnit.MG_DL -> mgDl.toString()
                GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f", BolusCalculator.mgDlToMmol(mgDl))
            }
        }.orEmpty()
    }
    var glucoseText by remember(initialText) { mutableStateOf(initialText) }
    val valid = BolusCalculator.parseGlucoseInputToMgDl(glucoseText, glucoseUnit) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Glicemia a 2 ore") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Registra la glicemia post-prandiale per \"$mealTitle\" nella stessa voce di diario.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = glucoseText,
                    onValueChange = { glucoseText = it },
                    label = { Text("Valore (${glucoseUnit.unitLabel})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_glucose_2h_input")
                )
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = { onConfirm(glucoseText) },
                modifier = Modifier.testTag("confirm_glucose_2h_btn")
            ) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}

@Composable
fun AntiStackingConfirmationDialog(
    activeIobUnits: Double,
    thresholdUnits: Double,
    remainingMinutes: Long,
    correctionUnitsLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalGlucoseColors.current
    val hours = remainingMinutes / 60L
    val mins = remainingMinutes % 60L
    val remainingStr = when {
        hours > 0L && mins > 0L -> "${hours}h ${mins}m"
        hours > 0L -> "${hours}h"
        else -> "${mins}m"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = semantic.low
            )
        },
        title = { Text("Attenzione: insulina attiva residua") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Hai ancora ${String.format(Locale.US, "%.2f U", activeIobUnits)} di insulina attiva stimata (soglia personale: ${String.format(Locale.US, "%.1f U", thresholdUnits)}), con esaurimento previsto tra circa $remainingStr.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Stai per salvare $correctionUnitsLabel con una quota di correzione. Sovrapporre dosi ravvicinate può aumentare il rischio di ipoglicemia.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Puoi procedere solo se lo ritieni opportuno dopo aver controllato glicemia e trend.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = semantic.low),
                modifier = Modifier.testTag("confirm_anti_stacking_btn")
            ) {
                Text("Conferma e salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}

@Composable
fun QuickHypoDialog(
    glucoseUnit: GlucoseUnit,
    onConfirm: (glucoseRaw: String, treatmentFood: String, carbsGrams: Int?, scheduleRecheck15m: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val semantic = LocalGlucoseColors.current
    var glucoseText by remember { mutableStateOf("") }
    var treatmentText by remember { mutableStateOf("Zucchero / Succo di frutta") }
    var carbsText by remember { mutableStateOf("15") }
    var scheduleRecheck by remember { mutableStateOf(true) }

    val parsedMgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseText, glucoseUnit)
    val parsedCarbs = carbsText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
    val valid = parsedMgDl != null && (carbsText.isBlank() || (parsedCarbs != null && parsedCarbs in 0..200))

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = semantic.low
            )
        },
        title = { Text("Sono in ipoglicemia") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Registra subito l'episodio e il trattamento assunto. Puoi impostare il promemoria di ricontrollo a 15 minuti.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = glucoseText,
                    onValueChange = { glucoseText = it },
                    label = { Text("Glicemia rilevata (${glucoseUnit.unitLabel})") },
                    placeholder = { Text(if (glucoseUnit == GlucoseUnit.MG_DL) "es. 58" else "es. 3.2") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hypo_glucose_input")
                )
                OutlinedTextField(
                    value = treatmentText,
                    onValueChange = { treatmentText = it },
                    label = { Text("Cosa hai assunto") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hypo_treatment_input")
                )
                OutlinedTextField(
                    value = carbsText,
                    onValueChange = { carbsText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Carboidrati assunti (g)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hypo_carbs_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Promemoria ricontrollo tra 15 min",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    androidx.compose.material3.Switch(
                        checked = scheduleRecheck,
                        onCheckedChange = { scheduleRecheck = it },
                        modifier = Modifier.testTag("hypo_recheck_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                colors = ButtonDefaults.buttonColors(containerColor = semantic.low),
                onClick = { onConfirm(glucoseText, treatmentText.trim(), parsedCarbs, scheduleRecheck) },
                modifier = Modifier.testTag("confirm_hypo_save_btn")
            ) {
                Text("Registra ipo")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}

@Composable
fun QuickHypoRecheckDialog(
    glucoseUnit: GlucoseUnit,
    initialValueMgDl: Int? = null,
    onConfirm: (glucoseRaw: String) -> Unit,
    onDismiss: () -> Unit
) {
    val initialText = remember(initialValueMgDl, glucoseUnit) {
        initialValueMgDl?.let { mgDl ->
            when (glucoseUnit) {
                GlucoseUnit.MG_DL -> mgDl.toString()
                GlucoseUnit.MMOL_L -> String.format(Locale.US, "%.1f", BolusCalculator.mgDlToMmol(mgDl))
            }
        }.orEmpty()
    }
    var glucoseText by remember(initialText) { mutableStateOf(initialText) }
    val valid = BolusCalculator.parseGlucoseInputToMgDl(glucoseText, glucoseUnit) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ricontrollo ipo (15 min)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Inserisci il nuovo valore glicemico rilevato dopo 15 minuti per completare la voce di diario.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = glucoseText,
                    onValueChange = { glucoseText = it },
                    label = { Text("Nuovo valore (${glucoseUnit.unitLabel})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hypo_recheck_glucose_input")
                )
            }
        },
        confirmButton = {
            Button(
                enabled = valid,
                onClick = { onConfirm(glucoseText) },
                modifier = Modifier.testTag("confirm_hypo_recheck_btn")
            ) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla")
            }
        }
    )
}
