package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Vaccines
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.example.data.BolusDeliveryMode
import com.example.data.ExtendedBolusPreset
import com.example.data.ExtendedBolusPresets
import com.example.data.ExtendedBolusSplit
import com.example.data.PenRoundingStep
import com.example.ui.theme.LocalGlucoseColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtendedBolusSection(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    immediatePercent: Int,
    onImmediatePercentChange: (Int) -> Unit,
    durationHours: Int,
    onDurationHoursChange: (Int) -> Unit,
    split: ExtendedBolusSplit,
    roundingStep: PenRoundingStep,
    deliveryMode: BolusDeliveryMode,
    allPresets: List<ExtendedBolusPreset>,
    onSaveCustomPreset: (label: String, immediatePercent: Int, durationHours: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val timeFormatter = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    var showSavePresetDialog by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("extended_bolus_section")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Bolo prolungato",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (deliveryMode == BolusDeliveryMode.PUMP) {
                                "Modalità microinfusore (erogazione continua)"
                            } else {
                                "Modalità penna (promemoria seconda parte)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.testTag("extended_bolus_switch")
                )
            }

            AnimatedVisibility(visible = enabled) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider()

                    // Scorciatoie pasto (builtin + personalizzate)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Scorciatoie pasto",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            TextButton(
                                onClick = { showSavePresetDialog = true },
                                modifier = Modifier.testTag("save_extended_preset_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.BookmarkAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Salva preset")
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            allPresets.forEach { preset ->
                                val selected = preset.immediatePercent == immediatePercent &&
                                    preset.durationHours == durationHours
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onImmediatePercentChange(preset.immediatePercent)
                                        onDurationHoursChange(preset.durationHours)
                                    },
                                    label = {
                                        Text("${preset.label} (${preset.immediatePercent}% / ${preset.durationHours}h)")
                                    },
                                    modifier = Modifier.testTag("preset_chip_${preset.id}")
                                )
                            }
                        }
                    }

                    // Percentuale immediata
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Parte immediata",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "$immediatePercent% subito • ${100 - immediatePercent}% prolungato",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExtendedBolusPresets.QUICK_PERCENTS.forEach { pct ->
                                FilterChip(
                                    selected = immediatePercent == pct,
                                    onClick = { onImmediatePercentChange(pct) },
                                    label = { Text("$pct%") },
                                    modifier = Modifier.testTag("immediate_pct_${pct}_chip")
                                )
                            }
                        }
                        Slider(
                            value = immediatePercent.toFloat(),
                            onValueChange = { onImmediatePercentChange(it.roundToInt().coerceIn(0, 100)) },
                            valueRange = 0f..100f,
                            steps = 19,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("immediate_pct_slider")
                        )
                    }

                    // Durata
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Durata parte prolungata",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ExtendedBolusPresets.ALLOWED_DURATIONS.forEach { hours ->
                                FilterChip(
                                    selected = durationHours == hours,
                                    onClick = { onDurationHoursChange(hours) },
                                    label = { Text(if (hours == 1) "1 ora" else "$hours ore") },
                                    modifier = Modifier.testTag("extended_duration_${hours}h_chip")
                                )
                            }
                        }
                    }

                    // Riepilogo divisione esatta
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("extended_split_summary")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "Immediate (adesso)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                    Text(
                                        text = BolusCalculator.formatUnits(split.immediateUnits),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("extended_immediate_units")
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Prolungate (+${split.durationHours}h)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                    Text(
                                        text = BolusCalculator.formatUnits(split.extendedUnits),
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("extended_delayed_units")
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f))

                            val scheduledTimeStr = timeFormatter.format(Date(split.scheduledSecondPartAtMillis))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (deliveryMode == BolusDeliveryMode.PUMP) {
                                            Icons.Filled.Vaccines
                                        } else {
                                            Icons.Filled.NotificationsActive
                                        },
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (deliveryMode == BolusDeliveryMode.PUMP) {
                                            "Fine erogazione alle $scheduledTimeStr"
                                        } else {
                                            "2ª parte prevista alle $scheduledTimeStr"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Text(
                                    text = "Tot. ${BolusCalculator.formatUnits(split.approvedTotalUnits)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = semantic.inRange
                                )
                            }
                            Text(
                                text = "Arrotondato allo step ${roundingStep.labelIt}. Somma garantita: ${
                                    BolusCalculator.formatUnits(split.immediateUnits)
                                } + ${BolusCalculator.formatUnits(split.extendedUnits)} = ${
                                    BolusCalculator.formatUnits(split.approvedTotalUnits)
                                }",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text("Salva preimpostazione pasto") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Salva la divisione attuale: $immediatePercent% subito / ${100 - immediatePercent}% in ${durationHours}h.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("Nome preset (es. Sushi, Burger)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_preset_name_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = presetName.trim().isNotEmpty(),
                    onClick = {
                        onSaveCustomPreset(presetName.trim(), immediatePercent, durationHours)
                        showSavePresetDialog = false
                    },
                    modifier = Modifier.testTag("confirm_save_preset_btn")
                ) {
                    Text("Salva")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text("Annulla")
                }
            }
        )
    }
}
