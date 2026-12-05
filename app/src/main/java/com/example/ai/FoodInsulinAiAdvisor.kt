package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.data.BolusCalculator
import com.example.data.GlycemicCurveEstimator
import com.example.data.MealLogEntity
import com.example.data.PredictedGlucosePoint
import com.example.data.TherapySettings
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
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

data class RecognizedFoodItem(
    val name: String,
    val carbsGrams: Int
)

data class MealAnalysisResult(
    val mealTitle: String,
    val recognizedFoods: List<RecognizedFoodItem>,
    val totalCarbsGrams: Int,
    val confidenceLabel: String,
    val suggestedUnits: Double,
    val mealUnits: Double,
    val correctionUnits: Double,
    val glycemicSpeedLabel: String,
    val predictedCurvePoints: List<PredictedGlucosePoint>,
    val usedDefaultBaseline: Boolean,
    val explanationIt: String,
    val warningsIt: List<String>
)

sealed interface MealAnalysisUiState {
    data object Idle : MealAnalysisUiState
    data object Loading : MealAnalysisUiState
    data class Success(val result: MealAnalysisResult) : MealAnalysisUiState
    data class Error(val message: String) : MealAnalysisUiState
}

class FoodInsulinAiAdvisor {

    companion object {
        private const val TAG = "FoodInsulinAiAdvisor"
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

        fun parseMealAnalysisJson(
            rawJson: String,
            baselineMgDl: Int = 110,
            usedDefaultBaseline: Boolean = true
        ): MealAnalysisResult {
            val json = JSONObject(rawJson)
            val foodsArray = json.optJSONArray("recognizedFoods")
            val foods = if (foodsArray != null) {
                (0 until foodsArray.length()).mapNotNull { idx ->
                    val item = foodsArray.optJSONObject(idx) ?: return@mapNotNull null
                    val name = item.optString("name").trim()
                    if (name.isEmpty()) return@mapNotNull null
                    RecognizedFoodItem(
                        name = name,
                        carbsGrams = item.optInt("carbsGrams", 0).coerceAtLeast(0)
                    )
                }
            } else {
                emptyList()
            }

            val warningsArray = json.optJSONArray("warningsIt")
            val warnings = if (warningsArray != null) {
                (0 until warningsArray.length()).mapNotNull { idx ->
                    warningsArray.optString(idx).trim().takeIf { it.isNotEmpty() }
                }
            } else {
                emptyList()
            }

            val parsedTotalCarbs = json.optInt("totalCarbsGrams", -1).let {
                if (it >= 0) it else foods.sumOf { f -> f.carbsGrams }
            }.coerceAtLeast(0)

            val speedLabel = json.optString("glycemicSpeedLabel").trim().ifBlank { "Moderato" }

            val curveArray = json.optJSONArray("predictedCurvePoints")
            val parsedCurve = if (curveArray != null) {
                (0 until curveArray.length()).mapNotNull { idx ->
                    val pt = curveArray.optJSONObject(idx) ?: return@mapNotNull null
                    val min = pt.optInt("minutesAfterMeal", -1)
                    val value = pt.optInt("predictedGlucoseMgDl", -1)
                    if (min in 0..240 && value in 30..500) {
                        PredictedGlucosePoint(minutesAfterMeal = min, predictedGlucoseMgDl = value)
                    } else {
                        null
                    }
                }.sortedBy { it.minutesAfterMeal }
            } else {
                emptyList()
            }

            val finalCurve = if (parsedCurve.size >= 3) {
                parsedCurve
            } else {
                GlycemicCurveEstimator.buildFallbackCurve(
                    carbsGrams = parsedTotalCarbs,
                    baselineMgDl = baselineMgDl,
                    speedLabel = speedLabel
                )
            }

            return MealAnalysisResult(
                mealTitle = json.optString("mealTitle").trim().ifBlank { "Pasto analizzato" },
                recognizedFoods = foods,
                totalCarbsGrams = parsedTotalCarbs,
                confidenceLabel = json.optString("confidenceLabel").trim().ifBlank { "Media" },
                suggestedUnits = json.optDouble("suggestedUnits", 0.0).coerceAtLeast(0.0),
                mealUnits = json.optDouble("mealUnits", 0.0).coerceAtLeast(0.0),
                correctionUnits = json.optDouble("correctionUnits", 0.0).coerceAtLeast(0.0),
                glycemicSpeedLabel = speedLabel,
                predictedCurvePoints = finalCurve,
                usedDefaultBaseline = usedDefaultBaseline,
                explanationIt = json.optString("explanationIt").trim().ifBlank {
                    "Stima calcolata sui carboidrati individuati e sui parametri salvati."
                },
                warningsIt = warnings
            )
        }
    }

