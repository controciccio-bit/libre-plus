package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.example.BuildConfig
import com.example.data.BolusCalculator
import com.example.data.CarbRatioSchedule
import com.example.data.CarbUncertaintyRange
import com.example.data.GlycemicCurveEstimator
import com.example.data.MealLogEntity
import com.example.data.MiniJson
import com.example.data.MiniJson.optArray
import com.example.data.MiniJson.optDouble
import com.example.data.MiniJson.optInt
import com.example.data.MiniJson.optString
import com.example.data.PredictedGlucosePoint
import com.example.data.TherapySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
    val warningsIt: List<String>,
    val carbsUncertainty: CarbUncertaintyRange = BolusCalculator.computeCarbUncertaintyRange(
        totalCarbsGrams = totalCarbsGrams,
        confidenceLabel = confidenceLabel
    )
)

sealed interface MealAnalysisUiState {
    data object Idle : MealAnalysisUiState
    data object Loading : MealAnalysisUiState
    data class Success(val result: MealAnalysisResult) : MealAnalysisUiState
    data class Error(val message: String) : MealAnalysisUiState
}

enum class AiConnectionSource {
    BUILD_PROXY
}

data class AiConnectionConfig(
    val source: AiConnectionSource,
    val proxyUrl: String = "",
    val proxyToken: String = ""
)

private class ProxyHttpException(
    val httpCode: Int,
    override val message: String
) : Exception(message)

/**
 * Proxy-only AI advisor: no API keys are embedded or used in the Android client.
 * All requests go exclusively through the configured HTTPS backend proxy (BuildConfig.GEMINI_PROXY_URL).
 * Verified real Gemini models invoked directly server-side in `proxy/server.mjs` (no alias translation):
 * - Primary: `gemini-4-hydrogen`
 * - Fallback: `gemini-3.5-flash-lite`
 */
class FoodInsulinAiAdvisor {

