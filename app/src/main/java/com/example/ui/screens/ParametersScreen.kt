package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.BolusCalculator
import com.example.data.CarbRatioPresets
import com.example.data.CarbRatioSchedule
import com.example.data.DeviceReminderConfig
import com.example.data.EmergencyCardData
import com.example.data.ExtendedBolusPreset
import com.example.data.FavoriteMeal
import com.example.data.GlucoseUnit
import com.example.data.PenRoundingStep
import com.example.data.TherapySettings
import com.example.ui.GlucoUiState
import com.example.ui.components.BackupRestoreCard
import com.example.ui.components.CarbRatioScheduleEditorDialog
import com.example.ui.components.CarbRatioSchedulesCard
import com.example.ui.components.DeliveryAndSafetySettingsCard
import com.example.ui.components.DeviceRemindersCard
import com.example.ui.components.ExtendedBolusPresetsCard
import com.example.ui.components.FavoriteMealsCard
import com.example.ui.components.ParameterHistoryCard
import com.example.ui.components.PdfReportCard
import com.example.ui.components.PersonalEmergencyCardSection
import com.example.ui.components.SensorImportCard
import com.example.ui.theme.LocalGlucoseColors
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParametersScreen(
    uiState: GlucoUiState,
    userEmail: String?,
    onSaveParameters: (
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit,
        carbRatioSchedules: List<CarbRatioSchedule>
    ) -> Unit,
    onSaveSafetyAndMode: (
        useInsulinPump: Boolean,
        highDoseThresholdUnits: Double,
        antiStackingThresholdUnits: Double,
        enableTwoHourReminder: Boolean
    ) -> Unit,
    onAddCustomPreset: (label: String, immediatePercent: Int, durationHours: Int) -> Unit,
    onDeleteCustomPreset: (ExtendedBolusPreset) -> Unit,
    onSaveFavoriteMeal: (FavoriteMeal) -> Unit = {},
    onDeleteFavoriteMeal: (FavoriteMeal) -> Unit = {},
    onExportBackupClick: () -> Unit,
    onImportBackupClick: () -> Unit,
    onRunAutoBackupNowClick: () -> Unit = {},
    onRestoreLastAutoBackupClick: () -> Unit = {},
    onExportPdfReportClick: (periodDays: Int) -> Unit = {},
    onLibreViewDownloadClick: () -> Unit = {},
    onChangeLibreViewFolderClick: () -> Unit = {},
    onRevokeLibreViewFolderClick: () -> Unit = {},
    onImportSensorFileClick: () -> Unit = {},
    onClearSensorDataClick: () -> Unit = {},
    onSaveDeviceReminderConfig: (DeviceReminderConfig) -> Unit = {},
    onMarkSensorReplacedNow: () -> Unit = {},
    onMarkSiteReplacedNow: () -> Unit = {},
    onSaveEmergencyCard: (EmergencyCardData) -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = uiState.settings
    val semantic = LocalGlucoseColors.current

    var icRatioText by remember(settings.carbRatioGramsPerUnit) {
        mutableStateOf(formatDecimal(settings.carbRatioGramsPerUnit))
    }
    var isfText by remember(settings.correctionFactorMgDlPerUnit) {
        mutableStateOf(formatDecimal(settings.correctionFactorMgDlPerUnit))
    }
    var targetText by remember(settings.targetGlucoseMgDl) {
        mutableStateOf(settings.targetGlucoseMgDl.toString())
    }
    var selectedRounding by remember(settings.roundingStep) {
        mutableStateOf(settings.roundingStep)
    }
    var selectedUnit by remember(settings.glucoseUnit) {
        mutableStateOf(settings.glucoseUnit)
    }
    var schedules by remember(settings.carbRatioSchedules) {
        mutableStateOf(settings.carbRatioSchedules)
    }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var editingSchedule by remember { mutableStateOf<CarbRatioSchedule?>(null) }

    val parsedIcr = icRatioText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
        ?: settings.carbRatioGramsPerUnit
    val parsedIsf = isfText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
        ?: settings.correctionFactorMgDlPerUnit
    val parsedTarget = targetText.toIntOrNull()?.coerceIn(70, 200) ?: settings.targetGlucoseMgDl

    val previewSettings = remember(
        parsedIcr,
        parsedIsf,
        parsedTarget,
        selectedRounding,
        selectedUnit,
        schedules
    ) {
        TherapySettings(
            glucoseUnit = selectedUnit,
            carbRatioGramsPerUnit = parsedIcr,
            correctionFactorMgDlPerUnit = parsedIsf,
            targetGlucoseMgDl = parsedTarget,
            roundingStep = selectedRounding,
            carbRatioSchedules = schedules
        )
    }
    val activeSlot = remember(previewSettings) {
        previewSettings.resolveActiveScheduleForTimestamp()
    }
    val activeEffectiveRatio = remember(previewSettings) {
        previewSettings.resolveCarbRatioForTimestamp()
    }
    val activeEffectiveIsf = remember(previewSettings) {
        previewSettings.resolveCorrectionFactorForTimestamp()
    }
    val activeEffectiveTarget = remember(previewSettings) {
        previewSettings.resolveTargetGlucoseForTimestamp()
    }
    val referenceEstimate = remember(previewSettings) {
        BolusCalculator.calculateReference(
            carbsGrams = 60.0,
            currentGlucoseMgDl = 160,
            settings = previewSettings
        )
    }

    val persistWithSchedules: (List<CarbRatioSchedule>) -> Unit = { updatedSchedules ->
        val sorted = updatedSchedules.sortedBy { it.startMinutes }
        schedules = sorted
        onSaveParameters(
            parsedIcr,
            parsedIsf,
            parsedTarget,
            selectedRounding,
            selectedUnit,
            sorted
        )
    }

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
            item {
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
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudDone,
                                    contentDescription = null,
                                    tint = semantic.inRange
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "Sincronizzazione Cloud Attiva",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = userEmail?.takeIf { it.isNotBlank() }
                                            ?: "Account Google collegato",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Text(
                            text = "Diario, insulina attiva e parametri restano salvati nel tuo account Google anche dopo aggiornamenti o cambi dispositivo.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = onSignOutClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Esci / Cambia account Google")
                        }
                    }
                }
            }

            item {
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
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Parametri Schema Insulinico",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = "Questi valori guidano il calcolo dell'insulina rapida quando analizzi un pasto con foto o descrizione.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = icRatioText,
                            onValueChange = { icRatioText = it },
                            label = { Text("Rapporto I:C base / predefinito (g CHO per 1 U)") },
                            supportingText = {
                                Text("Esempio: 10 significa 1 U ogni 10 g CHO (usato fuori dalle fasce orarie)")
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("param_ic_ratio_input")
                        )

                        OutlinedTextField(
                            value = isfText,
                            onValueChange = { isfText = it },
                            label = { Text("Fattore di Correzione / ISF base (mg/dL per 1 U)") },
                            supportingText = {
                                Text("Di quanti mg/dL scende la glicemia con 1 U rapida (usato fuori dalle fasce orarie)")
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("param_isf_input")
                        )

                        OutlinedTextField(
                            value = targetText,
                            onValueChange = { targetText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Glicemia Target base (mg/dL)") },
                            supportingText = {
                                Text("Valore obiettivo (70–200, usato fuori dalle fasce orarie)")
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("param_target_glucose_input")
                        )

                        HorizontalDivider()

                        Text(
                            text = "Arrotondamento penna insulina",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PenRoundingStep.entries.forEach { step ->
                                FilterChip(
                                    selected = selectedRounding == step,
                                    onClick = { selectedRounding = step },
                                    label = { Text(step.labelIt) },
                                    modifier = Modifier.testTag("rounding_chip_${step.name}")
                                )
                            }
                        }

                        Text(
                            text = "Unità di misura glicemia",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlucoseUnit.entries.forEach { unit ->
                                FilterChip(
                                    selected = selectedUnit == unit,
                                    onClick = { selectedUnit = unit },
                                    label = { Text(unit.unitLabel) },
                                    modifier = Modifier.testTag("unit_chip_${unit.name}")
                                )
                            }
                        }

                        Button(
                            onClick = {
                                val icr = icRatioText.replace(',', '.').toDoubleOrNull() ?: -1.0
                                val isf = isfText.replace(',', '.').toDoubleOrNull() ?: -1.0
                                val target = (targetText.toIntOrNull() ?: settings.targetGlucoseMgDl)
                                    .coerceIn(70, 200)
                                onSaveParameters(
                                    icr,
                                    isf,
                                    target,
                                    selectedRounding,
                                    selectedUnit,
                                    schedules
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_parameters_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Salva Parametri")
                        }
                    }
                }
            }

            item {
                CarbRatioSchedulesCard(
                    schedules = schedules,
                    baseCarbRatio = parsedIcr,
                    baseIsf = parsedIsf,
                    baseTargetGlucose = parsedTarget,
                    activeScheduleId = activeSlot?.id,
                    activeEffectiveRatio = activeEffectiveRatio,
                    activeEffectiveIsf = activeEffectiveIsf,
                    activeEffectiveTarget = activeEffectiveTarget,
                    onLoadTypicalPresets = {
                        persistWithSchedules(
                            CarbRatioPresets.standardDaySchedules(
                                baseRatio = parsedIcr,
                                baseCorrectionFactor = parsedIsf,
                                baseTargetGlucose = parsedTarget
                            )
                        )
                    },
                    onAddScheduleClick = {
                        editingSchedule = null
                        showScheduleDialog = true
                    },
                    onEditScheduleClick = { slot ->
                        editingSchedule = slot
                        showScheduleDialog = true
                    },
                    onDeleteScheduleClick = { slot ->
                        persistWithSchedules(schedules.filterNot { it.id == slot.id })
                    },
                    onClearAllSchedulesClick = {
                        persistWithSchedules(emptyList())
                    }
                )
            }

            item {
                DeliveryAndSafetySettingsCard(
                    useInsulinPump = settings.useInsulinPump,
                    highDoseThresholdUnits = settings.highDoseConfirmationThresholdUnits,
                    antiStackingThresholdUnits = settings.antiStackingIobThresholdUnits,
                    enableTwoHourReminder = settings.enableTwoHourGlucoseReminder,
                    onSaveSafetyAndMode = onSaveSafetyAndMode
                )
            }

            item {
                ExtendedBolusPresetsCard(
                    customPresets = settings.extendedBolusPresets.filter { !it.isBuiltIn },
                    onAddPreset = onAddCustomPreset,
                    onDeletePreset = onDeleteCustomPreset
                )
            }

            item {
                FavoriteMealsCard(
                    favoriteMeals = uiState.favoriteMeals,
                    onSaveFavorite = onSaveFavoriteMeal,
                    onDeleteFavorite = onDeleteFavoriteMeal
                )
            }

            item {
                BackupRestoreCard(
                    diaryCount = uiState.mealLogs.size,
                    lastAutoBackupMillis = uiState.lastAutoBackupMillis,
                    onExportBackupClick = onExportBackupClick,
                    onImportBackupClick = onImportBackupClick,
                    onRunAutoBackupNowClick = onRunAutoBackupNowClick,
                    onRestoreLastAutoBackupClick = onRestoreLastAutoBackupClick
                )
            }

            item {
                PdfReportCard(onExportPdf = onExportPdfReportClick)
            }

            item {
                ParameterHistoryCard(entries = uiState.parameterHistory)
            }

            item {
                val importedSummary = remember(uiState.importedSensorEvents) {
                    com.example.data.SensorEventCodec.summarizeByType(uiState.importedSensorEvents)
                }
                SensorImportCard(
                    readingsCount = uiState.sensorReadings.size,
                    latestReading = uiState.sensorReadings.firstOrNull(),
                    oldestReading = uiState.sensorReadings.lastOrNull(),
                    maxReadingsLimit = uiState.sensorMaxReadingsLimit,
                    glucoseUnit = settings.glucoseUnit,
                    downloadFolderLabel = uiState.libreViewFolderLabel,
                    lastImportedFile = uiState.libreViewLastImportedFile,
                    importedEventsSummary = importedSummary,
                    onLibreViewDownloadClick = onLibreViewDownloadClick,
                    onChangeDownloadFolderClick = onChangeLibreViewFolderClick,
                    onRevokeDownloadFolderClick = onRevokeLibreViewFolderClick,
                    onImportFileClick = onImportSensorFileClick,
                    onClearSensorDataClick = onClearSensorDataClick
                )
            }

            item {
                DeviceRemindersCard(
                    config = uiState.deviceReminderConfig,
                    onSaveConfig = onSaveDeviceReminderConfig,
                    onMarkSensorReplacedNow = onMarkSensorReplacedNow,
                    onMarkSiteReplacedNow = onMarkSiteReplacedNow,
                    onRequestNotificationPermission = onRequestNotificationPermission
                )
            }

            item {
                PersonalEmergencyCardSection(
                    cardData = uiState.emergencyCardData,
                    onSaveCard = onSaveEmergencyCard
                )
            }

            item {
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Calculate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Esempio di Calcolo in Tempo Reale",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            text = "Con un pasto da 60 g di carboidrati, glicemia a ${
                                BolusCalculator.formatGlucose(160, selectedUnit)
                            } e parametri attivi ora (I:C 1:${formatDecimal(activeEffectiveRatio)}g • ISF ${
                                formatDecimal(activeEffectiveIsf)
                            } • Target $activeEffectiveTarget${
                                activeSlot?.let { " – ${it.label}" } ?: " – Base"
                            }):",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "Pasto: ${BolusCalculator.formatUnits(referenceEstimate.mealUnits)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = "Correzione: ${BolusCalculator.formatUnits(referenceEstimate.correctionUnits)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Totale penna",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = BolusCalculator.formatUnits(referenceEstimate.totalRoundedUnits),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = semantic.inRangeContainer.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = semantic.inRange,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "I parametri vengono sincronizzati nel tuo account cloud (con cache locale offline). GlucoPulse offre un supporto educativo e non sostituisce il parere del medico.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showScheduleDialog) {
            CarbRatioScheduleEditorDialog(
                initialSlot = editingSchedule,
                defaultRatio = parsedIcr,
                defaultIsf = parsedIsf,
                defaultTargetGlucose = parsedTarget,
                onDismiss = {
                    showScheduleDialog = false
                    editingSchedule = null
                },
                onConfirm = { savedSlot ->
                    val updated = if (editingSchedule == null) {
                        schedules + savedSlot
                    } else {
                        schedules.map { if (it.id == savedSlot.id) savedSlot else it }
                    }
                    persistWithSchedules(updated)
                    showScheduleDialog = false
                    editingSchedule = null
                }
            )
        }
    }
}

private fun formatDecimal(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
