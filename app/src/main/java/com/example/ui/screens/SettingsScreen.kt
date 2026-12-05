package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.GlucoseFormatter
import com.example.data.GlucoseUnit
import com.example.ui.MainUiState
import com.example.ui.theme.LocalGlucoseColors
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    uiState: MainUiState,
    onSetUnit: (GlucoseUnit) -> Unit,
    onSetThresholds: (Int, Int) -> Unit,
    onSetPublicLockscreen: (Boolean) -> Unit,
    onSetServiceActive: (Boolean) -> Unit,
    onSetAlertsEnabled: (Boolean) -> Unit,
    onSetDynamicIcon: (Boolean) -> Unit,
    onSilence30Min: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenListenerSettings: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onRequestBlePermissionsAndScan: () -> Unit,
    onStopBleScan: () -> Unit,
    onSaveLluCredentials: (String, String, String, Boolean) -> Unit,
    onTestLluSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val settings = uiState.settings
    val llu = uiState.lluCredentials

    var lowSlider by remember(settings.lowThresholdMgDl) {
        mutableFloatStateOf(settings.lowThresholdMgDl.toFloat())
    }
    var highSlider by remember(settings.highThresholdMgDl) {
        mutableFloatStateOf(settings.highThresholdMgDl.toFloat())
    }

    var lluEmail by remember(llu.email) { mutableStateOf(llu.email) }
    var lluPassword by remember(llu.password) { mutableStateOf(llu.password) }
    var lluRegion by remember(llu.region) { mutableStateOf(llu.region) }
    var lluEnabled by remember(llu.enabled) { mutableStateOf(llu.enabled) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Collegamento LibreLinkUp (Tempo Reale Cloud ogni 1 min)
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.CloudDone,
                                    contentDescription = null,
                                    tint = if (llu.enabled) semantic.inRange else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "LibreLinkUp (Tempo Reale 1 min)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Switch(
                                checked = lluEnabled,
                                onCheckedChange = { checked ->
                                    lluEnabled = checked
                                    onSaveLluCredentials(lluEmail, lluPassword, lluRegion, checked)
                                },
                                modifier = Modifier.testTag("switch_llu_enabled")
                            )
                        }

                        Text(
                            text = "Inserisci l'account email e password di LibreLinkUp per ricevere il valore ogni minuto nella notifica, anche a schermo bloccato.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = lluEmail,
                            onValueChange = { lluEmail = it },
                            label = { Text("Email LibreLinkUp") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("llu_email_input")
                        )

                        OutlinedTextField(
                            value = lluPassword,
                            onValueChange = { lluPassword = it },
                            label = { Text("Password LibreLinkUp") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("llu_password_input")
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Regione:", style = MaterialTheme.typography.labelLarge)
                            listOf("EU", "US", "DE", "FR").forEach { reg ->
                                FilterChip(
                                    selected = lluRegion == reg,
                                    onClick = {
                                        lluRegion = reg
                                        onSaveLluCredentials(lluEmail, lluPassword, reg, lluEnabled)
                                    },
                                    label = { Text(reg) }
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = {
                                    onSaveLluCredentials(lluEmail, lluPassword, lluRegion, lluEnabled)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_llu_btn")
                            ) {
                                Text("Salva Account")
                            }

                            OutlinedButton(
                                onClick = onTestLluSync,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_llu_btn")
                            ) {
                                Text("Sincronizza Ora")
                            }
                        }
                    }
                }
            }

            // Collegamento FreeStyle Notifiche Locali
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
                        Text(
                            text = "Notifiche Locali FreeStyle",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        PermissionRow(
                            title = "Permesso notifiche",
                            subtitle = if (uiState.hasNotificationPermission) "Attivo" else "Richiesto per mostrare i valori",
                            isDone = uiState.hasNotificationPermission,
                            buttonLabel = if (uiState.hasNotificationPermission) "OK" else "Attiva",
                            onClick = onRequestNotificationPermission,
                            enabled = !uiState.hasNotificationPermission,
                            testTag = "settings_notif_perm_btn"
                        )

                        PermissionRow(
                            title = "Accesso alle notifiche",
                            subtitle = if (uiState.hasListenerPermission) "Attivo" else "Richiesto per leggere LibreLink",
                            isDone = uiState.hasListenerPermission,
                            buttonLabel = if (uiState.hasListenerPermission) "Gestisci" else "Collega",
                            onClick = onOpenListenerSettings,
                            enabled = true,
                            testTag = "settings_listener_perm_btn"
                        )
                    }
                }
            }

            // Notifiche & Schermo Bloccato
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Notifiche e Schermo Bloccato",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        SettingSwitchRow(
                            title = "Notifica sempre attiva",
                            subtitle = "Mantiene visibile la glicemia nella barra di stato.",
                            checked = settings.persistentNotificationEnabled,
                            onCheckedChange = onSetServiceActive,
                            testTag = "switch_persistent_notification"
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        SettingSwitchRow(
                            title = "Mostra a schermo bloccato",
                            subtitle = "Leggibile sulla schermata di blocco senza sbloccare il telefono.",
                            checked = settings.publicLockscreenEnabled,
                            onCheckedChange = onSetPublicLockscreen,
                            testTag = "switch_public_lockscreen"
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        SettingSwitchRow(
                            title = "Numero in alto nella barra",
                            subtitle = "Mostra il valore numerico direttamente nell'icona della barra.",
                            checked = settings.dynamicStatusBarIcon,
                            onCheckedChange = onSetDynamicIcon,
                            testTag = "switch_dynamic_icon"
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        SettingSwitchRow(
                            title = "Avvisi fuori soglia",
                            subtitle = "Suona o vibra se la glicemia scende o sale oltre i limiti.",
                            checked = settings.alertsEnabled,
                            onCheckedChange = onSetAlertsEnabled,
                            testTag = "switch_alerts_enabled"
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = onSilence30Min,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("silence_alerts_button")
                        ) {
                            Text("Silenzia avvisi per 30 minuti")
                        }
                    }
                }
            }

            // Unità e Soglie Target
            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Unità e Soglie",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GlucoseUnit.entries.forEach { unit ->
                                FilterChip(
                                    selected = settings.unit == unit,
                                    onClick = { onSetUnit(unit) },
                                    label = { Text(unit.unitLabel) },
                                    modifier = Modifier.testTag("unit_chip_${unit.name.lowercase()}")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = "Soglia Bassa: ${GlucoseFormatter.formatWithUnit(lowSlider.roundToInt(), settings.unit)}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = lowSlider,
                            onValueChange = { lowSlider = it },
                            onValueChangeFinished = {
                                onSetThresholds(lowSlider.roundToInt(), highSlider.roundToInt())
                            },
                            valueRange = 55f..100f,
                            modifier = Modifier.testTag("slider_low_threshold")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Soglia Alta: ${GlucoseFormatter.formatWithUnit(highSlider.roundToInt(), settings.unit)}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = highSlider,
                            onValueChange = { highSlider = it },
                            onValueChangeFinished = {
                                onSetThresholds(lowSlider.roundToInt(), highSlider.roundToInt())
                            },
                            valueRange = 140f..260f,
                            modifier = Modifier.testTag("slider_high_threshold")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    isDone: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
    enabled: Boolean,
    testTag: String
) {
    val semantic = LocalGlucoseColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        ) {
            Icon(
                imageVector = if (isDone) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isDone) semantic.inRange else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.padding(horizontal = 5.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.testTag(testTag)
        ) {
            Text(buttonLabel)
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
