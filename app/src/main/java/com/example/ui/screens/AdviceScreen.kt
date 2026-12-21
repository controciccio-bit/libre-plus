package com.example.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.QuestionAnswer
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.AdviceEngine
import com.example.data.ContextualAdviceItem
import com.example.data.EducationalCard
import com.example.data.PatternAnalyzer
import com.example.data.PatternCategory
import com.example.data.SensorStatisticsEngine
import com.example.data.VisitQuestionGenerator
import com.example.ui.GlucoUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdviceScreen(
    uiState: GlucoUiState,
    onJumpToStats: () -> Unit,
    onToggleFavoriteCard: (String) -> Unit,
    onSetContextualAlertsEnabled: (Boolean) -> Unit,
    onToggleMutedCategory: (PatternCategory) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) } // 0 = Dai tuoi dati, 1 = Schede utili, 2 = Per la visita
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var onlyFavorites by rememberSaveable { mutableStateOf(false) }

    val stats14 = remember(uiState.sensorReadings, uiState.importedSensorEvents) {
        if (uiState.sensorReadings.isNotEmpty()) {
            SensorStatisticsEngine.compute(uiState.sensorReadings, uiState.importedSensorEvents, 14)
        } else null
    }
    val stats90 = remember(uiState.sensorReadings, uiState.importedSensorEvents) {
        if (uiState.sensorReadings.isNotEmpty()) {
            SensorStatisticsEngine.compute(uiState.sensorReadings, uiState.importedSensorEvents, 90)
        } else null
    }
    val patterns14 = remember(
        uiState.sensorReadings,
        uiState.importedSensorEvents,
        uiState.mealLogs,
        uiState.settings
    ) {
        PatternAnalyzer.analyze(
            sensorReadings = uiState.sensorReadings,
            importedEvents = uiState.importedSensorEvents,
            mealLogs = uiState.mealLogs,
            settings = uiState.settings,
            periodDays = 14
        )
    }
    val patterns90 = remember(
        uiState.sensorReadings,
        uiState.importedSensorEvents,
        uiState.mealLogs,
        uiState.settings
    ) {
        PatternAnalyzer.analyze(
            sensorReadings = uiState.sensorReadings,
            importedEvents = uiState.importedSensorEvents,
            mealLogs = uiState.mealLogs,
            settings = uiState.settings,
            periodDays = 90
        )
    }
    val combinedPatterns = remember(patterns14, patterns90) {
        val seenIds = HashSet<String>()
        buildList {
            patterns14.forEach { if (seenIds.add(it.category.name + "_" + (it.timeWindowLabel ?: it.title))) add(it) }
            patterns90.forEach { if (seenIds.add(it.category.name + "_" + (it.timeWindowLabel ?: it.title))) add(it) }
        }
    }

    val contextualItems = remember(combinedPatterns, uiState.advicePreferences) {
        AdviceEngine.buildContextualAdvice(combinedPatterns, uiState.advicePreferences)
    }
    val filteredCards = remember(searchQuery, uiState.advicePreferences.favoriteCardIds, onlyFavorites) {
        AdviceEngine.searchCards(searchQuery, uiState.advicePreferences.favoriteCardIds, onlyFavorites)
    }
    val visitQuestions = remember(combinedPatterns, stats14, stats90, uiState.parameterHistory) {
        VisitQuestionGenerator.generate(
            patterns = combinedPatterns,
            stats14 = stats14,
            stats90 = stats90,
            parameterHistory = uiState.parameterHistory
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                DisclaimerBanner()
            }

            item {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = { Text("Dai tuoi dati (${contextualItems.size})") },
                        modifier = Modifier.testTag("advice_tab_from_data")
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = { Text("Schede utili (${AdviceEngine.educationalCards.size})") },
                        modifier = Modifier.testTag("advice_tab_cards")
                    )
                    FilterChip(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        label = { Text("Per la visita (${visitQuestions.size})") },
                        modifier = Modifier.testTag("advice_tab_visit")
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    item {
                        ContextualAlertsSettingsCard(
                            enabled = uiState.advicePreferences.contextualAlertsEnabled,
                            mutedCategories = uiState.advicePreferences.mutedCategories,
                            onSetEnabled = onSetContextualAlertsEnabled,
                            onToggleCategory = onToggleMutedCategory
                        )
                    }
                    if (contextualItems.isEmpty()) {
                        item {
                            Card(
                                shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Nessuna osservazione ricorrente attiva al momento",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Quando i dati del diario o del sensore storico mostrano discese notturne, post-pasto ripetuti, correzioni con IOB elevata o note sport/alcol, li troverai qui descritti in modo prudente.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedButton(
                                        onClick = onJumpToStats,
                                        modifier = Modifier.testTag("advice_empty_see_data_btn")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Vedi dati e statistiche")
                                    }
                                }
                            }
                        }
                    } else {
                        items(contextualItems, key = { it.signature }) { item ->
                            ContextualAdviceCard(
                                item = item,
                                onSeeDataClick = onJumpToStats
                            )
                        }
                    }
                }

                1 -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Cerca nelle schede educative") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (searchQuery.isNotEmpty()) {
                                        IconButton(onClick = { searchQuery = "" }) {
                                            Icon(Icons.Filled.Clear, contentDescription = "Svuota ricerca")
                                        }
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("advice_cards_search_input")
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = onlyFavorites,
                                    onClick = { onlyFavorites = !onlyFavorites },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (onlyFavorites) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    },
                                    label = { Text("Solo preferite (${uiState.advicePreferences.favoriteCardIds.size})") },
                                    modifier = Modifier.testTag("advice_cards_favorites_filter")
                                )
                            }
                        }
                    }

                    if (filteredCards.isEmpty()) {
                        item {
                            Text(
                                text = "Nessuna scheda corrisponde ai filtri attuali.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp)
                            )
                        }
                    } else {
                        items(filteredCards, key = { it.id }) { card ->
                            EducationalCardItem(
                                card = card,
                                isFavorite = card.id in uiState.advicePreferences.favoriteCardIds,
                                onToggleFavorite = { onToggleFavoriteCard(card.id) }
                            )
                        }
                    }

                    item {
                        WhenToContactDoctorCard()
                    }
                }

                2 -> {
                    item {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Filled.QuestionAnswer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Text(
                                        text = "Domande suggerite per il diabetologo",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "Elenco generato dai tuoi pattern recenti, statistiche sensore e storico modifiche parametri. Le stesse domande vengono incluse nel Report PDF.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                HorizontalDivider()
                                visitQuestions.forEachIndexed { idx, q ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "${idx + 1}. $q",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            val body = buildString {
                                                appendLine("GlucoPulse — Domande per la visita diabetologica")
                                                appendLine()
                                                visitQuestions.forEachIndexed { i, q ->
                                                    appendLine("${i + 1}. $q")
                                                }
                                            }
                                            val intent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_SUBJECT, "Domande per la visita diabetologica")
                                                putExtra(Intent.EXTRA_TEXT, body)
                                            }
                                            context.startActivity(Intent.createChooser(intent, "Condividi domande visita"))
                                        },
                                        modifier = Modifier.testTag("advice_share_visit_questions_btn")
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Condividi elenco")
                                    }
                                    TextButton(onClick = onJumpToStats) {
                                        Text("Vedi dati")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        WhenToContactDoctorCard()
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DisclaimerBanner() {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = AdviceEngine.MEDICAL_DISCLAIMER_IT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContextualAlertsSettingsCard(
    enabled: Boolean,
    mutedCategories: Set<PatternCategory>,
    onSetEnabled: (Boolean) -> Unit,
    onToggleCategory: (PatternCategory) -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text(
                            text = "Avvisi contestuali dai pattern",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Un solo avviso informativo per ogni nuovo schema osservato, senza ripetizioni.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onSetEnabled,
                    modifier = Modifier.testTag("advice_contextual_switch")
                )
            }

            if (enabled) {
                Text(
                    text = "Categorie visibili e notificabili:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PatternCategory.entries.forEach { cat ->
                        val active = cat !in mutedCategories
                        FilterChip(
                            selected = active,
                            onClick = { onToggleCategory(cat) },
                            label = { Text(cat.labelIt) },
                            modifier = Modifier.testTag("advice_category_chip_${cat.name}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContextualAdviceCard(
    item: ContextualAdviceItem,
    onSeeDataClick: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${item.categoryLabel} • ${item.pattern.periodDays} gg (${item.pattern.eventCount} eventi)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (item.alreadyNotified) {
                    Text(
                        text = "Già segnalato",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = item.headline,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = item.prudentMessage,
                style = MaterialTheme.typography.bodySmall
            )
            if (item.supportingItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    item.supportingItems.forEach { sample ->
                        Text(
                            text = "• $sample",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(
                    onClick = onSeeDataClick,
                    modifier = Modifier.testTag("advice_see_data_btn_${item.signature}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Vedi dati")
                }
            }
        }
    }
}

@Composable
private fun EducationalCardItem(
    card: EducationalCard,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit
) {
    var expanded by rememberSaveable(card.id) { mutableStateOf(false) }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = card.topicTag,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("advice_fav_btn_${card.id}")
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        contentDescription = if (isFavorite) "Rimuovi dai preferiti" else "Salva nei preferiti",
                        tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = card.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = card.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (expanded) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    card.keyPoints.forEach { point ->
                        Text(
                            text = "• $point",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MedicalServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "Quando contattare il medico",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = card.whenToContactDoctor,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.testTag("advice_expand_btn_${card.id}")
                ) {
                    Text(if (expanded) "Mostra meno" else "Leggi scheda completa")
                }
            }
        }
    }
}

@Composable
private fun WhenToContactDoctorCard() {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Filled.MedicalServices,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Quando contattare subito il medico",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = AdviceEngine.WHEN_TO_CONTACT_DOCTOR_GENERAL,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}
