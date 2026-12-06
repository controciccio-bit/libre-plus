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
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ai.AiConnectionSource
import com.example.ai.FoodInsulinAiAdvisor
import com.example.data.BolusCalculator
import com.example.data.GlucoseUnit
import com.example.data.PenRoundingStep
import com.example.data.TherapySettings
import com.example.ui.GlucoUiState
import com.example.ui.theme.LocalGlucoseColors
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ParametersScreen(
    uiState: GlucoUiState,
    onSaveParameters: (
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit
    ) -> Unit,
    onSaveProxyConfig: (String, String) -> Unit,
    onSaveGeminiApiKey: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = uiState.settings
    val semantic = LocalGlucoseColors.current

    var proxyUrlText by remember(settings.customProxyUrl) {
        mutableStateOf(settings.customProxyUrl)
    }
    var proxyTokenText by remember(settings.customProxyToken) {
        mutableStateOf(settings.customProxyToken)
    }
    var showProxyToken by remember { mutableStateOf(false) }

    var apiKeyText by remember(settings.customGeminiApiKey) {
        mutableStateOf(settings.customGeminiApiKey)
    }
    var showApiKey by remember { mutableStateOf(false) }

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

    val parsedIcr = icRatioText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
        ?: settings.carbRatioGramsPerUnit
    val parsedIsf = isfText.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
        ?: settings.correctionFactorMgDlPerUnit
    val parsedTarget = targetText.toIntOrNull()?.coerceIn(70, 200) ?: settings.targetGlucoseMgDl

    val previewSettings = remember(parsedIcr, parsedIsf, parsedTarget, selectedRounding, selectedUnit) {
        TherapySettings(
            glucoseUnit = selectedUnit,
            carbRatioGramsPerUnit = parsedIcr,
            correctionFactorMgDlPerUnit = parsedIsf,
            targetGlucoseMgDl = parsedTarget,
            roundingStep = selectedRounding
        )
    }
    val referenceEstimate = remember(previewSettings) {
        BolusCalculator.calculateReference(
            carbsGrams = 60.0,
            currentGlucoseMgDl = 160,
            settings = previewSettings
        )
    }

    val hasCustomProxy = settings.customProxyUrl.isNotBlank()
    val hasCustomKey = settings.customGeminiApiKey.isNotBlank()
    val activeConnection = remember(
        settings.customProxyUrl,
        settings.customProxyToken,
        settings.customGeminiApiKey
    ) {
        FoodInsulinAiAdvisor.resolveConnectionConfig(
            customProxyUrl = settings.customProxyUrl,
            customProxyToken = settings.customProxyToken,
            customApiKey = settings.customGeminiApiKey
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
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.CloudQueue,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Server Proxy Gemini",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            val (badgeText, badgeBg, badgeFg) = when (activeConnection.source) {
                                AiConnectionSource.CUSTOM_PROXY -> Triple("Attivo (Proxy)", semantic.inRangeContainer, semantic.inRange)
                                AiConnectionSource.BUILD_PROXY -> Triple("Attivo (Proxy build)", semantic.inRangeContainer, semantic.inRange)
                                AiConnectionSource.CUSTOM_API_KEY,
                                AiConnectionSource.BUILD_API_KEY -> Triple("Usa API diretta", semantic.inRangeContainer, semantic.inRange)
                                AiConnectionSource.FIREBASE_AI_LOGIC -> Triple("Firebase AI", semantic.highContainer, semantic.high)
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = badgeBg
                            ) {
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeFg,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Text(
                            text = if (activeConnection.source == AiConnectionSource.BUILD_PROXY) {
                                "Proxy preconfigurato attivo su: ${activeConnection.proxyUrl}. Puoi lasciare i campi vuoti oppure inserire un altro URL/token personale."
                            } else {
                                "Soluzione fissa senza inserire chiavi nell'app: collega l'URL HTTPS del tuo proxy dove risiede al sicuro la tua GEMINI_API_KEY."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = proxyUrlText,
                            onValueChange = { proxyUrlText = it },
                            label = { Text("URL Proxy HTTPS (opzionale se già attivo)") },
                            placeholder = { Text("https://libre-plus.onrender.com") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("proxy_url_input")
                        )

                        OutlinedTextField(
                            value = proxyTokenText,
                            onValueChange = { proxyTokenText = it },
                            label = { Text("Token Proxy (opzionale)") },
                            placeholder = { Text("PROXY_APP_TOKEN configurato sul server") },
                            singleLine = true,
                            visualTransformation = if (showProxyToken) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { showProxyToken = !showProxyToken }) {
                                    Icon(
                                        imageVector = if (showProxyToken) {
                                            Icons.Filled.VisibilityOff
                                        } else {
                                            Icons.Filled.Visibility
                                        },
                                        contentDescription = if (showProxyToken) "Nascondi token" else "Mostra token"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("proxy_token_input")
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = { onSaveProxyConfig(proxyUrlText, proxyTokenText) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_proxy_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Salva Proxy")
                            }

                            if (hasCustomProxy || proxyUrlText.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        proxyUrlText = ""
                                        proxyTokenText = ""
                                        onSaveProxyConfig("", "")
                                    },
                                    modifier = Modifier.testTag("clear_proxy_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Rimuovi proxy",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "In alternativa: Chiave API Gemini diretta",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        OutlinedTextField(
                            value = apiKeyText,
                            onValueChange = { apiKeyText = it },
                            label = { Text("Gemini API Key (opzionale)") },
                            placeholder = { Text("AIzaSy...") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { showApiKey = !showApiKey }) {
                                    Icon(
                                        imageVector = if (showApiKey) {
                                            Icons.Filled.VisibilityOff
                                        } else {
                                            Icons.Filled.Visibility
                                        },
                                        contentDescription = if (showApiKey) "Nascondi chiave" else "Mostra chiave"
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gemini_api_key_input")
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = { onSaveGeminiApiKey(apiKeyText) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("save_gemini_api_key_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Salva Chiave API")
                            }

                            if (hasCustomKey || apiKeyText.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        apiKeyText = ""
                                        onSaveGeminiApiKey("")
                                    },
                                    modifier = Modifier.testTag("clear_gemini_api_key_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Rimuovi chiave",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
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
                            label = { Text("Rapporto Insulina/Carboidrati (g CHO per 1 U)") },
                            supportingText = { Text("Esempio: 10 significa che 1 unità copre 10 g di carboidrati") },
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
                            label = { Text("Fattore di Correzione / Sensibilità (mg/dL per 1 U)") },
                            supportingText = { Text("Di quanti mg/dL scende la glicemia con 1 unità rapida") },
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
                            label = { Text("Glicemia Target (mg/dL)") },
                            supportingText = { Text("Valore obiettivo su cui calcolare eventuali correzioni (70–200)") },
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
                                    selectedUnit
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
                            text = "Con un pasto da 60 g di carboidrati e glicemia pre-pasto a ${
                                BolusCalculator.formatGlucose(160, selectedUnit)
                            }:",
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
                                    text = "Parametri e chiave API vengono salvati solo sul tuo dispositivo. GlucoPulse offre un supporto educativo e non sostituisce il parere del medico.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDecimal(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
