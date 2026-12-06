package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.GlucoPulseApplication
import com.example.ai.FoodInsulinAiAdvisor
import com.example.ai.ImageBitmapHelper
import com.example.ai.MealAnalysisUiState
import com.example.data.BolusCalculator
import com.example.data.DoseCategory
import com.example.data.GlucoseUnit
import com.example.data.MealLogEntity
import com.example.data.PenRoundingStep
import com.example.data.TherapySettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GlucoUiState(
    val settings: TherapySettings = TherapySettings(),
    val mealLogs: List<MealLogEntity> = emptyList(),
    val selectedPhotoBitmap: Bitmap? = null,
    val selectedFromCamera: Boolean = false,
    val analysisState: MealAnalysisUiState = MealAnalysisUiState.Idle,
    val snackbarMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MainViewModel"
    }

    private val app = application as GlucoPulseApplication
    private val repository = app.repository
    private val aiAdvisor by lazy { FoodInsulinAiAdvisor() }

    init {
        viewModelScope.launch {
            runCatching {
                val settings = repository.preferences.getCurrentSettings()
                aiAdvisor.warmUpProxyIfNeeded(settings)
            }
        }
    }

    private val _selectedPhotoBitmap = MutableStateFlow<Bitmap?>(null)
    private val _selectedFromCamera = MutableStateFlow(false)
    private val _analysisState = MutableStateFlow<MealAnalysisUiState>(MealAnalysisUiState.Idle)
    private val _snackbarMessage = MutableStateFlow<String?>(null)

    private val photoStateFlow = combine(_selectedPhotoBitmap, _selectedFromCamera) { bmp, cam ->
        bmp to cam
    }

    val uiState: StateFlow<GlucoUiState> = combine(
        repository.settings,
        repository.recentLogs,
        photoStateFlow,
        _analysisState,
        _snackbarMessage
    ) { settings, logs, photo, aiState, snackbar ->
        GlucoUiState(
            settings = settings,
            mealLogs = logs,
            selectedPhotoBitmap = photo.first,
            selectedFromCamera = photo.second,
            analysisState = aiState,
            snackbarMessage = snackbar
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GlucoUiState()
    )

    fun onPhotoSelected(uri: Uri?, fromCamera: Boolean) {
        if (uri == null) return
        viewModelScope.launch {
            val bitmap = ImageBitmapHelper.loadScaledBitmap(app, uri)
            if (bitmap != null) {
                _selectedPhotoBitmap.value = bitmap
                _selectedFromCamera.value = fromCamera
                if (_analysisState.value is MealAnalysisUiState.Error) {
                    _analysisState.value = MealAnalysisUiState.Idle
                }
            } else {
                _snackbarMessage.value = "Impossibile caricare la foto selezionata."
            }
        }
    }

    fun clearSelectedPhoto() {
        _selectedPhotoBitmap.value = null
        _selectedFromCamera.value = false
    }

    fun analyzeMeal(
        foodDescription: String,
        glucoseRaw: String,
        extraNote: String
    ) {
        val photo = _selectedPhotoBitmap.value
        val cleanDesc = foodDescription.trim()
        if (photo == null && cleanDesc.isBlank()) {
            val msg = "Scatta o carica una foto del piatto oppure scrivi cosa mangi."
            _analysisState.value = MealAnalysisUiState.Error(msg)
            _snackbarMessage.value = msg
            return
        }

        val currentSettings = uiState.value.settings
        val trimmedGlucose = glucoseRaw.trim()
        val parsedGlucoseMgDl = if (trimmedGlucose.isNotEmpty()) {
            val parsed = BolusCalculator.parseGlucoseInputToMgDl(trimmedGlucose, currentSettings.glucoseUnit)
            if (parsed == null) {
                val msg = "Valore glicemia non valido (${currentSettings.glucoseUnit.unitLabel})."
                _analysisState.value = MealAnalysisUiState.Error(msg)
                return
            }
            parsed
        } else {
            null
        }

        viewModelScope.launch {
            _analysisState.value = MealAnalysisUiState.Loading
            try {
                val fiveHoursAgo = System.currentTimeMillis() - 5 * 3600_000L
                val recentLogs = repository.getRecentLogsSince(fiveHoursAgo)
                val result = aiAdvisor.analyzeMeal(
                    context = app,
                    photoBitmap = photo,
                    foodDescription = cleanDesc,
                    currentGlucoseMgDl = parsedGlucoseMgDl,
                    extraNote = extraNote.trim(),
                    recentLogs = recentLogs,
                    settings = currentSettings
                )
                _analysisState.value = MealAnalysisUiState.Success(result)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Meal AI analysis timed out", e)
                _analysisState.value = MealAnalysisUiState.Error(
                    "Tempo scaduto durante l'analisi del pasto. Riprova tra poco."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Meal AI analysis failed", e)
                val rawMessage = e.localizedMessage ?: "Errore durante l'analisi AI del pasto."
                val lower = rawMessage.lowercase()
                val isAppCheckError = "app check" in lower || ("token" in lower && "invalid" in lower)
                val friendlyMessage = if (isAppCheckError) {
                    "Firebase App Check ha bloccato questa build.\n\n" +
                        "Apri la scheda Parametri per collegare il tuo Server Proxy oppure inserire la tua Gemini API Key personale."
                } else {
                    rawMessage
                }
                _analysisState.value = MealAnalysisUiState.Error(friendlyMessage)
            }
        }
    }

    fun saveMealLog(
        title: String,
        recognizedItemsSummary: String,
        estimatedCarbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseRaw: String,
        note: String,
        clearAnalysisAfterSave: Boolean = true
    ) {
        val currentSettings = uiState.value.settings
        val glucoseMgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseRaw, currentSettings.glucoseUnit)
        viewModelScope.launch {
            repository.saveMealLog(
                title = title,
                recognizedItemsSummary = recognizedItemsSummary,
                estimatedCarbsGrams = estimatedCarbsGrams,
                insulinUnits = insulinUnits,
                category = category,
                glucoseMgDl = glucoseMgDl,
                usedCamera = _selectedFromCamera.value,
                note = note
            )
            if (clearAnalysisAfterSave) {
                _analysisState.value = MealAnalysisUiState.Idle
                _selectedPhotoBitmap.value = null
                _selectedFromCamera.value = false
            }
            _snackbarMessage.value = "Registrato nel diario: ${BolusCalculator.formatUnits(insulinUnits)}"
        }
    }

    fun deleteLog(id: Long) {
        viewModelScope.launch {
            repository.deleteLog(id)
            _snackbarMessage.value = "Voce eliminata."
        }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            repository.clearAllLogs()
            _snackbarMessage.value = "Diario svuotato."
        }
    }

    fun saveTherapyParameters(
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit
    ) {
        if (carbRatioGramsPerUnit <= 0.0 || correctionFactorMgDlPerUnit <= 0.0) {
            _snackbarMessage.value = "Inserisci valori positivi validi."
            return
        }
        viewModelScope.launch {
            repository.preferences.saveParameters(
                carbRatioGramsPerUnit = carbRatioGramsPerUnit,
                correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit,
                targetGlucoseMgDl = targetGlucoseMgDl,
                roundingStep = roundingStep,
                glucoseUnit = glucoseUnit
            )
            _snackbarMessage.value = "Parametri salvati."
        }
    }

    fun saveProxyConfig(proxyUrl: String, proxyToken: String) {
        val normalized = FoodInsulinAiAdvisor.normalizeProxyUrl(proxyUrl)
        if (normalized.isNotEmpty()) {
            val lower = normalized.lowercase()
            val validScheme = lower.startsWith("https://") ||
                lower.startsWith("http://localhost") ||
                lower.startsWith("http://127.0.0.1") ||
                lower.startsWith("http://10.0.2.2")
            if (!validScheme) {
                _snackbarMessage.value = "L'URL del proxy deve iniziare con https://"
                return
            }
        }
        viewModelScope.launch {
            repository.preferences.saveProxyConfig(normalized, proxyToken)
            if (_analysisState.value is MealAnalysisUiState.Error) {
                _analysisState.value = MealAnalysisUiState.Idle
            }
            _snackbarMessage.value = if (normalized.isEmpty()) {
                "Server Proxy rimosso."
            } else {
                "Server Proxy salvato sul dispositivo."
            }
        }
    }

    fun saveGeminiApiKey(apiKey: String) {
        viewModelScope.launch {
            repository.preferences.saveGeminiApiKey(apiKey)
            val clean = apiKey.trim()
            if (_analysisState.value is MealAnalysisUiState.Error) {
                _analysisState.value = MealAnalysisUiState.Idle
            }
            _snackbarMessage.value = if (clean.isEmpty()) {
                "Chiave Gemini API rimossa."
            } else {
                "Chiave Gemini API salvata sul dispositivo."
            }
        }
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }
}
