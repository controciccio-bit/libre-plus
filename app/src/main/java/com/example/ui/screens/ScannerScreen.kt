package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.MealAnalysisUiState
import com.example.data.ActiveInsulinCalculator
import com.example.data.AntiStackingEvaluator
import com.example.data.AntiStackingWarning
import com.example.data.BolusCalculator
import com.example.data.BolusDeliveryMode
import com.example.data.ExtendedBolusCalculator
import com.example.data.ExtendedBolusSplit
import com.example.data.FavoriteMeal
import com.example.data.GlycemicCurveEstimator
import com.example.data.MealHistoryMatcher
import com.example.data.StructuredMealNote
import com.example.data.VoiceInputHelper
import com.example.ui.GlucoUiState
import com.example.ui.components.AntiStackingConfirmationDialog
import com.example.ui.components.BarcodeLookupDialog
import com.example.ui.components.ExtendedBolusSection
import com.example.ui.components.GlucoseSafetyAlertBanner
import com.example.ui.components.HighDoseConfirmationDialog
import com.example.ui.components.MealGlycemicCurveCard
import com.example.ui.components.SimilarMealsHistoryCard
import com.example.ui.components.StructuredNotesChipsRow
import com.example.ui.theme.LocalGlucoseColors
import java.util.Locale

