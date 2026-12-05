package com.example.ai

import android.util.Log
import com.example.data.GlucoseFormatter
import com.example.data.GlucoseReadingEntity
import com.example.data.InsulinNoteEntity
import com.example.data.UserSettings
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class InsulinAdviceResult(
    val suggestedUnits: Double,
    val mealUnits: Double,
    val correctionUnits: Double,
    val explanationIt: String,
    val warningsIt: List<String>
)

sealed interface InsulinAiState {
    data object Idle : InsulinAiState
    data object Loading : InsulinAiState
    data class Success(val advice: InsulinAdviceResult) : InsulinAiState
    data class Error(val message: String) : InsulinAiState
}

class InsulinAiAdvisor {

    companion object {
        private const val TAG = "InsulinAiAdvisor"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )
    }

    private val adviceSchema = Schema.obj(
        properties = mapOf(
            "suggestedUnits" to Schema.double(
                description = "Stima complessiva arrotondata ai 0.5 U (es. 0.0, 2.5, 5.0)"
            ),
            "mealUnits" to Schema.double(
                description = "Quota unità stimata per i carboidrati del pasto"
            ),
            "correctionUnits" to Schema.double(
                description = "Quota unità stimata per correzione glicemica (0 se già in target o bassa)"
            ),
            "explanationIt" to Schema.string(
                description = "Spiegazione chiara e sintetica del calcolo passo per passo in italiano"
            ),
            "warningsIt" to Schema.array(
                items = Schema.string(),
                description = "Avvertenze di sicurezza pertinenti (es. insulina attiva recente, freccia discesa, verifica medica)"
            )
        ),
        optionalProperties = listOf("warningsIt")
    )

    private val sharedSystemInstruction by lazy {
        content {
            text(
                """
                Sei un assistente educativo per il calcolo matematico orientativo del bolo insulinico in italiano.
                Regole fondamentali:
                1. Applica la formula standard usando SOLO i parametri forniti dall'utente:
                   - Quota pasto = carboidrati (g) / rapporto I:C (g/U). Se l'utente descrive un pasto invece di dare i grammi, stima i carboidrati in modo prudente e indicalo nella spiegazione.
                   - Quota correzione = (glicemia_attuale - target) / fattore_correzione, solo se glicemia_attuale > target.
                2. Sicurezza ipoglicemia: se la glicemia attuale è < 70 mg/dL, oppure scende rapidamente (↓ o ↘) vicino a 80 mg/dL, non aggiungere correzione e suggerisci prudenza (0 U di correzione o trattare prima l'ipoglicemia).
                3. Controlla sempre le note recenti di insulina (ultime 6 ore): se risulta insulina rapida recente, segnala chiaramente il rischio di sovrapposizione (insulina attiva / IOB) nelle avvertenze.
                4. Arrotonda suggestedUnits a step di 0.5 U e non suggerire valori negativi.
                5. Ricorda sempre che si tratta di una stima orientativa matematica da confermare secondo il piano del diabetologo.
                """.trimIndent()
            )
        }
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = adviceSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction
        )
    }

    suspend fun estimateInsulin(
        latestReading: GlucoseReadingEntity?,
        recentNotes: List<InsulinNoteEntity>,
        mealOrCarbsInput: String,
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        extraContextNote: String,
        settings: UserSettings
    ): InsulinAdviceResult {
        val promptText = buildPrompt(
            latestReading = latestReading,
            recentNotes = recentNotes,
            mealOrCarbsInput = mealOrCarbsInput,
            carbRatioGramsPerUnit = carbRatioGramsPerUnit,
            correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit,
            targetGlucoseMgDl = targetGlucoseMgDl,
            extraContextNote = extraContextNote,
            settings = settings
        )

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptText).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("L'assistente AI ha restituito una risposta vuota.")
        }

        val json = JSONObject(jsonString)
        val warningsArray = json.optJSONArray("warningsIt")
        val warnings = if (warningsArray != null) {
            (0 until warningsArray.length()).mapNotNull { idx ->
                warningsArray.optString(idx)?.takeIf { it.isNotBlank() }
            }
        } else {
            emptyList()
        }

        return InsulinAdviceResult(
            suggestedUnits = json.optDouble("suggestedUnits", 0.0).coerceAtLeast(0.0),
            mealUnits = json.optDouble("mealUnits", 0.0).coerceAtLeast(0.0),
            correctionUnits = json.optDouble("correctionUnits", 0.0).coerceAtLeast(0.0),
            explanationIt = json.optString("explanationIt").ifBlank {
                "Calcolo completato in base ai parametri inseriti."
            },
            warningsIt = warnings
        )
    }

    private fun buildPrompt(
        latestReading: GlucoseReadingEntity?,
        recentNotes: List<InsulinNoteEntity>,
        mealOrCarbsInput: String,
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        extraContextNote: String,
        settings: UserSettings
    ): String {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val glucoseSummary = if (latestReading != null) {
            "${latestReading.valueMgDl} mg/dL (${GlucoseFormatter.formatElapsedTime(latestReading.timestampMillis)}), tendenza: ${latestReading.trendArrow.symbol} ${latestReading.trendArrow.labelIt}"
        } else {
            "Non disponibile (nessuna lettura recente dal sensore)"
        }

        val notesSummary = if (recentNotes.isEmpty()) {
            "Nessuna nota o dose nelle ultime 6 ore."
        } else {
            recentNotes.joinToString("\n") { note ->
                val timeStr = timeFmt.format(Date(note.timestampMillis))
                val unitsStr = if (note.units > 0) "${note.units} U ${note.insulinType.shortLabel}" else note.insulinType.shortLabel
                val carbsStr = note.carbsGrams?.let { ", ${it}g CHO" } ?: ""
                val textStr = if (note.note.isNotBlank()) " — ${note.note}" else ""
                "- $timeStr: $unitsStr$carbsStr$textStr"
            }
        }

        return """
            Dati attuali del paziente:
            - Glicemia attuale: $glucoseSummary
            - Unità visualizzate dall'utente: ${settings.unit.unitLabel}
            - Parametri terapeutici inseriti dall'utente:
              • Rapporto insulina/carboidrati (I:C): 1 U ogni $carbRatioGramsPerUnit g
              • Fattore di sensibilità/correzione (ISF): 1 U abbassa di $correctionFactorMgDlPerUnit mg/dL
              • Target glicemia: $targetGlucoseMgDl mg/dL
            - Pasto o carboidrati previsti: ${mealOrCarbsInput.ifBlank { "Nessun pasto (solo correzione)" }}
            - Nota aggiuntiva dell'utente: ${extraContextNote.ifBlank { "Nessuna" }}
            - Dosi e note nelle ultime 6 ore:
            $notesSummary
            
            Calcola la stima orientativa in unità di insulina rapida (multipli di 0.5 U) e fornisci spiegazione e avvertenze.
        """.trimIndent()
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }
}
