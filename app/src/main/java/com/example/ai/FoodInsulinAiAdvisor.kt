package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.data.BolusCalculator
import com.example.data.CarbRatioSchedule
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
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

enum class AiConnectionSource {
    BUILD_PROXY,
    BUILD_API_KEY,
    FIREBASE_AI_LOGIC
}

data class AiConnectionConfig(
    val source: AiConnectionSource,
    val proxyUrl: String = "",
    val proxyToken: String = "",
    val apiKey: String = ""
)

private class DirectApiHttpException(
    val httpCode: Int,
    override val message: String
) : Exception(message)

class FoodInsulinAiAdvisor {

    companion object {
        private const val TAG = "FoodInsulinAiAdvisor"
        private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val PLACEHOLDER_API_KEY = "GEMINI_API_KEY_DEFAULT_VALUE"
        private const val PLACEHOLDER_PROXY_URL = "GEMINI_PROXY_URL_DEFAULT_VALUE"
        private const val PLACEHOLDER_PROXY_TOKEN = "GEMINI_PROXY_TOKEN_DEFAULT_VALUE"
        private const val PROXY_TIMEOUT_MS = 75_000L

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

        fun normalizeProxyUrl(rawUrl: String): String {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty() || trimmed == PLACEHOLDER_PROXY_URL) {
                return ""
            }
            return trimmed
                .removeSuffix("/")
                .removeSuffix("/analyze-meal")
                .removeSuffix("/")
        }

        private fun normalizeSecretValue(raw: String, placeholder: String): String {
            val trimmed = raw.trim()
            return if (trimmed.isEmpty() || trimmed == placeholder) "" else trimmed
        }

        fun hasBuildConfigProxyUrl(): Boolean {
            val url = runCatching { normalizeProxyUrl(BuildConfig.GEMINI_PROXY_URL) }.getOrDefault("")
            return url.isNotEmpty()
        }

        fun resolveEffectiveApiKey(customKey: String): String {
            val trimmedCustom = normalizeSecretValue(customKey, PLACEHOLDER_API_KEY)
            if (trimmedCustom.isNotEmpty()) {
                return trimmedCustom
            }
            val buildKey = runCatching {
                normalizeSecretValue(BuildConfig.GEMINI_API_KEY, PLACEHOLDER_API_KEY)
            }.getOrDefault("")
            return buildKey
        }

        fun hasBuildConfigApiKey(): Boolean {
            val buildKey = runCatching {
                normalizeSecretValue(BuildConfig.GEMINI_API_KEY, PLACEHOLDER_API_KEY)
            }.getOrDefault("")
            return buildKey.isNotEmpty()
        }

        fun resolveConnectionConfig(): AiConnectionConfig {
            val buildProxy = runCatching { normalizeProxyUrl(BuildConfig.GEMINI_PROXY_URL) }.getOrDefault("")
            if (buildProxy.isNotEmpty()) {
                val buildToken = runCatching {
                    normalizeSecretValue(BuildConfig.GEMINI_PROXY_TOKEN, PLACEHOLDER_PROXY_TOKEN)
                }.getOrDefault("")
                return AiConnectionConfig(
                    source = AiConnectionSource.BUILD_PROXY,
                    proxyUrl = buildProxy,
                    proxyToken = buildToken
                )
            }

            val buildKey = runCatching {
                normalizeSecretValue(BuildConfig.GEMINI_API_KEY, PLACEHOLDER_API_KEY)
            }.getOrDefault("")
            if (buildKey.isNotEmpty()) {
                return AiConnectionConfig(
                    source = AiConnectionSource.BUILD_API_KEY,
                    apiKey = buildKey
                )
            }

            return AiConnectionConfig(source = AiConnectionSource.FIREBASE_AI_LOGIC)
        }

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