private val QUICK_MEAL_PRESETS = listOf(
    "Pasta al pomodoro 80g",
    "Pizza margherita",
    "Colazione cappuccino e cornetto",
    "Panino con prosciutto 70g",
    "Riso 80g e pollo",
    "Mela media + yogurt"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScannerScreen(
    uiState: GlucoUiState,
    onTakePhotoClick: () -> Unit,
    onPickPhotoClick: () -> Unit,
    onClearPhoto: () -> Unit,
    onAnalyzeMeal: (description: String, glucoseRaw: String, extraNote: String) -> Unit,
    onSaveAnalyzedMealLog: (
        title: String,
        recognizedItemsSummary: String,
        estimatedCarbsGrams: Int,
        approvedUnits: Double,
        glucoseRaw: String,
        note: String,
        extendedSplit: ExtendedBolusSplit?,
        carbsUncertaintyMin: Int?,
        carbsUncertaintyMax: Int?,
        scheduleTwoHourReminder: Boolean,
        structuredNotes: String,
        predictedGlucose2hMgDl: Int?
    ) -> Unit,
    onSaveCustomPreset: (label: String, immediatePercent: Int, durationHours: Int) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit = {},
    onCalculateManualMeal: (title: String, carbsGrams: Int, glucoseRaw: String, note: String) -> Unit = { _, _, _, _ -> },
    onOpenParametersTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantic = LocalGlucoseColors.current
    val settings = uiState.settings

    var foodDescription by remember { mutableStateOf("") }
    var glucoseInput by remember { mutableStateOf("") }
    var extraNote by remember { mutableStateOf("") }
    var showManualChoCard by remember { mutableStateOf(false) }
    var manualChoInput by remember { mutableStateOf("") }
    var showBarcodeDialog by remember { mutableStateOf(false) }
    var selectedStructuredNotes by remember { mutableStateOf(emptySet<StructuredMealNote>()) }
    var pendingFavoriteExtended by remember { mutableStateOf<FavoriteMeal?>(null) }
    var voiceUnavailableHint by remember { mutableStateOf(false) }

    val voiceMealLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val transcript = VoiceInputHelper.extractTranscript(result.resultCode, result.data)
        if (transcript != null) {
            foodDescription = VoiceInputHelper.mergeIntoEditableField(foodDescription, transcript)
        }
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
            // Hero Banner
            item {
                Card(
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(152.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_meal_scanner_hero_1796477709350),
                            contentDescription = "Scansione AI carboidrati e pasto",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.20f),
                                            Color.Black.copy(alpha = 0.78f)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(18.dp)
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "AI Nutrizione & Insulina",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Foto o descrizione del pasto",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Stima i carboidrati e calcola il bolo in base ai tuoi parametri.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.88f)
                            )
                        }
                    }
                }
            }

            // Offline notice banner: only AI analysis requires internet
            if (!uiState.isOnline) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("offline_mode_banner")
                    ) {
                        Text(
                            text = "Modalità offline attiva: calcolo dose, bolo prolungato, diario e promemoria funzionano senza rete. Solo l'analisi foto AI richiede internet.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            // Warning banner if exact alarm permission is denied (Android 12+)
            if (uiState.exactAlarmDenied) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = semantic.highContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("exact_alarm_warning_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = semantic.high,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Permesso allarmi esatti non attivo",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = semantic.high
                                )
                            }
                            Text(
                                text = "I promemoria della 2ª parte del bolo potrebbero subire ritardi con risparmio batteria. È attivo un avviso di riserva non esatto.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedButton(
                                onClick = onOpenExactAlarmSettings,
                                modifier = Modifier.testTag("open_exact_alarm_settings_banner_btn")
                            ) {
                                Text("Attiva nelle impostazioni")
                            }
                        }
                    }
                }
            }

            // Cattura Foto + Descrizione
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
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilledTonalButton(
                                onClick = onTakePhotoClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("take_photo_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Fotocamera")
                            }

                            OutlinedButton(
                                onClick = onPickPhotoClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pick_photo_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Galleria")
                            }
                        }

                        if (uiState.selectedPhotoBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(210.dp)
                                    .clip(RoundedCornerShape(16.dp))
                            ) {
                                Image(
                                    bitmap = uiState.selectedPhotoBitmap.asImageBitmap(),
                                    contentDescription = "Foto del pasto selezionata",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.62f),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                ) {
                                    IconButton(
                                        onClick = onClearPhoto,
                                        modifier = Modifier.testTag("clear_photo_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Rimuovi foto",
                                            tint = Color.White
                                        )
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = foodDescription,
                            onValueChange = { foodDescription = it },
                            label = {
                                Text(
                                    if (uiState.selectedPhotoBitmap != null) {
                                        "Dettagli o porzione (opzionale)"
                                    } else {
                                        "Descrivi cosa mangi e le porzioni"
                                    }
                                )
                            },
                            placeholder = { Text("es. 80g pasta al sugo + 1 mela") },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        if (VoiceInputHelper.isSpeechRecognitionAvailable(context)) {
                                            voiceUnavailableHint = false
                                            voiceMealLauncher.launch(
                                                VoiceInputHelper.buildSpeechIntent("Descrivi il pasto e le porzioni")
                                            )
                                        } else {
                                            voiceUnavailableHint = true
                                        }
                                    },
                                    modifier = Modifier.testTag("food_description_voice_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Mic,
                                        contentDescription = "Detta il pasto a voce"
                                    )
                                }
                            },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("food_description_input")
                        )
                        if (voiceUnavailableHint) {
                            Text(
                                text = "Dettatura vocale non disponibile su questo dispositivo: puoi scrivere o usare la foto.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        if (uiState.favoriteMeals.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Pasti preferiti (1 tocco)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    uiState.favoriteMeals.forEach { fav ->
                                        AssistChip(
                                            onClick = {
                                                foodDescription = fav.name
                                                manualChoInput = fav.carbsGrams.toString()
                                                pendingFavoriteExtended = fav
                                                onCalculateManualMeal(fav.name, fav.carbsGrams, glucoseInput, extraNote)
                                            },
                                            label = { Text("${fav.name} (${fav.carbsGrams}g)") },
                                            modifier = Modifier.testTag("use_favorite_meal_${fav.id}")
                                        )
                                    }
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            QUICK_MEAL_PRESETS.forEach { preset ->
                                AssistChip(
                                    onClick = { foodDescription = preset },
                                    label = { Text(preset) }
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedTextField(
                                value = glucoseInput,
                                onValueChange = { glucoseInput = it },
                                label = { Text("Glicemia (${settings.glucoseUnit.unitLabel})") },
                                placeholder = { Text("opz.") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Next
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("current_glucose_input")
                            )

                            OutlinedTextField(
                                value = extraNote,
                                onValueChange = { extraNote = it },
                                label = { Text("Nota / Sport") },
                                placeholder = { Text("opz.") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("meal_extra_note_input")
                            )
                        }

                        val parsedInputGlucoseMgDl = remember(glucoseInput, settings.glucoseUnit) {
                            BolusCalculator.parseGlucoseInputToMgDl(glucoseInput, settings.glucoseUnit)
                        }
                        val activeTargetForBanner = remember(settings) {
                            settings.resolveTargetGlucoseForTimestamp()
                        }
                        if (parsedInputGlucoseMgDl != null &&
                            (BolusCalculator.isHypoglycemia(parsedInputGlucoseMgDl) ||
                                parsedInputGlucoseMgDl < activeTargetForBanner)
                        ) {
                            GlucoseSafetyAlertBanner(
                                currentGlucoseMgDl = parsedInputGlucoseMgDl,
                                targetGlucoseMgDl = activeTargetForBanner,
                                glucoseUnit = settings.glucoseUnit
                            )
                        }

                        val inputSimilarMeals = remember(foodDescription, uiState.mealLogs) {
                            if (foodDescription.trim().length >= 3) {
                                MealHistoryMatcher.findSimilarMealsWithPostGlucose(
                                    queryText = foodDescription,
                                    logs = uiState.mealLogs
                                )
                            } else emptyList()
                        }
                        if (inputSimilarMeals.isNotEmpty() && uiState.analysisState !is MealAnalysisUiState.Success) {
                            SimilarMealsHistoryCard(
                                items = inputSimilarMeals,
                                glucoseUnit = settings.glucoseUnit
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                val activeSlot = settings.resolveActiveScheduleForTimestamp()
                                val icrStr = formatNum(settings.resolveCarbRatioForTimestamp())
                                val isfStr = formatNum(settings.resolveCorrectionFactorForTimestamp())
                                val targetVal = settings.resolveTargetGlucoseForTimestamp()
                                val slotSuffix = activeSlot?.let { " (${it.label})" } ?: ""
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Tune,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "I:C 1:${icrStr}g • Corr. ${isfStr} • Target $targetVal$slotSuffix",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = onOpenParametersTab) {
                                    Text("Modifica")
                                }
                            }
                        }

                        Button(
                            onClick = {
                                onAnalyzeMeal(foodDescription, glucoseInput, extraNote)
                            },
                            enabled = uiState.analysisState !is MealAnalysisUiState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("analyze_meal_btn")
                        ) {
                            if (uiState.analysisState is MealAnalysisUiState.Loading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Analisi AI in corso...")
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Analizza Carboidrati e Insulina")
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { showManualChoCard = !showManualChoCard },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("toggle_manual_cho_btn")
                            ) {
                                Text(
                                    if (showManualChoCard) "Chiudi manuale" else "CHO manuali"
                                )
                            }
                            OutlinedButton(
                                onClick = { showBarcodeDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("open_barcode_lookup_btn")
                            ) {
                                Text("Codice a barre")
                            }
                        }

                        StructuredNotesChipsRow(
                            selectedNotes = selectedStructuredNotes,
                            onToggleNote = { toggled ->
                                selectedStructuredNotes = if (toggled in selectedStructuredNotes) {
                                    selectedStructuredNotes - toggled
                                } else {
                                    selectedStructuredNotes + toggled
                                }
                            }
                        )

                        AnimatedVisibility(visible = showManualChoCard || uiState.analysisState is MealAnalysisUiState.Error) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("manual_cho_fallback_card")
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Calcolo rapido manuale (funziona anche offline)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    OutlinedTextField(
                                        value = manualChoInput,
                                        onValueChange = { manualChoInput = it.filter { ch -> ch.isDigit() } },
                                        label = { Text("Carboidrati totali (g)") },
                                        placeholder = { Text("es. 60") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("manual_cho_input")
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            val grams = manualChoInput.toIntOrNull() ?: 0
                                            onCalculateManualMeal(foodDescription, grams, glucoseInput, extraNote)
                                        },
                                        enabled = (manualChoInput.toIntOrNull() ?: 0) > 0,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("calculate_manual_cho_btn")
                                    ) {
                                        Text("Calcola bolo dai carboidrati")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Risultato o Errore AI
            item {
                AnimatedVisibility(visible = uiState.analysisState is MealAnalysisUiState.Error) {
                    val errorState = uiState.analysisState as? MealAnalysisUiState.Error
                    if (errorState != null) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("analysis_error_banner")
                        ) {
                            Text(
                                text = errorState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = uiState.analysisState is MealAnalysisUiState.Success) {
                    val successState = uiState.analysisState as? MealAnalysisUiState.Success
                    if (successState != null) {
                        val result = successState.result
                        var editableUnits by remember(result) {
                            mutableStateOf(String.format(Locale.US, "%.1f", result.suggestedUnits))
                        }
                        val favPreset = pendingFavoriteExtended?.takeIf {
                            it.name.equals(result.mealTitle, ignoreCase = true)
                        }
                        var extendedEnabled by remember(result) {
                            mutableStateOf(favPreset?.defaultExtendedEnabled ?: false)
                        }
                        var immediatePercent by remember(result) {
                            mutableIntStateOf(favPreset?.immediatePercent ?: 60)
                        }
                        var extendedDurationHours by remember(result) {
                            mutableIntStateOf(favPreset?.durationHours ?: 2)
                        }
                        var scheduleTwoHourReminder by remember(result, settings.enableTwoHourGlucoseReminder) {
                            mutableStateOf(settings.enableTwoHourGlucoseReminder)
                        }
                        var showHighDoseConfirm by remember { mutableStateOf(false) }
                        var pendingAntiStackingWarning by remember { mutableStateOf<AntiStackingWarning?>(null) }

                        val rawApprovedUnits = (editableUnits.replace(',', '.')
                            .toDoubleOrNull() ?: result.suggestedUnits).coerceAtLeast(0.0)
                        val approvedUnits = remember(rawApprovedUnits, settings.roundingStep) {
                            BolusCalculator.roundDose(rawApprovedUnits, settings.roundingStep)
                        }
                        val splitStartMillis = remember(result) { System.currentTimeMillis() }
                        val extendedSplit = remember(
                            approvedUnits,
                            immediatePercent,
                            settings.roundingStep,
                            extendedDurationHours,
                            splitStartMillis
                        ) {
                            ExtendedBolusCalculator.splitDose(
                                totalUnits = approvedUnits,
                                immediatePercent = immediatePercent,
                                step = settings.roundingStep,
                                durationHours = extendedDurationHours,
                                startTimeMillis = splitStartMillis
                            )
                        }

                        val activeTargetMgDl = remember(settings) {
                            settings.resolveTargetGlucoseForTimestamp()
                        }
                        val activeIsfMgDl = remember(settings) {
                            settings.resolveCorrectionFactorForTimestamp()
                        }
                        val currentGlucoseMgDl = remember(glucoseInput, settings.glucoseUnit) {
                            BolusCalculator.parseGlucoseInputToMgDl(glucoseInput, settings.glucoseUnit)
                        }
                        val resultSimilarMeals = remember(result, uiState.mealLogs) {
                            val query = buildString {
                                append(result.mealTitle)
                                result.recognizedFoods.forEach {
                                    append(' ')
                                    append(it.name)
                                }
                            }
                            MealHistoryMatcher.findSimilarMealsWithPostGlucose(
                                queryText = query,
                                logs = uiState.mealLogs
                            )
                        }
                        val curveComparison = remember(
                            result.predictedCurvePoints,
                            extendedEnabled,
                            extendedSplit,
                            activeIsfMgDl,
                            settings.insulinDurationHours,
                            settings.activeDeliveryMode
                        ) {
                            if (extendedEnabled && extendedSplit.extendedUnits > 0.0) {
                                GlycemicCurveEstimator.buildComparisonCurves(
                                    baseCurveNoBolus = result.predictedCurvePoints,
                                    split = extendedSplit,
                                    isfMgDlPerUnit = activeIsfMgDl,
                                    insulinDurationHours = settings.insulinDurationHours,
                                    deliveryMode = settings.activeDeliveryMode
                                )
                            } else null
                        }

                        val executeSave: () -> Unit = {
                            val summary = result.recognizedFoods.joinToString(", ") {
                                "${it.name} (${it.carbsGrams}g)"
                            }
                            val splitToSave = if (extendedEnabled && extendedSplit.extendedUnits > 0.0) {
                                extendedSplit
                            } else null
                            val needsNotificationPermission = scheduleTwoHourReminder ||
                                (splitToSave != null && settings.activeDeliveryMode == BolusDeliveryMode.PEN)
                            if (needsNotificationPermission) {
                                onRequestNotificationPermission()
                            }
                            val predicted2hMgDl = curveComparison?.extendedBolusCurve
                                ?.firstOrNull { it.minutesAfterMeal == 120 }?.predictedGlucoseMgDl
                                ?: curveComparison?.singleBolusCurve
                                    ?.firstOrNull { it.minutesAfterMeal == 120 }?.predictedGlucoseMgDl
                                ?: result.predictedCurvePoints
                                    .minByOrNull { kotlin.math.abs(it.minutesAfterMeal - 120) }?.predictedGlucoseMgDl

                            onSaveAnalyzedMealLog(
                                result.mealTitle,
                                summary,
                                result.totalCarbsGrams,
                                splitToSave?.approvedTotalUnits ?: approvedUnits,
                                glucoseInput,
                                extraNote.ifBlank { foodDescription },
                                splitToSave,
                                result.carbsUncertainty.minGrams,
                                result.carbsUncertainty.maxGrams,
                                scheduleTwoHourReminder,
                                StructuredMealNote.serialize(selectedStructuredNotes),
                                predicted2hMgDl
                            )
                            foodDescription = ""
                            glucoseInput = ""
                            extraNote = ""
                            selectedStructuredNotes = emptySet()
                            pendingFavoriteExtended = null
                        }

                        Card(
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("meal_analysis_result_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                            imageVector = Icons.Filled.Restaurant,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = result.mealTitle,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = "Affidabilità: ${result.confidenceLabel}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (currentGlucoseMgDl != null &&
                                    (BolusCalculator.isHypoglycemia(currentGlucoseMgDl) ||
                                        currentGlucoseMgDl < activeTargetMgDl)
                                ) {
                                    GlucoseSafetyAlertBanner(
                                        currentGlucoseMgDl = currentGlucoseMgDl,
                                        targetGlucoseMgDl = activeTargetMgDl,
                                        glucoseUnit = settings.glucoseUnit
                                    )
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = semantic.inRangeContainer,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Text(
                                                text = "Carboidrati",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = semantic.inRange
                                            )
                                            Text(
                                                text = "${result.totalCarbsGrams} g",
                                                style = MaterialTheme.typography.headlineMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = semantic.inRange
                                            )
                                            Text(
                                                text = "Intervallo: ${result.carbsUncertainty.formatIt()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.testTag("carbs_uncertainty_text")
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(modifier = Modifier.padding(14.dp)) {
                                            Text(
                                                text = "Insulina Stimata",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = BolusCalculator.formatUnits(result.suggestedUnits),
                                                style = MaterialTheme.typography.headlineMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = String.format(
                                                    Locale.US,
                                                    "Pasto %.1f + Corr. %.1f",
                                                    result.mealUnits,
                                                    result.correctionUnits
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Incertezza stima CHO: ${result.carbsUncertainty.formatIt()} — verifica la porzione reale prima di approvare la dose.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }

                                if (resultSimilarMeals.isNotEmpty()) {
                                    SimilarMealsHistoryCard(
                                        items = resultSimilarMeals,
                                        glucoseUnit = settings.glucoseUnit
                                    )
                                }

                                if (result.recognizedFoods.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Alimenti riconosciuti",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        result.recognizedFoods.forEach { food ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = "• ${food.name}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "${food.carbsGrams} g",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }

                                MealGlycemicCurveCard(
                                    points = result.predictedCurvePoints,
                                    speedLabel = result.glycemicSpeedLabel,
                                    glucoseUnit = settings.glucoseUnit,
                                    usedDefaultBaseline = result.usedDefaultBaseline,
                                    comparisonExtendedPoints = curveComparison?.extendedBolusCurve,
                                    comparisonSinglePoints = curveComparison?.singleBolusCurve
                                )

                                HorizontalDivider()

                                Text(
                                    text = result.explanationIt,
                                    style = MaterialTheme.typography.bodyMedium
                                )

                                if (result.warningsIt.isNotEmpty()) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = semantic.highContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = Icons.Filled.WarningAmber,
                                                    contentDescription = null,
                                                    tint = semantic.high,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(
                                                    text = "Avvertenze",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Bold,
                                                    color = semantic.high
                                                )
                                            }
                                            result.warningsIt.forEach { warning ->
                                                Text(
                                                    text = "• $warning",
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = editableUnits,
                                    onValueChange = { editableUnits = it },
                                    label = { Text("Dose totale approvata (U, step ${settings.roundingStep.labelIt})") },
                                    supportingText = {
                                        Text("Arrotondata allo step penna: ${BolusCalculator.formatUnits(approvedUnits)}")
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("editable_log_units_input")
                                )

                                ExtendedBolusSection(
                                    enabled = extendedEnabled,
                                    onEnabledChange = { extendedEnabled = it },
                                    immediatePercent = immediatePercent,
                                    onImmediatePercentChange = { immediatePercent = it },
                                    durationHours = extendedDurationHours,
                                    onDurationHoursChange = { extendedDurationHours = it },
                                    split = extendedSplit,
                                    roundingStep = settings.roundingStep,
                                    deliveryMode = settings.activeDeliveryMode,
                                    allPresets = settings.allExtendedBolusPresets(),
                                    onSaveCustomPreset = onSaveCustomPreset
                                )

                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = "Promemoria glicemia a 2 ore",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "Avviso facoltativo per salvare il valore nella stessa voce",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = scheduleTwoHourReminder,
                                            onCheckedChange = { scheduleTwoHourReminder = it },
                                            modifier = Modifier.testTag("reminder_2h_result_switch")
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        val iobSummary = ActiveInsulinCalculator.calculateSummary(
                                            logs = uiState.mealLogs,
                                            nowMillis = System.currentTimeMillis(),
                                            durationHours = settings.insulinDurationHours
                                        )
                                        val antiWarn = AntiStackingEvaluator.evaluate(
                                            summary = iobSummary,
                                            thresholdUnits = settings.antiStackingIobThresholdUnits,
                                            isCorrection = result.correctionUnits > 0.0
                                        )
                                        when {
                                            antiWarn != null -> pendingAntiStackingWarning = antiWarn
                                            approvedUnits > settings.highDoseConfirmationThresholdUnits -> showHighDoseConfirm = true
                                            else -> executeSave()
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("save_meal_log_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        if (extendedEnabled && extendedSplit.extendedUnits > 0.0) {
                                            "Salva bolo (${BolusCalculator.formatUnits(extendedSplit.immediateUnits)} + ${
                                                BolusCalculator.formatUnits(extendedSplit.extendedUnits)
                                            })"
                                        } else {
                                            "Salva nel Diario (${BolusCalculator.formatUnits(approvedUnits)})"
                                        }
                                    )
                                }

                                Text(
                                    text = "Stima orientativa personale: verifica sempre carboidrati, insulina attiva e schema terapeutico prima della somministrazione.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        pendingAntiStackingWarning?.let { warn ->
                            AntiStackingConfirmationDialog(
                                activeIobUnits = warn.activeIobUnits,
                                thresholdUnits = warn.thresholdUnits,
                                remainingMinutes = warn.remainingMinutes,
                                correctionUnitsLabel = BolusCalculator.formatUnits(approvedUnits),
                                onConfirm = {
                                    pendingAntiStackingWarning = null
                                    if (approvedUnits > settings.highDoseConfirmationThresholdUnits) {
                                        showHighDoseConfirm = true
                                    } else {
                                        executeSave()
                                    }
                                },
                                onDismiss = { pendingAntiStackingWarning = null }
                            )
                        }

                        if (showHighDoseConfirm) {
                            HighDoseConfirmationDialog(
                                doseUnits = approvedUnits,
                                thresholdUnits = settings.highDoseConfirmationThresholdUnits,
                                mealTitle = result.mealTitle,
                                isExtended = extendedEnabled && extendedSplit.extendedUnits > 0.0,
                                immediateUnits = extendedSplit.immediateUnits,
                                extendedUnits = extendedSplit.extendedUnits,
                                onConfirm = {
                                    showHighDoseConfirm = false
                                    executeSave()
                                },
                                onDismiss = { showHighDoseConfirm = false }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBarcodeDialog) {
        BarcodeLookupDialog(
            isOnline = uiState.isOnline,
            onUseProductCarbs = { productName, carbsGrams, portionGrams ->
                val title = "$productName (${portionGrams}g)"
                foodDescription = title
                manualChoInput = carbsGrams.toString()
                pendingFavoriteExtended = null
                onCalculateManualMeal(title, carbsGrams, glucoseInput, extraNote)
                showBarcodeDialog = false
            },
            onDismiss = { showBarcodeDialog = false }
        )
    }
}

private fun formatNum(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
