package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.GlucoseFormatter
import com.example.data.GlucoseStatus
import com.example.data.InsulinType
import com.example.libre.NfcScanResult
import com.example.ui.MainUiState
import com.example.ui.components.GlucoseTrendChart
import com.example.ui.components.InsulinAiAssistantCard
import com.example.ui.components.InsulinNotesCard
import com.example.ui.components.LockScreenPreviewCard
import com.example.ui.theme.LocalGlucoseColors

@Composable
fun DashboardScreen(
    uiState: MainUiState,
    onToggleService: (Boolean) -> Unit,
    onToggleLockscreenVisibility: (Boolean) -> Unit,
    onRefreshNotification: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenListenerSettings: () -> Unit,
    onOpenInstalledLibreApp: () -> Unit,
    onSelectChartRange: (Int) -> Unit,
    onAddInsulinNote: (units: Double, type: InsulinType, carbsGrams: Int?, note: String) -> Unit,
    onDeleteInsulinNote: (Long) -> Unit,
    onCalculateInsulinWithAi: (mealInput: String, carbRatio: Double, correctionFactor: Double, targetGlucose: Int, extraNote: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current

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
            // Avviso solo se mancano permessi essenziali
            item {
                AnimatedVisibility(
                    visible = !uiState.hasNotificationPermission || !uiState.hasListenerPermission
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = semantic.highContainer),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = semantic.high
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Attivazione necessaria",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Consenti le notifiche e abilita l'accesso a FreeStyle per ricevere i valori sullo schermo bloccato.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!uiState.hasNotificationPermission) {
                                    Button(
                                        onClick = onRequestNotificationPermission,
                                        modifier = Modifier.testTag("grant_notif_permission_btn")
                                    ) {
                                        Text("Consenti Notifiche")
                                    }
                                }
                                if (!uiState.hasListenerPermission) {
                                    OutlinedButton(
                                        onClick = onOpenListenerSettings,
                                        modifier = Modifier.testTag("open_listener_settings_btn")
                                    ) {
                                        Text("Collega FreeStyle")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Stato rilevamento app FreeStyle quando i permessi sono attivi ma non c'è ancora una lettura
            if (uiState.hasNotificationPermission &&
                uiState.hasListenerPermission &&
                uiState.latestReading == null
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = semantic.inRange
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = uiState.installedLibreApp?.let {
                                            "${it.displayName} rilevato"
                                        } ?: "In ascolto per FreeStyle",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (uiState.installedLibreApp != null) {
                                            "I valori appariranno non appena FreeStyle aggiorna o invia un avviso."
                                        } else {
                                            "Installa FreeStyle LibreLink oppure avvicina il sensore al telefono (NFC)."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (uiState.installedLibreApp != null) {
                                Spacer(modifier = Modifier.width(8.dp))
                                OutlinedButton(
                                    onClick = onOpenInstalledLibreApp,
                                    modifier = Modifier.testTag("open_freestyle_app_btn")
                                ) {
                                    Text("Apri")
                                }
                            }
                        }
                    }
                }
            }

            // Hero Card Glicemia
            item {
                val latest = uiState.latestReading
                val status = latest?.let {
                    GlucoseFormatter.evaluateStatus(it.valueMgDl, uiState.settings)
                }
                val accentColor = when (status) {
                    GlucoseStatus.CRITICAL_LOW, GlucoseStatus.LOW -> semantic.low
                    GlucoseStatus.HIGH, GlucoseStatus.CRITICAL_HIGH -> semantic.high
                    GlucoseStatus.IN_RANGE, null -> MaterialTheme.colorScheme.primary
                }
                val containerTint = when (status) {
                    GlucoseStatus.CRITICAL_LOW, GlucoseStatus.LOW -> semantic.lowContainer
                    GlucoseStatus.HIGH, GlucoseStatus.CRITICAL_HIGH -> semantic.highContainer
                    GlucoseStatus.IN_RANGE, null -> MaterialTheme.colorScheme.primaryContainer
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        accentColor.copy(alpha = 0.16f),
                                        MaterialTheme.colorScheme.surface
                                    )
                                )
                            )
                            .padding(20.dp)
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = containerTint,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = status?.labelIt ?: "In attesa di lettura",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = accentColor,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }

                                latest?.let {
                                    Text(
                                        text = GlucoseFormatter.formatElapsedTime(it.timestampMillis),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text(
                                        text = if (latest != null) {
                                            GlucoseFormatter.formatValue(latest.valueMgDl, uiState.settings.unit)
                                        } else {
                                            "--"
                                        },
                                        style = MaterialTheme.typography.displayLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.padding(bottom = 10.dp)) {
                                        Text(
                                            text = uiState.settings.unit.unitLabel,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        latest?.let {
                                            GlucoseFormatter.formatDelta(it.deltaMgDl, uiState.settings.unit)?.let { delta ->
                                                Text(
                                                    text = "$delta ${uiState.settings.unit.unitLabel}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = accentColor
                                                )
                                            }
                                        }
                                    }
                                }

                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(66.dp)
                                        .clip(CircleShape)
                                        .background(containerTint)
                                ) {
                                    Text(
                                        text = latest?.trendArrow?.symbol ?: "•",
                                        style = MaterialTheme.typography.displayMedium,
                                        color = accentColor
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = latest?.trendArrow?.labelIt ?: "Pronto alla lettura",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                TextButton(
                                    onClick = { onToggleService(!uiState.isServiceRunning) },
                                    modifier = Modifier.testTag("toggle_service_button")
                                ) {
                                    Icon(
                                        imageVector = if (uiState.isServiceRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(if (uiState.isServiceRunning) "Pausa Notifica" else "Attiva Notifica")
                                }
                            }
                        }
                    }
                }
            }

            // Grafico Andamento
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Andamento",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(3, 6, 12, 24).forEach { hours ->
                                    FilterChip(
                                        selected = uiState.selectedChartRangeHours == hours,
                                        onClick = { onSelectChartRange(hours) },
                                        label = { Text("${hours}h") },
                                        modifier = Modifier.testTag("chart_range_${hours}h")
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        GlucoseTrendChart(
                            readings = uiState.readings,
                            settings = uiState.settings,
                            rangeHours = uiState.selectedChartRangeHours
                        )
                    }
                }
            }

            // Note e Tracciamento Insulina
            item {
                InsulinNotesCard(
                    notes = uiState.insulinNotes,
                    onAddNote = onAddInsulinNote,
                    onDeleteNote = onDeleteInsulinNote
                )
            }

            // Assistente AI Calcolo Insulina
            item {
                InsulinAiAssistantCard(
                    latestReading = uiState.latestReading,
                    settings = uiState.settings,
                    aiState = uiState.insulinAiState,
                    onCalculate = onCalculateInsulinWithAi,
                    onRegisterSuggestedDose = { units, mealInput ->
                        val carbsDigits = mealInput.trim().takeWhile { it.isDigit() }.toIntOrNull()
                        val noteText = if (mealInput.isNotBlank()) {
                            "Da stima AI • $mealInput"
                        } else {
                            "Da stima AI"
                        }
                        onAddInsulinNote(units, InsulinType.RAPID, carbsDigits, noteText)
                    }
                )
            }

            // Anteprima e controllo Schermo Bloccato
            item {
                LockScreenPreviewCard(
                    latestReading = uiState.latestReading,
                    settings = uiState.settings,
                    isServiceRunning = uiState.isServiceRunning,
                    onToggleLockscreenVisibility = onToggleLockscreenVisibility,
                    onRefreshNotification = onRefreshNotification
                )
            }

            // Indicatore NFC automatico
            if (uiState.isNfcAvailable) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Nfc,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = if (uiState.isNfcEnabled) {
                                        "Lettura NFC attiva"
                                    } else {
                                        "Attiva l'NFC del telefono per leggere il sensore"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val nfcSub = when (val res = uiState.lastNfcResult) {
                                    is NfcScanResult.LibreReadingSuccess ->
                                        "${res.sensorModel} • ${res.sensorStateLabel}"
                                    is NfcScanResult.Error -> res.message
                                    null -> "Avvicina il telefono al sensore per controllarlo"
                                }
                                Text(
                                    text = nfcSub,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
