package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.ExtendedBolusPresets
import com.example.data.FavoriteMeal
import kotlin.math.roundToInt

@Composable
fun FavoriteMealsCard(
    favoriteMeals: List<FavoriteMeal>,
    onSaveFavorite: (FavoriteMeal) -> Unit,
    onDeleteFavorite: (FavoriteMeal) -> Unit,
    modifier: Modifier = Modifier
) {
    var editingMeal by remember { mutableStateOf<FavoriteMeal?>(null) }
    var showEditor by remember { mutableStateOf(false) }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.fillMaxWidth()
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bookmark,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Pasti Preferiti",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                OutlinedButton(
                    onClick = {
                        editingMeal = null
                        showEditor = true
                    },
                    modifier = Modifier.testTag("add_favorite_meal_btn")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Aggiungi")
                }
            }

            Text(
                text = "Salva i tuoi piatti abituali (funzionano anche offline) con carboidrati e divisione bolo prolungato opzionale per usarli con un tocco.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (favoriteMeals.isEmpty()) {
                Text(
                    text = "Nessun pasto preferito salvato.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                favoriteMeals.forEach { meal ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = meal.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val splitTxt = meal.splitLabelIt()?.let { " • Prolungato $it" }.orEmpty()
                                Text(
                                    text = "${meal.carbsGrams} g CHO$splitTxt",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = {
                                        editingMeal = meal
                                        showEditor = true
                                    },
                                    modifier = Modifier.testTag("edit_favorite_${meal.id}")
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Modifica ${meal.name}")
                                }
                                IconButton(
                                    onClick = { onDeleteFavorite(meal) },
                                    modifier = Modifier.testTag("delete_favorite_${meal.id}")
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Elimina ${meal.name}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        FavoriteMealEditorDialog(
            initialMeal = editingMeal,
            onSave = { meal ->
                onSaveFavorite(meal)
                showEditor = false
                editingMeal = null
            },
            onDismiss = {
                showEditor = false
                editingMeal = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FavoriteMealEditorDialog(
    initialMeal: FavoriteMeal? = null,
    onSave: (FavoriteMeal) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(initialMeal) { mutableStateOf(initialMeal?.name.orEmpty()) }
    var carbsText by remember(initialMeal) { mutableStateOf(initialMeal?.carbsGrams?.toString().orEmpty()) }
    var useExtended by remember(initialMeal) { mutableStateOf(initialMeal?.defaultExtendedEnabled ?: false) }
    var pct by remember(initialMeal) { mutableIntStateOf(initialMeal?.immediatePercent ?: 60) }
    var dur by remember(initialMeal) { mutableIntStateOf(initialMeal?.durationHours ?: 2) }

    val carbsVal = carbsText.toIntOrNull()?.coerceIn(1, 600)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialMeal == null) "Nuovo pasto preferito" else "Modifica pasto preferito") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome pasto (es. Colazione solita)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("favorite_name_input")
                )
                OutlinedTextField(
                    value = carbsText,
                    onValueChange = { carbsText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Carboidrati (g)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("favorite_carbs_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Preimposta bolo prolungato", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = useExtended,
                        onCheckedChange = { useExtended = it }
                    )
                }
                if (useExtended) {
                    Text("Parte immediata: $pct%", style = MaterialTheme.typography.labelLarge)
                    Slider(
                        value = pct.toFloat(),
                        onValueChange = { pct = it.roundToInt().coerceIn(0, 100) },
                        valueRange = 0f..100f,
                        steps = 19
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExtendedBolusPresets.ALLOWED_DURATIONS.forEach { h ->
                            FilterChip(
                                selected = dur == h,
                                onClick = { dur = h },
                                label = { Text("${h}h") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.trim().isNotEmpty() && carbsVal != null,
                onClick = {
                    val meal = FavoriteMeal(
                        id = initialMeal?.id ?: "fav_${System.currentTimeMillis()}",
                        name = name.trim().take(60),
                        carbsGrams = carbsVal!!,
                        defaultExtendedEnabled = useExtended,
                        immediatePercent = pct,
                        durationHours = dur
                    )
                    onSave(meal)
                },
                modifier = Modifier.testTag("favorite_save_btn")
            ) {
                Text("Salva")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla") }
        }
    )
}
