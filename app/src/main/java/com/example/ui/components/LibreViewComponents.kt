package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BolusCalculator
import com.example.data.DiscoveredCsvCandidate
import com.example.data.GlucoseUnit
import com.example.data.LibreViewDownloadHelper
import com.example.data.SensorImportParser
import com.example.data.SensorReading
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import com.example.data.ImportedSensorEvent
import com.example.data.SensorEventCodec

@Composable
fun HistoricalSensorSummaryCard(
    readings: List<SensorReading>,
    glucoseUnit: GlucoseUnit,
    importedEvents: List<ImportedSensorEvent> = emptyList(),
    modifier: Modifier = Modifier
) {
    if (readings.isEmpty() && importedEvents.isEmpty()) return
    val summary = remember(readings) { SensorImportParser.buildHistoricalSummary(readings) }
    val latest = remember(readings) { readings.maxByOrNull { it.timestampMillis } }
    val eventsSummary = remember(importedEvents) { SensorEventCodec.summarizeByType(importedEvents) }
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.ITALY) }
    val chartReadings = remember(readings) {
        readings.take(96).sortedBy { it.timestampMillis }
    }

    val lineColor = MaterialTheme.colorScheme.primary
    val targetBandColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("historical_sensor_summary_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ShowChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Storico sensore importato",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (summary != null) {
                            "${numFmt.format(summary.count)} letture (${SensorImportParser.formatDateRangeIt(summary.firstTimestampMillis, summary.lastTimestampMillis)})"
                        } else {
                            "${numFmt.format(importedEvents.size)} eventi CSV storici"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (chartReadings.size >= 2) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                ) {
                    val minG = minOf(50, chartReadings.minOf { it.glucoseMgDl }).toFloat()
                    val maxG = maxOf(250, chartReadings.maxOf { it.glucoseMgDl }).toFloat()
                    val rangeG = (maxG - minG).coerceAtLeast(40f)
                    val firstTs = chartReadings.first().timestampMillis
                    val spanTs = (chartReadings.last().timestampMillis - firstTs).coerceAtLeast(1L)

                    fun yFor(g: Float): Float {
                        val norm = ((g - minG) / rangeG).coerceIn(0f, 1f)
                        return size.height * (1f - norm)
                    }

                    // 70-180 mg/dL reference band
                    val y180 = yFor(180f)
                    val y70 = yFor(70f)
                    drawRect(
                        color = targetBandColor,
                        topLeft = Offset(0f, y180),
                        size = androidx.compose.ui.geometry.Size(size.width, (y70 - y180).coerceAtLeast(2f))
                    )

                    val path = Path()
                    chartReadings.forEachIndexed { idx, r ->
                        val x = ((r.timestampMillis - firstTs).toFloat() / spanTs.toFloat()) * size.width
                        val y = yFor(r.glucoseMgDl.toFloat())
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path = path,
                        color = lineColor,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            if (summary != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricPill(
                        label = "Media storica",
                        value = BolusCalculator.formatGlucose(summary.averageMgDl, glucoseUnit),
                        modifier = Modifier.weight(1f)
                    )
                    MetricPill(
                        label = "In target (70–180)",
                        value = "${summary.timeInRangePercent}%",
                        modifier = Modifier.weight(1f)
                    )
                    MetricPill(
                        label = "Min / Max",
                        value = "${BolusCalculator.formatGlucose(summary.minMgDl, glucoseUnit)} / ${BolusCalculator.formatGlucose(summary.maxMgDl, glucoseUnit)}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (eventsSummary.isNotEmpty()) {
                val summaryLine = eventsSummary.entries
                    .filter { it.value > 0 }
                    .joinToString(" • ") { "${it.key.labelIt}: ${numFmt.format(it.value)}" }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Eventi CSV importati: $summaryLine",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Text(
                text = buildString {
                    if (latest != null) {
                        append("Ultima lettura nel file: ${BolusCalculator.formatGlucose(latest.glucoseMgDl, glucoseUnit)} ${latest.trendArrow} (${dateFmt.format(Date(latest.timestampMillis))}). ")
                    }
                    append("Solo storico per diario, grafici, statistiche e report — mai usati per calcolo bolo, insulina attiva o ipo.")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun LibreViewFolderPermissionDialog(
    onGrantFolderClick: () -> Unit,
    onManualPickerClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("libreview_folder_permission_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Filled.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Accesso alla cartella Download", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Per rilevare automaticamente il CSV appena scaricato da LibreView, seleziona una sola volta la cartella Download dal selettore di sistema Android.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "• Nessuna email o password LibreView richiesta né salvata.\n• Nessun accesso generico allo storage.\n• Puoi revocare o cambiare la cartella in qualsiasi momento nelle Impostazioni.",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onGrantFolderClick,
                modifier = Modifier.testTag("libreview_grant_folder_btn")
            ) {
                Text("Seleziona cartella")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onManualPickerClick,
                    modifier = Modifier.testTag("libreview_perm_manual_btn")
                ) {
                    Text("Scegli file")
                }
                TextButton(onClick = onDismiss) {
                    Text("Annulla")
                }
            }
        }
    )
}

@Composable
fun LibreViewGuidedFlowDialog(
    folderLabel: String?,
    onOpenBrowserClick: () -> Unit,
    onChangeFolderClick: () -> Unit,
    onManualPickerClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("libreview_guided_flow_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Filled.CloudDownload,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Scarica dati da LibreView", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "L'accesso avviene esclusivamente nel tuo browser di sistema: GlucoPulse non chiede e non salva credenziali LibreView.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "1. Accedi a LibreView nel browser (libreview.com)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "2. Scarica il file CSV dei dati glicemia (\"Scarica dati glicemia\" / \"Download Glucose Data\")",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "3. Torna in GlucoPulse: rileveremo il CSV in ${folderLabel ?: "Download"} e apriremo l'anteprima",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Text(
                    text = "Nota: si apre la home di LibreView perché l'URL diretto di esportazione varia in base a regione e sessione.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onChangeFolderClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cambia cartella")
                    }
                    OutlinedButton(
                        onClick = onManualPickerClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("File manuale")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onOpenBrowserClick,
                modifier = Modifier.testTag("libreview_open_browser_btn")
            ) {
                Icon(Icons.Filled.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Apri LibreView")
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
fun LibreViewScanningFolderDialog(
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("libreview_scanning_folder_dialog"),
        title = {
            Text("Ricerca CSV nella cartella Download", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = "Controllo i file CSV scaricati dopo l'apertura del browser...",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Annulla")
            }
        }
    )
}

@Composable
fun LibreViewNoCsvFoundDialog(
    folderLabel: String?,
    onRecheckClick: () -> Unit,
    onManualPickerClick: () -> Unit,
    onReopenLibreViewClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("libreview_no_csv_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Nessun nuovo CSV rilevato", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Non è stato trovato alcun CSV LibreLink/LibreView scaricato dopo l'apertura del browser in ${folderLabel ?: "cartella selezionata"}. Per sicurezza nessun file vecchio viene importato automaticamente.",
                    style = MaterialTheme.typography.bodySmall
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onRecheckClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("libreview_recheck_btn")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ho scaricato, ricontrolla")
                    }
                    OutlinedButton(
                        onClick = onManualPickerClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("libreview_no_file_manual_btn")
                    ) {
                        Text("Scegli file manualmente")
                    }
                    OutlinedButton(
                        onClick = onReopenLibreViewClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("libreview_reopen_browser_btn")
                    ) {
                        Text("Riapri LibreView")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Chiudi")
            }
        }
    )
}

@Composable
fun LibreViewMultipleCandidatesDialog(
    candidates: List<DiscoveredCsvCandidate>,
    onSelectCandidate: (DiscoveredCsvCandidate) -> Unit,
    onManualPickerClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("libreview_multiple_candidates_dialog"),
        title = {
            Text("Più CSV recenti trovati", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Seleziona quale file CSV vuoi aprire in anteprima:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                candidates.forEachIndexed { idx, candidate ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelectCandidate(candidate) }
                            .testTag("libreview_candidate_$idx")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Description,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${dateFmt.format(Date(candidate.lastModifiedMillis))} • ${
                                        LibreViewDownloadHelper.formatFileSizeIt(candidate.sizeBytes)
                                    }",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onManualPickerClick) {
                    Text("Scegli altro")
                }
                TextButton(onClick = onDismiss) {
                    Text("Annulla")
                }
            }
        }
    )
}

@Composable
fun LibreViewAlreadyImportedDialog(
    candidate: DiscoveredCsvCandidate,
    onPreviewAnywayClick: (DiscoveredCsvCandidate) -> Unit,
    onManualPickerClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("libreview_already_imported_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("File già importato", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Il file rilevato corrisponde all'ultimo già importato (stesso nome, dimensione e data):",
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(candidate.displayName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${dateFmt.format(Date(candidate.lastModifiedMillis))} • ${LibreViewDownloadHelper.formatFileSizeIt(candidate.sizeBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "Se lo reimporti comunque, le letture già presenti per lo stesso orario non creeranno duplicati.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onPreviewAnywayClick(candidate) },
                modifier = Modifier.testTag("libreview_reimport_anyway_btn")
            ) {
                Text("Apri anteprima")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onManualPickerClick) {
                    Text("Altro file")
                }
                TextButton(onClick = onDismiss) {
                    Text("Chiudi")
                }
            }
        }
    )
}

@Composable
fun LibreViewPermissionRevokedDialog(
    onGrantFolderClick: () -> Unit,
    onManualPickerClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("libreview_permission_revoked_dialog"),
        title = {
            Text("Permesso cartella Download mancante", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "L'accesso alla cartella Download è stato negato o revocato. Puoi concederlo di nuovo oppure selezionare direttamente il file CSV manualmente.",
                    style = MaterialTheme.typography.bodySmall
                )
                HorizontalDivider()
            }
        },
        confirmButton = {
            Button(
                onClick = onManualPickerClick,
                modifier = Modifier.testTag("libreview_revoked_manual_btn")
            ) {
                Text("Scegli file manualmente")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onGrantFolderClick) {
                    Text("Concedi cartella")
                }
                TextButton(onClick = onDismiss) {
                    Text("Chiudi")
                }
            }
        }
    )
}
