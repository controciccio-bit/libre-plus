package com.example.ui.components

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
import androidx.compose.foundation.text.KeyboardOptions
import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Vaccines
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.ExtendedBolusPreset
import com.example.data.ExtendedBolusPresets
import com.example.data.GlucoPulseBackupPayload
import com.example.notifications.ReminderScheduler
import com.example.ui.theme.LocalGlucoseColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DeliveryAndSafetySettingsCard(
    useInsulinPump: Boolean,
    highDoseThresholdUnits: Double,
    antiStackingThresholdUnits: Double = 1.5,
    enableTwoHourReminder: Boolean,
    onSaveSafetyAndMode: (
        useInsulinPump: Boolean,
        highDoseThresholdUnits: Double,
        antiStackingThresholdUnits: Double,
        enableTwoHourReminder: Boolean
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val semantic = LocalGlucoseColors.current
    var exactAlarmsAllowed by remember(context) {
        mutableStateOf(ReminderScheduler.canScheduleExactAlarms(context))
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                exactAlarmsAllowed = ReminderScheduler.canScheduleExactAlarms(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pumpToggle by remember(useInsulinPump) { mutableStateOf(useInsulinPump) }
    var reminder2hToggle by remember(enableTwoHourReminder) { mutableStateOf(enableTwoHourReminder) }
    var thresholdText by remember(highDoseThresholdUnits) {
        mutableStateOf(
            if (highDoseThresholdUnits % 1.0 == 0.0) highDoseThresholdUnits.toInt().toString()
            else String.format(Locale.US, "%.1f", highDoseThresholdUnits)
        )
    }
    var antiStackText by remember(antiStackingThresholdUnits) {
        mutableStateOf(String.format(Locale.US, "%.1f", antiStackingThresholdUnits))
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Modalità e Sicurezza Personale",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Vaccines,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Uso microinfusore",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (pumpToggle) {
                                "Attivo: nessun promemoria 2ª parte; il bolo prolungato entra gradualmente nell'insulina attiva."
                            } else {
                                "Spento (modalità penna): promemoria locale per la 2ª parte con azioni Fatto / Rimanda 15m / Salta."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = pumpToggle,
                    onCheckedChange = {
                        pumpToggle = it
                        val parsed = thresholdText.replace(',', '.').toDoubleOrNull()?.coerceIn(1.0, 100.0)
                            ?: highDoseThresholdUnits
                        val parsedAnti = antiStackText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.1, 50.0)
                            ?: antiStackingThresholdUnits
                        onSaveSafetyAndMode(it, parsed, parsedAnti, reminder2hToggle)
                    },
                    modifier = Modifier.testTag("use_insulin_pump_switch")
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Promemoria glicemia a 2 ore",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Preattiva il promemoria facoltativo post-pasto per registrare la glicemia nella stessa voce.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = reminder2hToggle,
                    onCheckedChange = {
                        reminder2hToggle = it
                        val parsed = thresholdText.replace(',', '.').toDoubleOrNull()?.coerceIn(1.0, 100.0)
                            ?: highDoseThresholdUnits
                        val parsedAnti = antiStackText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.1, 50.0)
                            ?: antiStackingThresholdUnits
                        onSaveSafetyAndMode(pumpToggle, parsed, parsedAnti, it)
                    },
                    modifier = Modifier.testTag("enable_2h_reminder_switch")
                )
            }

            HorizontalDivider()

            OutlinedTextField(
                value = thresholdText,
                onValueChange = { thresholdText = it },
                label = { Text("Soglia conferma esplicita dose (U)") },
                supportingText = { Text("Chiede una conferma extra prima di salvare un bolo superiore a questa soglia") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("high_dose_threshold_input")
            )

            OutlinedTextField(
                value = antiStackText,
                onValueChange = { antiStackText = it },
                label = { Text("Soglia avviso anti-sovrapposizione IOB (U)") },
                supportingText = { Text("Mostra avviso prima di salvare una correzione se l'insulina attiva supera questo valore") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("anti_stacking_threshold_input")
            )

            Button(
                onClick = {
                    val parsed = thresholdText.replace(',', '.').toDoubleOrNull()?.coerceIn(1.0, 100.0)
                        ?: highDoseThresholdUnits
                    val parsedAnti = antiStackText.replace(',', '.').toDoubleOrNull()?.coerceIn(0.1, 50.0)
                        ?: antiStackingThresholdUnits
                    onSaveSafetyAndMode(pumpToggle, parsed, parsedAnti, reminder2hToggle)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_safety_settings_btn")
            ) {
                Text("Salva Preferenze Sicurezza")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Alarm,
                        contentDescription = null,
                        tint = if (exactAlarmsAllowed) semantic.inRange else semantic.high,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (exactAlarmsAllowed) {
                                "Allarmi esatti attivi"
                            } else {
                                "Allarmi esatti non abilitati"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (exactAlarmsAllowed) semantic.inRange else semantic.high
                        )
                        Text(
                            text = if (exactAlarmsAllowed) {
                                "I promemoria della 2ª parte e della glicemia a 2 ore arriveranno all'orario preciso."
                            } else {
                                "Abilita il permesso di sistema per ricevere i promemoria all'orario preciso anche in risparmio energetico."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedButton(
                    onClick = { ReminderScheduler.openExactAlarmSettings(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_exact_alarm_settings_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Alarm,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (exactAlarmsAllowed) "Gestisci allarmi esatti"
                        else "Abilita allarmi esatti"
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtendedBolusPresetsCard(
    customPresets: List<ExtendedBolusPreset>,
    onAddPreset: (label: String, immediatePercent: Int, durationHours: Int) -> Unit,
    onDeletePreset: (ExtendedBolusPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Preimpostazioni Bolo Prolungato",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.testTag("add_custom_preset_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Aggiungi")
                }
            }

            Text(
                text = "Predefinite: Pizza (50% / 3h), Pasto grasso (60% / 2h), Pasto lento (70% / 2h). Qui gestisci le tue scorciatoie personalizzate.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (customPresets.isEmpty()) {
                Text(
                    text = "Nessuna preimpostazione personalizzata salvata.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                customPresets.forEach { preset ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${preset.immediatePercent}% subito / ${100 - preset.immediatePercent}% in ${preset.durationHours}h",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onDeletePreset(preset) },
                                modifier = Modifier.testTag("delete_preset_${preset.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Elimina preset ${preset.label}"
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var pct by remember { mutableIntStateOf(60) }
        var dur by remember { mutableIntStateOf(2) }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Nuova preimpostazione pasto") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nome (es. Sushi, Frittura)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Parte immediata: $pct%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = pct.toFloat(),
                        onValueChange = { pct = it.roundToInt().coerceIn(0, 100) },
                        valueRange = 0f..100f,
                        steps = 19
                    )
                    Text("Durata parte prolungata", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExtendedBolusPresets.ALLOWED_DURATIONS.forEach { h ->
                            FilterChip(
                                selected = dur == h,
                                onClick = { dur = h },
                                label = { Text("${h}h") }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = name.trim().isNotEmpty(),
                    onClick = {
                        onAddPreset(name.trim(), pct, dur)
                        showAddDialog = false
                    }
                ) {
                    Text("Salva")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Annulla") }
            }
        )
    }
}

@Composable
fun BackupRestoreCard(
    diaryCount: Int,
    lastAutoBackupMillis: Long = 0L,
    onExportBackupClick: () -> Unit,
    onImportBackupClick: () -> Unit,
    onRunAutoBackupNowClick: () -> Unit = {},
    onRestoreLastAutoBackupClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Backup,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Backup Completo Personale",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Esporta o importa in un unico file JSON: diario ($diaryCount voci), parametri terapeutici, fasce orarie, preferiti, storico parametri e preimpostazioni. Prima di sovrascrivere viene chiesta conferma dopo la verifica integrità (SHA-256).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (lastAutoBackupMillis > 0L) {
                            "Ultima copia automatica locale: ${dateFmt.format(Date(lastAutoBackupMillis))}"
                        } else {
                            "Nessuna copia automatica locale creata finora."
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onRunAutoBackupNowClick,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("run_auto_backup_now_btn")
                        ) {
                            Text("Copia ora")
                        }
                        OutlinedButton(
                            onClick = onRestoreLastAutoBackupClick,
                            enabled = lastAutoBackupMillis > 0L,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("restore_auto_backup_btn")
                        ) {
                            Text("Ripristina copia")
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onExportBackupClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("export_backup_btn")
                ) {
                    Icon(Icons.Filled.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Esporta JSON")
                }
                OutlinedButton(
                    onClick = onImportBackupClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_backup_btn")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Importa JSON")
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = semantic.inRangeContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Uso esclusivamente personale: nessuna pubblicità, nessun abbonamento e nessuna chiave API nel client.",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}

@Composable
fun ConfirmBackupRestoreDialog(
    backup: GlucoPulseBackupPayload,
    currentDiaryCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verifica e conferma importazione") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Backup valido (v${backup.schemaVersion}, esportato il ${
                        if (backup.exportedAtMillis > 0L) dateFmt.format(Date(backup.exportedAtMillis)) else "N/D"
                    }).",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Contenuto: ${backup.summaryIt}.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "Attenzione: i dati attuali ($currentDiaryCount voci di diario e impostazioni) verranno sovrascritti con il backup.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_import_backup_btn")
            ) {
                Text("Sovrascrivi e ripristina")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        }
    )
}