    companion object {
        const val PRIMARY_PROXY_MODEL = "gemini-4-hydrogen"
        const val FALLBACK_PROXY_MODEL = "gemini-3.5-flash-lite"
        const val UNAVAILABLE_AI_MESSAGE =
            "Analisi AI non disponibile, riprova o inserisci i carboidrati manualmente"

        private const val PLACEHOLDER_PROXY_URL = "GEMINI_PROXY_URL_DEFAULT_VALUE"
        private const val PLACEHOLDER_PROXY_TOKEN = "GEMINI_PROXY_TOKEN_DEFAULT_VALUE"
        private const val PROXY_TIMEOUT_MS = 75_000L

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

        fun resolveConnectionConfig(): AiConnectionConfig {
            val buildProxy = runCatching {
                normalizeProxyUrl(BuildConfig.GEMINI_PROXY_URL)
            }.getOrDefault("")
            val buildToken = runCatching {
                normalizeSecretValue(BuildConfig.GEMINI_PROXY_TOKEN, PLACEHOLDER_PROXY_TOKEN)
            }.getOrDefault("")
            return AiConnectionConfig(
                source = AiConnectionSource.BUILD_PROXY,
                proxyUrl = buildProxy,
                proxyToken = buildToken
            )
        }

        fun parseMealAnalysisJson(
            rawJson: String,
            baselineMgDl: Int = 110,
            usedDefaultBaseline: Boolean = true,
            currentGlucoseMgDl: Int? = null,
            effectiveTargetMgDl: Int = baselineMgDl
        ): MealAnalysisResult {
            val json = try {
                MiniJson.parseObject(rawJson)
            } catch (e: Exception) {
                throw IllegalStateException(UNAVAILABLE_AI_MESSAGE, e)
            }
            val parsedTitle = json.optString("mealTitle").trim()
            val foodsArray = json.optArray("recognizedFoods")
            val foods = if (foodsArray != null) {
                foodsArray.mapNotNull { entry ->
                    @Suppress("UNCHECKED_CAST")
                    val item = entry as? Map<String, Any?> ?: return@mapNotNull null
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

            val warningsArray = json.optArray("warningsIt")
            val parsedWarnings = if (warningsArray != null) {
                warningsArray.mapNotNull { entry ->
                    (entry as? String)?.trim()?.takeIf { it.isNotEmpty() }
                }.toMutableList()
            } else {
                mutableListOf()
            }

            val rawTotalCarbs = json.optInt("totalCarbsGrams", -1)
            val parsedTotalCarbs = when {
                rawTotalCarbs >= 0 -> rawTotalCarbs
                foods.isNotEmpty() -> foods.sumOf { f -> f.carbsGrams }
                else -> throw IllegalStateException(UNAVAILABLE_AI_MESSAGE)
            }.coerceAtLeast(0)

            // Reject incomplete AI responses so we never calculate a dose from invalid output
            if (parsedTitle.isBlank()) {
                throw IllegalStateException(UNAVAILABLE_AI_MESSAGE)
            }

            val confidenceLabel = json.optString("confidenceLabel").trim().ifBlank { "Media" }
            val speedLabel = json.optString("glycemicSpeedLabel").trim().ifBlank { "Moderato" }

            val curveArray = json.optArray("predictedCurvePoints")
            val parsedCurve = if (curveArray != null) {
                curveArray.mapNotNull { entry ->
                    @Suppress("UNCHECKED_CAST")
                    val pt = entry as? Map<String, Any?> ?: return@mapNotNull null
                    val min = pt.optInt("minutesAfterMeal", -1)
                    val value = pt.optInt("predictedGlucoseMgDl", -1)
                    if (min in 0..240 && value in 30..500) {
                        PredictedGlucosePoint(minutesAfterMeal = min, predictedGlucoseMgDl = value)
                    } else null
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

            val rawMealUnits = json.optDouble("mealUnits", Double.NaN)
            var rawCorrectionUnits = json.optDouble("correctionUnits", 0.0)
            var rawSuggestedUnits = json.optDouble("suggestedUnits", Double.NaN)
            if (!rawMealUnits.isFinite() || rawMealUnits < 0.0 ||
                !rawSuggestedUnits.isFinite() || rawSuggestedUnits < 0.0 ||
                !rawCorrectionUnits.isFinite() || rawCorrectionUnits < 0.0
            ) {
                throw IllegalStateException(UNAVAILABLE_AI_MESSAGE)
            }

            // Safety invariant: strictly NEVER include correction insulin when glucose is at/below target
            if (currentGlucoseMgDl != null && currentGlucoseMgDl <= effectiveTargetMgDl) {
                if (rawCorrectionUnits > 0.0) {
                    rawSuggestedUnits = (rawSuggestedUnits - rawCorrectionUnits).coerceAtLeast(0.0)
                    rawCorrectionUnits = 0.0
                }
            }
            if (currentGlucoseMgDl != null && currentGlucoseMgDl < BolusCalculator.HYPOGLYCEMIA_THRESHOLD_MG_DL) {
                val hypoMsg = "ATTENZIONE IPOGLICEMIA (${currentGlucoseMgDl} mg/dL): tratta prima la glicemia bassa secondo il tuo protocollo medico. Nessuna correzione aggiunta."
                if (parsedWarnings.none { "ipoglicemia" in it.lowercase(Locale.ROOT) }) {
                    parsedWarnings.add(0, hypoMsg)
                }
            } else if (currentGlucoseMgDl != null && currentGlucoseMgDl < effectiveTargetMgDl) {
                val belowMsg = "Glicemia attuale ($currentGlucoseMgDl mg/dL) sotto il target ($effectiveTargetMgDl mg/dL): quota di correzione azzerata."
                if (parsedWarnings.none { "sotto" in it.lowercase(Locale.ROOT) && "target" in it.lowercase(Locale.ROOT) }) {
                    parsedWarnings.add(0, belowMsg)
                }
            }

            val uncertainty = BolusCalculator.computeCarbUncertaintyRange(
                totalCarbsGrams = parsedTotalCarbs,
                confidenceLabel = confidenceLabel
            )

            return MealAnalysisResult(
                mealTitle = parsedTitle,
                recognizedFoods = foods,
                totalCarbsGrams = parsedTotalCarbs,
                confidenceLabel = confidenceLabel,
                suggestedUnits = rawSuggestedUnits,
                mealUnits = rawMealUnits,
                correctionUnits = rawCorrectionUnits,
                glycemicSpeedLabel = speedLabel,
                predictedCurvePoints = finalCurve,
                usedDefaultBaseline = usedDefaultBaseline,
                explanationIt = json.optString("explanationIt").trim().ifBlank {
                    "Stima calcolata sui carboidrati individuati e sui parametri salvati."
                },
                warningsIt = parsedWarnings,
                carbsUncertainty = uncertainty
            )
        }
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
        if (connection.proxyUrl.isBlank()) {
            throw IllegalStateException(
                "URL del proxy AI non configurato. Le chiamate AI richiedono il proxy sicuro server-side."
            )
        }

        val jsonString = analyzeViaProxy(
            proxyUrl = connection.proxyUrl,
            proxyToken = connection.proxyToken,
            photoBitmap = photoBitmap,
            promptText = promptText
        )

        if (jsonString.isBlank()) {
            throw IllegalStateException("Il proxy AI ha restituito una risposta vuota.")
        }

        val effectiveTarget = settings.resolveTargetGlucoseForTimestamp(nowMillis)
        val baselineMgDl = currentGlucoseMgDl ?: effectiveTarget
        return parseMealAnalysisJson(
            rawJson = jsonString,
            baselineMgDl = baselineMgDl,
            usedDefaultBaseline = currentGlucoseMgDl == null,
            currentGlucoseMgDl = currentGlucoseMgDl,
            effectiveTargetMgDl = effectiveTarget
        )
    }

    suspend fun warmUpProxyIfNeeded() {
        val connection = resolveConnectionConfig()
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
                // Best-effort cold-start wake-up ping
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
                        throw ProxyHttpException(code, cleanErr)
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
            "Nessun pasto o insulina registrata nelle ultime ${settings.insulinDurationHours} ore."
        } else {
            recentLogs.joinToString("\n") { entry ->
                val extTag = if (entry.isExtendedBolus && entry.extendedUnits > 0.0) {
                    " [prolungato ${entry.effectiveImmediateUnits()}U + ${entry.effectiveExtendedUnits()}U / ${entry.extendedDurationHours}h - ${entry.secondPartStatus.labelIt}]"
                } else ""
                "- ${timeFmt.format(Date(entry.timestampMillis))}: ${entry.title} (${entry.estimatedCarbsGrams}g CHO, ${entry.insulinUnits} U ${entry.category.shortLabel}$extTag)"
            }
        }

        return """
            Richiesta analisi pasto:
            - Ora attuale del pasto: $currentTimeStr
            - Modalità somministrazione: ${settings.activeDeliveryMode.labelIt}
            - Foto allegata: ${if (hasPhoto) "Sì (riconosci alimenti e porzioni dall'immagine)" else "No (usa solo la descrizione)"}
            - Descrizione utente: ${foodDescription.ifBlank { "Vedi immagine allegata" }}
            - Glicemia attuale: $glucoseLine
            - Nota aggiuntiva: ${extraNote.ifBlank { "Nessuna" }}
            - Parametri terapeutici attivi$slotNote:
              • Rapporto insulina/carboidrati (I:C): 1 U ogni $effectiveCarbRatio g CHO
              • Fattore di sensibilità/correzione (ISF): 1 U abbassa di $effectiveIsf mg/dL
              • Target glicemia: $effectiveTarget mg/dL
              • Step arrotondamento: ${settings.roundingStep.labelIt}$schedulesLine
            - Regola di sicurezza: se glicemia attuale <= $effectiveTarget mg/dL, correctionUnits DEVE essere 0.0.
            - Diario ultime ${settings.insulinDurationHours} ore:
            $logsSummary
        """.trimIndent()
    }
}