    private val mealSchema = Schema.obj(
        properties = mapOf(
            "mealTitle" to Schema.string(
                description = "Nome breve e naturale del pasto in italiano"
            ),
            "recognizedFoods" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Alimento e porzione stimata"),
                        "carbsGrams" to Schema.integer(description = "Carboidrati dell'alimento in grammi")
                    )
                ),
                description = "Lista degli alimenti riconosciuti dalla foto o descrizione"
            ),
            "totalCarbsGrams" to Schema.integer(
                description = "Somma totale dei carboidrati stimati in grammi"
            ),
            "confidenceLabel" to Schema.enumeration(
                values = listOf("Alta", "Media", "Bassa"),
                description = "Grado di affidabilità della stima dei carboidrati"
            ),
            "suggestedUnits" to Schema.double(
                description = "Totale orientativo unità insulina rapida arrotondato allo step della penna"
            ),
            "mealUnits" to Schema.double(
                description = "Quota unità insulina per i carboidrati del pasto"
            ),
            "correctionUnits" to Schema.double(
                description = "Quota unità insulina per correzione glicemica (0 se già in target o bassa)"
            ),
            "explanationIt" to Schema.string(
                description = "Spiegazione sintetica e chiara del conteggio CHO e calcolo dose in italiano"
            ),
            "glycemicSpeedLabel" to Schema.enumeration(
                values = listOf("Rapido", "Moderato", "Lento"),
                description = "Velocità di assorbimento glicemico stimata (Rapido per zuccheri/raffinati, Moderato per pasti misti, Lento per pasti ricchi di grassi/fibre)"
            ),
            "predictedCurvePoints" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "minutesAfterMeal" to Schema.integer(description = "Minuti dal pasto: 0, 30, 60, 90, 120, 150, 180"),
                        "predictedGlucoseMgDl" to Schema.integer(description = "Glicemia stimata in mg/dL senza effetto di nuovo bolo")
                    )
                ),
                description = "7 punti della curva glicemica stimata a 0, 30, 60, 90, 120, 150, 180 minuti in base a indice glicemico, grassi e fibre"
            ),
            "warningsIt" to Schema.array(
                items = Schema.string(),
                description = "Avvertenze utili (pasto ricco di grassi, insulina recente, ipoglicemia, controllo medico)"
            )
        ),
        optionalProperties = listOf("warningsIt", "glycemicSpeedLabel", "predictedCurvePoints")
    )

    private val sharedSystemInstruction by lazy {
        content {
            text(
                """
                Sei GlucoPulse AI, un assistente nutrizionale ed educativo per il conteggio dei carboidrati (CHO) e la stima matematica orientativa del bolo insulinico in italiano.
                Regole fondamentali:
                1. Se ricevi una foto, identifica gli alimenti presenti nel piatto, stima le porzioni visive in modo realistico (es. piatto medio di pasta ~80g crudi = ~58g CHO) e usa l'eventuale descrizione testuale dell'utente per affinare grammature o ingredienti nascosti.
                2. Se ricevi solo una descrizione testuale, scomponi comunque i singoli alimenti e stima i carboidrati totali con precisione.
                3. Calcola la dose orientativa usando SOLO i parametri terapeutici forniti:
                   - Quota pasto = carboidrati_totali (g) / rapporto I:C (g/U).
                   - Quota correzione = (glicemia_attuale - target) / fattore_correzione, solo se glicemia_attuale > target.
                4. Sicurezza ipoglicemia: se glicemia_attuale < 70 mg/dL, imposta correctionUnits = 0.0 e aggiungi un avviso prioritario di trattare prima l'ipoglicemia secondo il proprio protocollo medico.
                5. Insulina attiva (IOB): controlla i log delle ultime 5 ore forniti. Se sono già state iniettate unità di bolo/correzione di recente, avvisa chiaramente del possibile residuo di insulina attiva nelle avvertenze.
                6. Arrotonda suggestedUnits allo step esatto indicato dall'utente (0.5 U oppure 1.0 U) e non restituire mai valori negativi.
                7. Curva glicemica stimata (predictedCurvePoints): genera esattamente 7 punti a 0, 30, 60, 90, 120, 150 e 180 minuti partendo dalla glicemia attuale fornita (o dal target glicemico se la glicemia non è inserita). Simula l'andamento naturale dell'alimento riconosciuto SENZA nuovo bolo: picco più rapido (30-60 min) per zuccheri semplici o pane bianco ('Rapido'), picco intermedio (60-90 min) per pasta/riso bilanciati ('Moderato'), salita più graduale e coda prolungata a 120-180 min per pizza/fritti/pasti ricchi di grassi e fibre ('Lento').
                8. Ricorda sinteticamente che ogni stima visiva o matematica è orientativa e va sempre validata secondo il piano del proprio diabetologo.
                """.trimIndent()
            )
        }
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = mealSchema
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

    suspend fun analyzeMeal(
        context: Context,
        photoBitmap: Bitmap?,
        foodDescription: String,
        currentGlucoseMgDl: Int?,
        extraNote: String,
        recentLogs: List<MealLogEntity>,
        settings: TherapySettings
    ): MealAnalysisResult {
        if (FirebaseApp.getApps(context).isEmpty()) {
            try {
                val initialized = FirebaseApp.initializeApp(context)
                if (initialized == null && FirebaseApp.getApps(context).isEmpty()) {
                    val options = FirebaseOptions.Builder()
                        .setApplicationId("1:462085041611:android:497d8edd20096286a99a4e")
                        .setApiKey("AIzaSyDYPvoQg1H0LlQrif9A6jHozk_EsdWajuQ")
                        .setGcmSenderId("462085041611")
                        .setProjectId("gen-lang-client-0800912831")
                        .setStorageBucket("gen-lang-client-0800912831.firebasestorage.app")
                        .build()
                    FirebaseApp.initializeApp(context, options)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize Firebase", e)
            }
        }
        if (FirebaseApp.getApps(context).isEmpty()) {
            throw IllegalStateException(
                "Firebase non risulta inizializzato in questo build. Verifica la presenza di app/google-services.json."
            )
        }

        val promptText = buildPrompt(
            hasPhoto = photoBitmap != null,
            foodDescription = foodDescription,
            currentGlucoseMgDl = currentGlucoseMgDl,
            extraNote = extraNote,
            recentLogs = recentLogs,
            settings = settings
        )

        val requestContent = content {
            if (photoBitmap != null) {
                image(photoBitmap)
            }
            text(promptText)
        }

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(requestContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Il modello AI ha restituito una risposta vuota.")
        }

        val baselineMgDl = currentGlucoseMgDl ?: settings.targetGlucoseMgDl
        return parseMealAnalysisJson(
            rawJson = jsonString,
            baselineMgDl = baselineMgDl,
            usedDefaultBaseline = currentGlucoseMgDl == null
        )
    }

    private fun buildPrompt(
        hasPhoto: Boolean,
        foodDescription: String,
        currentGlucoseMgDl: Int?,
        extraNote: String,
        recentLogs: List<MealLogEntity>,
        settings: TherapySettings
    ): String {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val glucoseLine = currentGlucoseMgDl?.let {
            "${BolusCalculator.formatGlucose(it, settings.glucoseUnit)} ($it mg/dL)"
        } ?: "Non inserita"

        val logsSummary = if (recentLogs.isEmpty()) {
            "Nessun pasto o insulina registrata nelle ultime 5 ore."
        } else {
            recentLogs.joinToString("\n") { entry ->
                "- ${timeFmt.format(Date(entry.timestampMillis))}: ${entry.title} (${entry.estimatedCarbsGrams}g CHO, ${entry.insulinUnits} U ${entry.category.shortLabel})"
            }
        }

        return """
            Richiesta analisi pasto:
            - Foto allegata: ${if (hasPhoto) "Sì (riconosci alimenti e porzioni dall'immagine)" else "No (usa solo la descrizione)"}
            - Descrizione utente: ${foodDescription.ifBlank { "Vedi immagine allegata" }}
            - Glicemia attuale: $glucoseLine
            - Nota aggiuntiva: ${extraNote.ifBlank { "Nessuna" }}
            - Parametri terapeutici salvati:
              • Rapporto insulina/carboidrati (I:C): 1 U ogni ${settings.carbRatioGramsPerUnit} g CHO
              • Fattore di sensibilità/correzione (ISF): 1 U abbassa di ${settings.correctionFactorMgDlPerUnit} mg/dL
              • Target glicemia: ${settings.targetGlucoseMgDl} mg/dL
              • Step arrotondamento penna: ${settings.roundingStep.labelIt}
            - Diario ultime 5 ore:
            $logsSummary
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
