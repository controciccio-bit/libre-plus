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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MedicalInformation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.DeviceReminderConfig
import com.example.data.DeviceReminderPlanStatus
import com.example.data.DeviceReminderPlanner
import com.example.data.EmergencyCardData
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceRemindersCard(
    config: DeviceReminderConfig,
    onSaveConfig: (DeviceReminderConfig) -> Unit,
    onMarkSensorReplacedNow: () -> Unit,
    onMarkSiteReplacedNow: () -> Unit,
    onRequestNotificationPermission: () -> Unit
) {
    val plan = remember(config) { DeviceReminderPlanner.plan(config) }
    val fmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.ITALY) }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Promemoria Sensore e Ago / Set",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = "Avvisi locali con riprogrammazione automatica dopo riavvio o cambio ora/fuso.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Sensor section
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Sensors, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Scadenza sensore", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        }
                        Switch(
                            checked = config.sensorReminderEnabled,
                            onCheckedChange = { checked ->
                                if (checked) onRequestNotificationPermission()
                                val updated = config.copy(
                                    sensorReminderEnabled = checked,
                                    sensorInsertedAtMillis = config.sensorInsertedAtMillis
                                        ?: if (checked) System.currentTimeMillis() else null
                                )
                                onSaveConfig(updated)
                            },
                            modifier = Modifier.testTag("sensor_reminder_switch")
                        )
                    }

                    StatusLine(status = plan.sensorStatus, fmt = fmt, labelOverdue = "Scadenza raggiunta o avviso attivo")

                    if (config.sensorReminderEnabled) {
                        Text("Durata sensore (giorni):", style = MaterialTheme.typography.labelSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(7, 10, 14, 15).forEach { days ->
                                FilterChip(
                                    selected = config.sensorDurationDays == days,
                                    onClick = { onSaveConfig(config.copy(sensorDurationDays = days)) },
                                    label = { Text("${days}g") }
                                )
                            }
                        }
                        Text("Preavviso:", style = MaterialTheme.typography.labelSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0, 12, 24, 48).forEach { hrs ->
                                FilterChip(
                                    selected = config.sensorAdvanceHours == hrs,
                                    onClick = { onSaveConfig(config.copy(sensorAdvanceHours = hrs)) },
                                    label = { Text(if (hrs == 0) "Alla scadenza" else "${hrs}h prima") }
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                onRequestNotificationPermission()
                                onMarkSensorReplacedNow()
                            },
                            modifier = Modifier.testTag("mark_sensor_replaced_now_btn")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Segna sensore sostituito ora")
                        }
                    }
                }
            }

            HorizontalDivider()

            // Site / needle section
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (config.siteIsInfusionSet) "Cambio set infusione" else "Cambio ago penna",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Switch(
                            checked = config.siteReminderEnabled,
                            onCheckedChange = { checked ->
                                if (checked) onRequestNotificationPermission()
                                val updated = config.copy(
                                    siteReminderEnabled = checked,
                                    siteChangedAtMillis = config.siteChangedAtMillis
                                        ?: if (checked) System.currentTimeMillis() else null
                                )
                                onSaveConfig(updated)
                            },
                            modifier = Modifier.testTag("site_reminder_switch")
                        )
                    }

                    StatusLine(status = plan.siteStatus, fmt = fmt, labelOverdue = "Cambio scaduto")

                    if (config.siteReminderEnabled) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !config.siteIsInfusionSet,
                                onClick = { onSaveConfig(config.copy(siteIsInfusionSet = false)) },
                                label = { Text("Ago penna") }
                            )
                            FilterChip(
                                selected = config.siteIsInfusionSet,
                                onClick = { onSaveConfig(config.copy(siteIsInfusionSet = true)) },
                                label = { Text("Set microinfusore") }
                            )
                        }
                        Text("Frequenza cambio:", style = MaterialTheme.typography.labelSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(12, 24, 48, 72).forEach { hrs ->
                                FilterChip(
                                    selected = config.siteIntervalHours == hrs,
                                    onClick = { onSaveConfig(config.copy(siteIntervalHours = hrs)) },
                                    label = { Text("${hrs}h") }
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                onRequestNotificationPermission()
                                onMarkSiteReplacedNow()
                            },
                            modifier = Modifier.testTag("mark_site_replaced_now_btn")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Segna cambio effettuato ora")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(
    status: DeviceReminderPlanStatus,
    fmt: SimpleDateFormat,
    labelOverdue: String
) {
    val text = when (status) {
        DeviceReminderPlanStatus.Disabled -> "Promemoria disattivato"
        DeviceReminderPlanStatus.MissingStartTimestamp -> "Premi \"Segna sostituito ora\" per avviare il conteggio"
        is DeviceReminderPlanStatus.Scheduled ->
            "Prossimo avviso: ${fmt.format(Date(status.triggerAtMillis))} (scadenza ${fmt.format(Date(status.dueAtMillis))})"
        is DeviceReminderPlanStatus.Overdue ->
            "$labelOverdue (scadenza ${fmt.format(Date(status.dueAtMillis))})"
    }
    val color = when (status) {
        is DeviceReminderPlanStatus.Overdue -> MaterialTheme.colorScheme.error
        is DeviceReminderPlanStatus.Scheduled -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, fontWeight = FontWeight.Medium)
}

@Composable
fun PersonalEmergencyCardSection(
    cardData: EmergencyCardData,
    onSaveCard: (EmergencyCardData) -> Unit
) {
    var showUnlockConfirm by remember { mutableStateOf(false) }
    var isUnlocked by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.MedicalInformation, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Scheda di Emergenza Personale",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Protetta da conferma",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            Text(
                text = "Contiene riepilogo terapia, allergie e contatto di emergenza salvati solo localmente. Non compare in widget né notifiche e si apre solo dietro conferma.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!cardData.isConfigured) {
                OutlinedButton(
                    onClick = { showEditor = true },
                    modifier = Modifier.testTag("emergency_card_configure_btn")
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Compila scheda di emergenza")
                }
            } else if (!isUnlocked) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { showUnlockConfirm = true },
                        modifier = Modifier.testTag("emergency_card_open_btn")
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Apri scheda (conferma)")
                    }
                    OutlinedButton(
                        onClick = { showEditor = true },
                        modifier = Modifier.testTag("emergency_card_edit_btn")
                    ) {
                        Text("Modifica")
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("emergency_card_unlocked_view")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (cardData.fullName.isNotBlank()) {
                            Text("Nome: ${cardData.fullName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        if (cardData.therapySummary.isNotBlank()) {
                            Text("Terapia: ${cardData.therapySummary}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        if (cardData.allergies.isNotBlank()) {
                            Text("Allergie: ${cardData.allergies}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                        if (cardData.emergencyContactName.isNotBlank() || cardData.emergencyContactPhone.isNotBlank()) {
                            Text(
                                text = "Contatto emergenza: ${listOf(cardData.emergencyContactName, cardData.emergencyContactPhone).filter { it.isNotBlank() }.joinToString(" • ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        if (cardData.extraNotes.isNotBlank()) {
                            Text("Note: ${cardData.extraNotes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { isUnlocked = false },
                        modifier = Modifier.testTag("emergency_card_hide_btn")
                    ) {
                        Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Nascondi")
                    }
                    TextButton(onClick = { showEditor = true }) {
                        Text("Modifica")
                    }
                }
            }
        }
    }

    if (showUnlockConfirm) {
        AlertDialog(
            onDismissRequest = { showUnlockConfirm = false },
            title = { Text("Aprire la Scheda di Emergenza?") },
            text = {
                Text("Confermi di voler visualizzare a schermo i tuoi dati personali (riepilogo terapia, allergie e contatto di emergenza)?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnlockConfirm = false
                        isUnlocked = true
                    },
                    modifier = Modifier.testTag("emergency_card_confirm_unlock_btn")
                ) {
                    Text("Mostra scheda")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnlockConfirm = false }) { Text("Annulla") }
            }
        )
    }

    if (showEditor) {
        var name by remember(cardData) { mutableStateOf(cardData.fullName) }
        var therapy by remember(cardData) { mutableStateOf(cardData.therapySummary) }
        var allergies by remember(cardData) { mutableStateOf(cardData.allergies) }
        var contactName by remember(cardData) { mutableStateOf(cardData.emergencyContactName) }
        var contactPhone by remember(cardData) { mutableStateOf(cardData.emergencyContactPhone) }
        var notes by remember(cardData) { mutableStateOf(cardData.extraNotes) }

        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text("Scheda di Emergenza Personale") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nome e cognome") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = therapy,
                        onValueChange = { therapy = it },
                        label = { Text("Riepilogo terapia (es. penna/micro, insuline)") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = allergies,
                        onValueChange = { allergies = it },
                        label = { Text("Allergie note") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactName,
                        onValueChange = { contactName = it },
                        label = { Text("Nome contatto emergenza") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactPhone,
                        onValueChange = { contactPhone = it },
                        label = { Text("Telefono emergenza") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Altre indicazioni importanti") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCard(
                            EmergencyCardData(
                                fullName = name,
                                therapySummary = therapy,
                                allergies = allergies,
                                emergencyContactName = contactName,
                                emergencyContactPhone = contactPhone,
                                extraNotes = notes
                            )
                        )
                        showEditor = false
                    },
                    modifier = Modifier.testTag("emergency_card_save_btn")
                ) {
                    Text("Salva scheda")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) { Text("Annulla") }
            }
        )
    }
}
