package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.Check
import com.example.data.BolusCalculator
import com.example.data.GlucoseUnit
import com.example.data.ImportedEventType
import com.example.data.LastImportedSensorFile
import com.example.data.LibreViewDownloadHelper
import com.example.data.SensorImportDiagnostics
import com.example.data.SensorImportParser
import com.example.data.SensorImportPeriod
import com.example.data.SensorImportPreview
import com.example.data.SensorReading
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LatestSensorReadingStrip(
    reading: SensorReading,
    glucoseUnit: GlucoseUnit,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
        modifier = modifier
            .fillMaxWidth()
            .testTag("latest_sensor_reading_strip")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Sensors,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "Storico sensore: ${BolusCalculator.formatGlucose(reading.glucoseMgDl, glucoseUnit)} ${reading.trendArrow}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${reading.trendLabelIt()} • ${dateFmt.format(Date(reading.timestampMillis))} (solo storico)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun SensorImportCard(
    readingsCount: Int,
    latestReading: SensorReading?,
    oldestReading: SensorReading?,
    maxReadingsLimit: Int,
    glucoseUnit: GlucoseUnit,
    downloadFolderLabel: String?,
    lastImportedFile: LastImportedSensorFile?,
    importedEventsSummary: Map<ImportedEventType, Int> = emptyMap(),
    onLibreViewDownloadClick: () -> Unit,
    onChangeDownloadFolderClick: () -> Unit,
    onRevokeDownloadFolderClick: () -> Unit,
    onImportFileClick: () -> Unit,
    onClearSensorDataClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.ITALY) }
    val totalEventsCount = remember(importedEventsSummary) { importedEventsSummary.values.sum() }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier
            .fillMaxWidth()
            .testTag("sensor_import_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Sensors,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Sensore Glicemico (Storico)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Scarica il CSV da LibreView nel browser oppure importa manualmente un file CSV/JSON locale. Le letture restano storiche (diario, grafici e report) e non vengono mai usate per calcolo bolo, insulina attiva o avvisi ipo. Limite: ${numFmt.format(maxReadingsLimit)} letture.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = onLibreViewDownloadClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("libreview_download_btn")
            ) {
                Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Scarica dati da LibreView")
            }

            if (!downloadFolderLabel.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Rilevamento automatico attivo: $downloadFolderLabel",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = onChangeDownloadFolderClick,
                                modifier = Modifier.testTag("libreview_change_folder_btn")
                            ) {
                                Text("Cambia cartella")
                            }
                            TextButton(
                                onClick = onRevokeDownloadFolderClick,
                                modifier = Modifier.testTag("libreview_revoke_folder_btn")
                            ) {
                                Text("Revoca permesso")
                            }
                        }
                    }
                }
            }

            latestReading?.let { latest ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Ultima lettura storica: ${BolusCalculator.formatGlucose(latest.glucoseMgDl, glucoseUnit)} ${latest.trendArrow} • ${
                                dateFmt.format(Date(latest.timestampMillis))
                            }",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        val rangeLabel = SensorImportParser.formatDateRangeIt(
                            firstTs = oldestReading?.timestampMillis,
                            lastTs = latest.timestampMillis
                        )
                        Text(
                            text = "${numFmt.format(readingsCount)} letture salvate (periodo: $rangeLabel)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        lastImportedFile?.let { fileRec ->
                            Text(
                                text = "Ultimo file: ${fileRec.fileName} (${LibreViewDownloadHelper.formatFileSizeIt(fileRec.sizeBytes)})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (totalEventsCount > 0) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val eventSummaryText = remember(importedEventsSummary) {
                        importedEventsSummary.entries
                            .filter { it.value > 0 }
                            .joinToString(" • ") { "${it.key.labelIt}: ${numFmt.format(it.value)}" }
                    }
                    Text(
                        text = "Eventi CSV salvati (solo storico): $eventSummaryText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onImportFileClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_sensor_file_btn")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scegli file CSV / JSON")
                }
                if (readingsCount > 0 || totalEventsCount > 0) {
                    OutlinedButton(
                        onClick = onClearSensorDataClick,
                        modifier = Modifier.testTag("clear_sensor_data_btn")
                    ) {
                        Text("Rimuovi")
                    }
                }
            }
        }
    }
}