    private val systemPromptText = """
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
        content { text(systemPromptText) }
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
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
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
        val nowMillis = System.currentTimeMillis()
        val promptText = buildPrompt(
            hasPhoto = photoBitmap != null,
            foodDescription = foodDescription,
            currentGlucoseMgDl = currentGlucoseMgDl,
            extraNote = extraNote,
            recentLogs = recentLogs,
            settings = settings,
            nowMillis = nowMillis
        )

        val connection = resolveConnectionConfig()
        val jsonString = when (connection.source) {
            AiConnectionSource.BUILD_PROXY -> {
                analyzeViaProxy(
                    proxyUrl = connection.proxyUrl,
                    proxyToken = connection.proxyToken,
                    photoBitmap = photoBitmap,
                    promptText = promptText
                )
            }
            AiConnectionSource.BUILD_API_KEY -> {
                analyzeViaDirectGeminiApi(
                    apiKey = connection.apiKey,
                    photoBitmap = photoBitmap,
                    promptText = promptText
                )
            }
            AiConnectionSource.FIREBASE_AI_LOGIC -> {
                analyzeViaFirebaseAiLogic(
                    context = context,
                    photoBitmap = photoBitmap,
                    promptText = promptText
                )
            }
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Il modello AI ha restituito una risposta vuota.")
        }

        val baselineMgDl = currentGlucoseMgDl ?: settings.resolveTargetGlucoseForTimestamp(nowMillis)
        return parseMealAnalysisJson(
            rawJson = jsonString,
            baselineMgDl = baselineMgDl,
            usedDefaultBaseline = currentGlucoseMgDl == null
        )
    }

    suspend fun warmUpProxyIfNeeded() {
        val connection = resolveConnectionConfig()
        if (connection.source != AiConnectionSource.BUILD_PROXY) {
            return
        }
        val lower = connection.proxyUrl.lowercase(Locale.ROOT)
        if (!lower.startsWith("https://")) return

        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("${connection.proxyUrl}/health").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 20_000
                    readTimeout = 20_000
                }
                conn.responseCode
            } catch (_: Exception) {
                // Best-effort cold-start wake-up ping; ignore errors here
            } finally {
                conn?.disconnect()
            }
        }
    }

    private suspend fun analyzeViaProxy(
        proxyUrl: String,
        proxyToken: String,
        photoBitmap: Bitmap?,
        promptText: String
    ): String {
        val lower = proxyUrl.lowercase(Locale.ROOT)
        val isLocalDevHost = lower.startsWith("http://localhost") ||
            lower.startsWith("http://127.0.0.1") ||
            lower.startsWith("http://10.0.2.2")
        if (!lower.startsWith("https://") && !isLocalDevHost) {
            throw IllegalArgumentException(
                "L'URL del proxy deve iniziare con https:// (es. https://libre-plus.onrender.com)."
            )
        }

        val base64Photo = photoBitmap?.let { bmp ->
            withContext(Dispatchers.Default) {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }

        return withTimeout(PROXY_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                val endpoint = URL("$proxyUrl/analyze-meal")
                val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 25_000
                    readTimeout = PROXY_TIMEOUT_MS.toInt()
                    doInput = true
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    if (proxyToken.isNotEmpty()) {
                        setRequestProperty("X-GlucoPulse-Token", proxyToken)
                    }
                }

                try {
                    val payload = JSONObject()
                        .put("promptText", promptText)
                        .apply {
                            if (!base64Photo.isNullOrEmpty()) {
                                put("photoBase64", base64Photo)
                                put("mimeType", "image/jpeg")
                            }
                        }
                        .toString()

                    conn.outputStream.use { os ->
                        os.write(payload.toByteArray(Charsets.UTF_8))
                    }

                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

                    if (code !in 200..299) {
                        val serverErr = runCatching {
                            JSONObject(body).optString("error").trim()
                        }.getOrDefault("")
                        val cleanErr = when (code) {
                            401, 403 -> "Autorizzazione al servizio AI non riuscita (HTTP $code)."
                            429 -> serverErr.ifBlank { "Troppe richieste al momento. Riprova tra un minuto." }
                            else -> serverErr.ifBlank { "Servizio AI temporaneamente non disponibile (HTTP $code)." }
                        }
                        throw DirectApiHttpException(code, cleanErr)
                    }

                    val rawJson = runCatching {
                        JSONObject(body).optString("rawJson")
                    }.getOrDefault("")
                    if (rawJson.isBlank()) {
                        throw IllegalStateException("Il proxy ha restituito una risposta vuota.")
                    }
                    rawJson
                } catch (e: IOException) {
                    if (e is SocketTimeoutException) throw e
                    throw IOException(
                        "Impossibile contattare il server proxy: ${e.localizedMessage ?: "connessione assente"}",
                        e
                    )
                } finally {
                    conn.disconnect()
                }
            }
        }
    }

    private suspend fun analyzeViaDirectGeminiApi(
        apiKey: String,
        photoBitmap: Bitmap?,
        promptText: String
    ): String {
        val base64Photo = photoBitmap?.let { bmp ->
            withContext(Dispatchers.Default) {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            }
        }

        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) {
                executeDirectRestRequest(
                    apiKey = apiKey,
                    modelName = PRIMARY_MODEL_NAME,
                    thinkingLevel = "LOW",
                    timeoutMs = PRIMARY_TIMEOUT_MS.toInt(),
                    base64Photo = base64Photo,
                    promptText = promptText
                )
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Direct Gemini primary timed out; falling back", e)
        } catch (e: SocketTimeoutException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Direct Gemini primary socket timeout; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DirectApiHttpException) {
            if (e.httpCode !in setOf(429, 503, 504)) {
                throw e
            }
            Log.w(TAG, "Direct Gemini primary transient HTTP ${e.httpCode}; falling back", e)
        }

        return withTimeout(FALLBACK_TIMEOUT_MS) {
            executeDirectRestRequest(
                apiKey = apiKey,
                modelName = FALLBACK_MODEL_NAME,
                thinkingLevel = "MINIMAL",
                timeoutMs = FALLBACK_TIMEOUT_MS.toInt(),
                base64Photo = base64Photo,
                promptText = promptText
            )
        }
    }

    private suspend fun executeDirectRestRequest(
        apiKey: String,
        modelName: String,
        thinkingLevel: String,
        timeoutMs: Int,
        base64Photo: String?,
        promptText: String
    ): String = withContext(Dispatchers.IO) {
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent")
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = timeoutMs
            doInput = true
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", apiKey)
        }

        try {
            val payload = buildDirectRestRequestJson(
                thinkingLevel = thinkingLevel,
                base64Photo = base64Photo,
                promptText = promptText
            )
            conn.outputStream.use { os ->
                os.write(payload.toByteArray(Charsets.UTF_8))
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val apiErrorMessage = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                }.getOrDefault("")
                val cleanErr = when (code) {
                    400 -> if ("api key" in apiErrorMessage.lowercase() || "key" in apiErrorMessage.lowercase()) {
                        "Configurazione del servizio AI non valida."
                    } else {
                        apiErrorMessage.ifBlank { "Richiesta non valida (HTTP 400)." }
                    }
                    401, 403 -> "Accesso al servizio AI non autorizzato (HTTP $code)."
                    429 -> "Quota AI esaurita temporaneamente (HTTP 429). Riprova tra poco."
                    else -> apiErrorMessage.ifBlank { "Errore servizio AI (HTTP $code)." }
                }
                throw DirectApiHttpException(code, cleanErr)
            }

            extractTextFromDirectRestResponse(body)
        } catch (e: IOException) {
            if (e is SocketTimeoutException) throw e
            throw IOException("Errore di rete verso Gemini API: ${e.localizedMessage ?: "connessione assente"}", e)
        } finally {
            conn.disconnect()
        }
    }

    private fun buildDirectRestRequestJson(
        thinkingLevel: String,
        base64Photo: String?,
        promptText: String
    ): String {
        val parts = JSONArray()
        if (!base64Photo.isNullOrEmpty()) {
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", base64Photo)
                )
            )
        }
        parts.put(JSONObject().put("text", promptText))

        val contents = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put("parts", parts)
        )

        val systemInstruction = JSONObject().put(
            "parts",
            JSONArray().put(JSONObject().put("text", systemPromptText))
        )

        val generationConfig = JSONObject()
            .put("responseMimeType", "application/json")
            .put("responseSchema", buildRestMealResponseSchema())
            .put("maxOutputTokens", 4096)
            .put(
                "thinkingConfig",
                JSONObject().put("thinkingLevel", thinkingLevel)
            )

        return JSONObject()
            .put("systemInstruction", systemInstruction)
            .put("contents", contents)
            .put("generationConfig", generationConfig)
            .toString()
    }

    private fun buildRestMealResponseSchema(): JSONObject {
        val foodItemProps = JSONObject()
            .put("name", JSONObject().put("type", "STRING").put("description", "Alimento e porzione stimata"))
            .put("carbsGrams", JSONObject().put("type", "INTEGER").put("description", "Carboidrati dell'alimento in grammi"))

        val foodItemSchema = JSONObject()
            .put("type", "OBJECT")
            .put("properties", foodItemProps)
            .put("required", JSONArray().put("name").put("carbsGrams"))

        val curvePointProps = JSONObject()
            .put("minutesAfterMeal", JSONObject().put("type", "INTEGER").put("description", "Minuti dal pasto: 0, 30, 60, 90, 120, 150, 180"))
            .put("predictedGlucoseMgDl", JSONObject().put("type", "INTEGER").put("description", "Glicemia stimata in mg/dL senza effetto di nuovo bolo"))

        val curvePointSchema = JSONObject()
            .put("type", "OBJECT")
            .put("properties", curvePointProps)
            .put("required", JSONArray().put("minutesAfterMeal").put("predictedGlucoseMgDl"))

        val rootProps = JSONObject()
            .put("mealTitle", JSONObject().put("type", "STRING"))
            .put(
                "recognizedFoods",
                JSONObject().put("type", "ARRAY").put("items", foodItemSchema)
            )
            .put("totalCarbsGrams", JSONObject().put("type", "INTEGER"))
            .put(
                "confidenceLabel",
                JSONObject()
                    .put("type", "STRING")
                    .put("enum", JSONArray().put("Alta").put("Media").put("Bassa"))
            )
            .put("suggestedUnits", JSONObject().put("type", "NUMBER"))
            .put("mealUnits", JSONObject().put("type", "NUMBER"))
            .put("correctionUnits", JSONObject().put("type", "NUMBER"))
            .put("explanationIt", JSONObject().put("type", "STRING"))
            .put(
                "glycemicSpeedLabel",
                JSONObject()
                    .put("type", "STRING")
                    .put("enum", JSONArray().put("Rapido").put("Moderato").put("Lento"))
            )
            .put(
                "predictedCurvePoints",
                JSONObject().put("type", "ARRAY").put("items", curvePointSchema)
            )
            .put(
                "warningsIt",
                JSONObject()
                    .put("type", "ARRAY")
                    .put("items", JSONObject().put("type", "STRING"))
            )

        val required = JSONArray()
            .put("mealTitle")
            .put("recognizedFoods")
            .put("totalCarbsGrams")
            .put("confidenceLabel")
            .put("suggestedUnits")
            .put("mealUnits")
            .put("correctionUnits")
            .put("explanationIt")

        return JSONObject()
            .put("type", "OBJECT")
            .put("properties", rootProps)
            .put("required", required)
    }

    private fun extractTextFromDirectRestResponse(body: String): String {
        val root = JSONObject(body)
        val candidates = root.optJSONArray("candidates") ?: return ""
        if (candidates.length() == 0) return ""
        val content = candidates.optJSONObject(0)?.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) sb.append(text)
        }
        return sb.toString()
    }

    private suspend fun analyzeViaFirebaseAiLogic(
        context: Context,
        photoBitmap: Bitmap?,
        promptText: String
    ): String {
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
                "Servizio di analisi AI momentaneamente non disponibile."
            )
        }

        val requestContent = content {
            if (photoBitmap != null) {
                image(photoBitmap)
            }
            text(promptText)
        }

        return runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(requestContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }
    }

    private fun buildPrompt(
        hasPhoto: Boolean,
        foodDescription: String,
        currentGlucoseMgDl: Int?,
        extraNote: String,
        recentLogs: List<MealLogEntity>,
        settings: TherapySettings,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        val currentTimeStr = timeFmt.format(Date(nowMillis))
        val activeSlot: CarbRatioSchedule? = settings.resolveActiveScheduleForTimestamp(nowMillis)
        val effectiveCarbRatio = settings.resolveCarbRatioForTimestamp(nowMillis)
        val effectiveIsf = settings.resolveCorrectionFactorForTimestamp(nowMillis)
        val effectiveTarget = settings.resolveTargetGlucoseForTimestamp(nowMillis)
        val slotNote = activeSlot?.let {
            " (Fascia \"${it.label}\": ${it.formatTimeRange()})"
        } ?: " (Predefinito)"

        val schedulesLine = if (settings.carbRatioSchedules.isNotEmpty()) {
            val summary = settings.carbRatioSchedules.joinToString("; ") { slot ->
                val slotIsf = slot.correctionFactorMgDlPerUnit ?: settings.correctionFactorMgDlPerUnit
                val slotTarget = slot.targetGlucoseMgDl ?: settings.targetGlucoseMgDl
                "${slot.label} ${slot.formatTimeRange()}: I:C 1:${slot.carbRatioGramsPerUnit}g, ISF $slotIsf, Target $slotTarget"
            }
            "\n              • Fasce orarie configurate: $summary (base I:C ${settings.carbRatioGramsPerUnit}g, ISF ${settings.correctionFactorMgDlPerUnit}, Target ${settings.targetGlucoseMgDl})"
        } else {
            ""
        }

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
            - Ora attuale del pasto: $currentTimeStr
            - Foto allegata: ${if (hasPhoto) "Sì (riconosci alimenti e porzioni dall'immagine)" else "No (usa solo la descrizione)"}
            - Descrizione utente: ${foodDescription.ifBlank { "Vedi immagine allegata" }}
            - Glicemia attuale: $glucoseLine
            - Nota aggiuntiva: ${extraNote.ifBlank { "Nessuna" }}
            - Parametri terapeutici attivi$slotNote:
              • Rapporto insulina/carboidrati (I:C): 1 U ogni $effectiveCarbRatio g CHO
              • Fattore di sensibilità/correzione (ISF): 1 U abbassa di $effectiveIsf mg/dL
              • Target glicemia: $effectiveTarget mg/dL
              • Step arrotondamento penna: ${settings.roundingStep.labelIt}$schedulesLine
            - Diario ultime ${settings.insulinDurationHours} ore:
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
