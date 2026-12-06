package com.example.ui.screens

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
import androidx.compose.material.icons.filled.ContentCopy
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ai.MealAnalysisUiState
import com.example.ai.getAppCheckDebugToken
import com.example.data.BolusCalculator
import com.example.data.DoseCategory
import com.example.ui.GlucoUiState
import com.example.ui.components.MealGlycemicCurveCard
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
    onSaveMealLog: (
        title: String,
        recognizedItemsSummary: String,
        carbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseRaw: String,
        note: String
    ) -> Unit,
    onOpenParametersTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalGlucoseColors.current
    val settings = uiState.settings

    var foodDescription by remember { mutableStateOf("") }
    var glucoseInput by remember { mutableStateOf("") }
    var extraNote by remember { mutableStateOf("") }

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
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("food_description_input")
                        )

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
                                val icrStr = formatNum(settings.carbRatioGramsPerUnit)
                                val isfStr = formatNum(settings.correctionFactorMgDlPerUnit)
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
                                        text = "I:C 1:${icrStr}g • Corr. ${isfStr} • Target ${settings.targetGlucoseMgDl}",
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
                    }
                }
            }

            // Risultato o Errore AI
            item {
                AnimatedVisibility(visible = uiState.analysisState is MealAnalysisUiState.Error) {
                    val errorState = uiState.analysisState as? MealAnalysisUiState.Error
                    if (errorState != null) {
                        val context = LocalContext.current
                        @Suppress("DEPRECATION")
                        val clipboard = LocalClipboardManager.current
                        val isAppCheckErr = "App Check" in errorState.message ||
                            ("token" in errorState.message.lowercase() && "invalid" in errorState.message.lowercase())
                        val debugToken = if (BuildConfig.DEBUG && isAppCheckErr) {
                            getAppCheckDebugToken(context)
                        } else {
                            null
                        }

                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("analysis_error_banner")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = errorState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                if (!debugToken.isNullOrBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(debugToken))
                                        },
                                        modifier = Modifier.testTag("copy_appcheck_debug_token_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Copia Debug Token")
                                    }
                                }
                            }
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
                                                text = "CHO stimati",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                    usedDefaultBaseline = result.usedDefaultBaseline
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

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedTextField(
                                        value = editableUnits,
                                        onValueChange = { editableUnits = it },
                                        label = { Text("Unità reali (U)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier
                                            .weight(0.9f)
                                            .testTag("editable_log_units_input")
                                    )

                                    Button(
                                        onClick = {
                                            val finalUnits = editableUnits.replace(',', '.')
                                                .toDoubleOrNull() ?: result.suggestedUnits
                                            val summary = result.recognizedFoods.joinToString(", ") {
                                                "${it.name} (${it.carbsGrams}g)"
                                            }
                                            onSaveMealLog(
                                                result.mealTitle,
                                                summary,
                                                result.totalCarbsGrams,
                                                finalUnits,
                                                DoseCategory.MEAL_BOLUS,
                                                glucoseInput,
                                                extraNote.ifBlank { foodDescription }
                                            )
                                            foodDescription = ""
                                            glucoseInput = ""
                                            extraNote = ""
                                        },
                                        modifier = Modifier
                                            .weight(1.3f)
                                            .testTag("save_meal_log_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Salva nel Diario")
                                    }
                                }

                                Text(
                                    text = "Stima orientativa AI: verifica sempre con il tuo schema terapeutico o diabetologo prima della somministrazione.",
                                    style = MaterialTheme.typography.bodySmall,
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

private fun formatNum(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