@Composable
fun SensorImportProgressDialog(
    title: String,
    linesRead: Int,
    onCancel: () -> Unit
) {
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.ITALY) }
    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("sensor_import_progress_dialog"),
        title = {
            Text(text = title, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = if (linesRead > 0) {
                        "Righe elaborate: ${numFmt.format(linesRead)}"
                    } else {
                        "Apertura file in streaming..."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Il file viene letto a blocchi in background per non bloccare l'app.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("sensor_import_cancel_btn")
            ) {
                Text("Annulla")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SensorImportPreviewDialog(
    fileName: String,
    preview: SensorImportPreview,
    selectedPeriod: SensorImportPeriod,
    selectedLimit: Int,
    selectedEventTypes: Set<ImportedEventType> = preview.detectedEventTypes,
    onSelectPeriod: (SensorImportPeriod) -> Unit,
    onSelectLimit: (Int) -> Unit,
    onToggleEventType: (ImportedEventType) -> Unit = {},
    onConfirmImport: () -> Unit,
    onCancel: () -> Unit
) {
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.ITALY) }
    val countInPeriod = preview.countForPeriod(selectedPeriod)
    val glucoseSelected = ImportedEventType.GLUCOSE_SENSOR in selectedEventTypes
    val willTrim = glucoseSelected && countInPeriod > selectedLimit
    val expectedImported = preview.totalSelectedCountForPeriod(
        period = selectedPeriod,
        selectedTypes = selectedEventTypes,
        glucoseLimit = selectedLimit
    )
    val periodEventCounts = preview.eventCountsForPeriod(selectedPeriod)
    val availableTypes = remember(preview) {
        ImportedEventType.entries.filter { (preview.eventCountsAll[it] ?: 0) > 0 }
    }

    AlertDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("sensor_import_preview_dialog"),
        title = {
            Text("Anteprima importazione", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Formato: ${preview.formatDetected}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        preview.headerLineNumber?.let { lineNo ->
                            Text(
                                text = "Intestazione trovata alla riga $lineNo",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Righe lette: ${numFmt.format(preview.linesRead)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Periodo nel file: ${SensorImportParser.formatDateRangeIt(preview.firstTimestampMillis, preview.lastTimestampMillis)}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = if (preview.convertedFromMmol) {
                                "Unità rilevata: mmol/L → convertita in mg/dL (× 18,018)"
                            } else {
                                "Unità rilevata: mg/dL"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (preview.convertedFromMmol) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (preview.convertedFromMmol) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "I valori in mmol/L saranno convertiti in mg/dL moltiplicando per 18,018.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Periodo da importare",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SensorImportPeriod.entries.forEach { period ->
                        val count = preview.countForPeriod(period)
                        val totalAllInPeriod = preview.eventCountsForPeriod(period).values.sum()
                        val displayCount = if (count > 0) count else totalAllInPeriod
                        FilterChip(
                            selected = selectedPeriod == period,
                            onClick = { onSelectPeriod(period) },
                            label = { Text("${period.labelIt} (${numFmt.format(displayCount)})") },
                            modifier = Modifier.testTag("sensor_period_${period.name.lowercase(Locale.ROOT)}")
                        )
                    }
                }

                if (availableTypes.isNotEmpty()) {
                    Text(
                        text = "Tipi di dati da importare",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        availableTypes.forEach { type ->
                            val typeCount = periodEventCounts[type] ?: 0
                            val isSelected = type in selectedEventTypes
                            FilterChip(
                                selected = isSelected,
                                onClick = { onToggleEventType(type) },
                                leadingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                label = { Text("${type.labelIt} (${numFmt.format(typeCount)})") },
                                modifier = Modifier.testTag("sensor_type_${type.name.lowercase(Locale.ROOT)}")
                            )
                        }
                    }
                }

                if (glucoseSelected) {
                    Text(
                        text = "Limite massimo letture glucosio salvate",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SensorImportParser.LIMIT_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = selectedLimit == preset,
                                onClick = { onSelectLimit(preset) },
                                label = { Text(numFmt.format(preset)) },
                                modifier = Modifier.testTag("sensor_limit_$preset")
                            )
                        }
                    }
                }

                if (willTrim) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Nel periodo scelto ci sono ${numFmt.format(countInPeriod)} letture sensore: saranno conservate le ${numFmt.format(selectedLimit)} più recenti (${numFmt.format(countInPeriod - selectedLimit)} più vecchie escluse).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                val skippedParts = buildList {
                    if (preview.metadataLinesSkipped > 0) add("${numFmt.format(preview.metadataLinesSkipped)} righe servizio")
                    if (preview.nonGlucoseRows > 0) add("${numFmt.format(preview.nonGlucoseRows)} righe non-sensore")
                    if (preview.duplicateTimestamps > 0) add("${numFmt.format(preview.duplicateTimestamps)} duplicati glucosio")
                    if (preview.duplicateEventsCount > 0) add("${numFmt.format(preview.duplicateEventsCount)} duplicati eventi")
                    if (preview.invalidDateRows > 0) add("${numFmt.format(preview.invalidDateRows)} date non valide")
                    if (preview.invalidValueRows > 0) add("${numFmt.format(preview.invalidValueRows)} valori fuori scala")
                }
                if (skippedParts.isNotEmpty()) {
                    Text(
                        text = "Dettaglio scansione (duplicati esclusi automaticamente): ${skippedParts.joinToString(", ")}.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = "Pronti da importare (solo storico/statistiche): ${numFmt.format(expectedImported)} elementi.",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmImport,
                enabled = expectedImported > 0,
                modifier = Modifier.testTag("sensor_import_confirm_btn")
            ) {
                Text("Importa ${numFmt.format(expectedImported)}")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("sensor_import_preview_cancel_btn")
            ) {
                Text("Annulla")
            }
        }
    )
}

@Composable
fun SensorImportErrorDialog(
    diagnostics: SensorImportDiagnostics,
    onDismiss: () -> Unit
) {
    val numFmt = remember { NumberFormat.getIntegerInstance(Locale.ITALY) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("sensor_import_error_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text("Impossibile importare il file", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = diagnostics.reason,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Righe lette: ${numFmt.format(diagnostics.linesRead)}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        diagnostics.headerPreview?.takeIf { it.isNotBlank() }?.let { preview ->
                            Text(
                                text = "Anteprima intestazione rilevata: $preview",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (diagnostics.metadataLinesSkipped > 0) {
                            Text(
                                text = "Righe di servizio saltate: ${numFmt.format(diagnostics.metadataLinesSkipped)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (diagnostics.nonGlucoseRows > 0) {
                            Text(
                                text = "Righe senza valore glucosio: ${numFmt.format(diagnostics.nonGlucoseRows)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (diagnostics.invalidDateRows > 0) {
                            Text(
                                text = "Date non valide: ${numFmt.format(diagnostics.invalidDateRows)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (diagnostics.invalidValueRows > 0) {
                            Text(
                                text = "Valori glicemici non validi: ${numFmt.format(diagnostics.invalidValueRows)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("sensor_import_error_ok_btn")
            ) {
                Text("Chiudi")
            }
        }
    )
}
