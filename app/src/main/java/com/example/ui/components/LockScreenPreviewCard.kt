package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.GlucoseFormatter
import com.example.data.GlucoseReadingEntity
import com.example.data.UserSettings
import com.example.ui.theme.LocalGlucoseColors

@Composable
fun LockScreenPreviewCard(
    latestReading: GlucoseReadingEntity?,
    settings: UserSettings,
    isServiceRunning: Boolean,
    onToggleLockscreenVisibility: (Boolean) -> Unit,
    onRefreshNotification: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current

    val valueTitle = if (latestReading != null) {
        val v = GlucoseFormatter.formatWithUnit(latestReading.valueMgDl, settings.unit)
        val d = GlucoseFormatter.formatDelta(latestReading.deltaMgDl, settings.unit)?.let { " ($it)" } ?: ""
        "$v ${latestReading.trendArrow.symbol}$d"
    } else {
        "In attesa di lettura"
    }

    val subtitle = if (latestReading != null) {
        val status = GlucoseFormatter.evaluateStatus(latestReading.valueMgDl, settings).labelIt
        val elapsed = GlucoseFormatter.formatElapsedTime(latestReading.timestampMillis)
        "$status • $elapsed"
    } else {
        "Quando FreeStyle invia una lettura apparirà qui e sullo schermo bloccato"
    }

    val badgeValue = if (latestReading != null) {
        GlucoseFormatter.formatValue(latestReading.valueMgDl, settings.unit)
    } else {
        "--"
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.NotificationsActive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Notifica Schermo Bloccato",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                Surface(
                    color = if (isServiceRunning) semantic.inRangeContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (isServiceRunning) "Attiva" else "Disattiva",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isServiceRunning) semantic.inRange else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f))
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(18.dp)
                    )
                    .padding(12.dp)
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (settings.publicLockscreenEnabled) Icons.Filled.Lock else Icons.Filled.LockOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (settings.publicLockscreenEnabled) {
                                "Visibile a schermo bloccato e sbloccato"
                            } else {
                                "Nascosta a schermo bloccato"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(14.dp),
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            ) {
                                Text(
                                    text = badgeValue,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (settings.publicLockscreenEnabled) {
                                        valueTitle
                                    } else {
                                        "LibrePulse • Contenuto nascosto"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (settings.publicLockscreenEnabled) {
                                        subtitle
                                    } else {
                                        "Sblocca il telefono per leggere il valore"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Mostra a schermo bloccato",
                    style = MaterialTheme.typography.bodyLarge
                )
                Switch(
                    checked = settings.publicLockscreenEnabled,
                    onCheckedChange = onToggleLockscreenVisibility,
                    modifier = Modifier.testTag("dashboard_lockscreen_switch")
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onRefreshNotification,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("refresh_notification_button")
            ) {
                Text("Aggiorna Notifica")
            }
        }
    }
}
