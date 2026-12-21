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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.OpenFoodFactsClient
import com.example.data.OpenFoodFactsProduct
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun BarcodeLookupDialog(
    isOnline: Boolean,
    onUseProductCarbs: (productName: String, carbsGrams: Int, portionGrams: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var barcodeText by remember { mutableStateOf("") }
    var portionText by remember { mutableStateOf("100") }
    var loading by remember { mutableStateOf(false) }
    var foundProduct by remember { mutableStateOf<OpenFoodFactsProduct?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val portionGrams = portionText.replace(',', '.').toDoubleOrNull()?.coerceIn(1.0, 2000.0) ?: 100.0
    val calculatedCarbs = foundProduct?.let {
        OpenFoodFactsClient.carbsForPortion(it.carbsPer100g, portionGrams)
    } ?: 0

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.QrCode2, contentDescription = null) },
        title = { Text("Cerca codice a barre") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Ricerca nutrizionale gratuita su Open Food Facts (nessuna chiave API).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!isOnline) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = OpenFoodFactsClient.OFFLINE_MESSAGE,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = barcodeText,
                    onValueChange = { barcodeText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Codice a barre (EAN/UPC)") },
                    placeholder = { Text("es. 8076800195057") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("barcode_input")
                )

                FilledTonalButton(
                    enabled = !loading && barcodeText.length >= 6 && isOnline,
                    onClick = {
                        loading = true
                        errorMessage = null
                        foundProduct = null
                        scope.launch {
                            val res = OpenFoodFactsClient.lookupProduct(barcodeText)
                            loading = false
                            res.onSuccess { product ->
                                foundProduct = product
                                errorMessage = null
                            }.onFailure { err ->
                                errorMessage = err.localizedMessage ?: OpenFoodFactsClient.NOT_FOUND_MESSAGE
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("barcode_search_btn")
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Ricerca in corso...")
                    } else {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cerca su Open Food Facts")
                    }
                }

                errorMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("barcode_error_box")
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                foundProduct?.let { product ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("barcode_result_box")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = product.productName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "Carboidrati: %.1f g / 100 g%s",
                                    product.carbsPer100g,
                                    if (product.servingSizeText.isNotBlank()) " • porzione etichetta: ${product.servingSizeText}" else ""
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = portionText,
                                    onValueChange = { portionText = it },
                                    label = { Text("Porzione (g)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("barcode_portion_input")
                                )
                                Text(
                                    text = "= $calculatedCarbs g CHO",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = foundProduct != null && calculatedCarbs > 0,
                onClick = {
                    val p = foundProduct ?: return@Button
                    onUseProductCarbs(p.productName, calculatedCarbs, portionGrams.toInt())
                },
                modifier = Modifier.testTag("barcode_use_carbs_btn")
            ) {
                Text("Usa carboidrati")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Chiudi") }
        }
    )
}
