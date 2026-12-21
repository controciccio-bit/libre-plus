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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import com.example.data.BolusCalculator
import com.example.data.GlucoseUnit
import com.example.data.SensorReading
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LatestSensorReadingStrip(
    reading: SensorReading,
    glucoseUnit: GlucoseUnit,
    onUseInCalculator: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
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
                        text = "Sensore importato: ${BolusCalculator.formatGlucose(reading.glucoseMgDl, glucoseUnit)} ${reading.trendArrow}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${reading.trendLabelIt()} • ${dateFmt.format(Date(reading.timestampMillis))}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (onUseInCalculator != null) {
                TextButton(
                    onClick = onUseInCalculator,
                    modifier = Modifier.testTag("use_sensor_glucose_btn")
                ) {
                    Text("Usa")
                }
            }
        }
    }
}

@Composable
fun SensorImportCard(
    readingsCount: Int,
    latestReading: SensorReading?,
    glucoseUnit: GlucoseUnit,
    onImportFileClick: () -> Unit,
    onClearSensorDataClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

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
                    text = "Sensore Glicemico (Importazione File)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "Importa letture da file CSV (anche export LibreView) o JSON/Nightscout locale, senza servizi cloud a pagamento né chiavi API. L'ultima lettura con freccia di tendenza compare accanto al calcolo dose e nel confronto previsto/reale.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            latestReading?.let { latest ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Ultima lettura: ${BolusCalculator.formatGlucose(latest.glucoseMgDl, glucoseUnit)} ${latest.trendArrow} (${latest.trendLabelIt()}) • ${
                            dateFmt.format(Date(latest.timestampMillis))
                        } • $readingsCount letture salvate",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onImportFileClick,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("import_sensor_file_btn")
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Importa CSV / JSON")
                }
                if (readingsCount > 0) {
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
