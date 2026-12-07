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
                aiAdvisor.warmUpProxyIfNeeded()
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
                val lookbackHours = currentSettings.insulinDurationHours.coerceIn(3, 6)
                val sinceMillis = System.currentTimeMillis() - lookbackHours * 3600_000L
                val recentLogs = repository.getRecentLogsSince(sinceMillis)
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
                    "Servizio AI temporaneamente non disponibile. Riprova tra qualche secondo."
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
        timestampMillis: Long = System.currentTimeMillis(),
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
                note = note,
                timestampMillis = timestampMillis
            )
            if (clearAnalysisAfterSave) {
                _analysisState.value = MealAnalysisUiState.Idle
                _selectedPhotoBitmap.value = null
                _selectedFromCamera.value = false
            }
            _snackbarMessage.value = "Registrato nel diario: ${BolusCalculator.formatUnits(insulinUnits)}"
        }
    }

    fun updateMealLog(
        originalEntry: MealLogEntity,
        title: String,
        carbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseRaw: String,
        note: String,
        timestampMillis: Long
    ) {
        val currentSettings = uiState.value.settings
        val glucoseMgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseRaw, currentSettings.glucoseUnit)
        viewModelScope.launch {
            repository.updateMealLog(
                originalEntry.copy(
                    title = title,
                    estimatedCarbsGrams = carbsGrams,
                    insulinUnits = insulinUnits,
                    category = category,
                    glucoseMgDl = glucoseMgDl,
                    note = note,
                    timestampMillis = timestampMillis
                )
            )
            _snackbarMessage.value = "Annotazione aggiornata."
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

    fun setInsulinDurationHours(hours: Int) {
        viewModelScope.launch {
            repository.preferences.setInsulinDurationHours(hours)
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

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }
}
