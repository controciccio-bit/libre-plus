package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.FoodInsulinAiAdvisor
import com.example.ai.ImageBitmapHelper
import com.example.ai.MealAnalysisUiState
import com.example.data.BolusCalculator
import com.example.data.CarbRatioSchedule
import com.example.data.DoseCategory
import com.example.data.GlucoPulseRepository
import com.example.data.GlucoseUnit
import com.example.data.MealLogEntity
import com.example.data.PenRoundingStep
import com.example.data.TherapySettings
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GlucoUiState(
    val settings: TherapySettings = TherapySettings(),
    val mealLogs: List<MealLogEntity> = emptyList(),
    val selectedPhotoBitmap: Bitmap? = null,
    val selectedFromCamera: Boolean = false,
    val analysisState: MealAnalysisUiState = MealAnalysisUiState.Idle,
    val snackbarMessage: String? = null,
    val isSyncLoading: Boolean = true,
    val syncErrorMessage: String? = null
)

private sealed interface StreamSlice<out T> {
    data object Loading : StreamSlice<Nothing>
    data class Data<T>(val value: T) : StreamSlice<T>
    data class Error(val message: String) : StreamSlice<Nothing>
}

class MainViewModel(
    private val appContext: Application,
    private val repository: GlucoPulseRepository,
    private val currentUserId: String
) : ViewModel() {

    companion object {
        private const val TAG = "MainViewModel"
    }

    private val aiAdvisor by lazy { FoodInsulinAiAdvisor() }

    private val _selectedPhotoBitmap = MutableStateFlow<Bitmap?>(null)
    private val _selectedFromCamera = MutableStateFlow(false)
    private val _analysisState = MutableStateFlow<MealAnalysisUiState>(MealAnalysisUiState.Idle)
    private val _snackbarMessage = MutableStateFlow<String?>(null)

    private val settingsSliceFlow: StateFlow<StreamSlice<TherapySettings>> =
        repository.observeUserSettings(currentUserId)
            .map<TherapySettings, StreamSlice<TherapySettings>> { StreamSlice.Data(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud therapy settings", rootError)
                emit(StreamSlice.Error(rootError.localizedMessage ?: "Errore sincronizzazione parametri."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = StreamSlice.Loading
            )

    private val logsSliceFlow: StateFlow<StreamSlice<List<MealLogEntity>>> =
        repository.observeUserMealLogs(currentUserId)
            .map<List<MealLogEntity>, StreamSlice<List<MealLogEntity>>> { StreamSlice.Data(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing cloud meal logs", rootError)
                emit(StreamSlice.Error(rootError.localizedMessage ?: "Errore sincronizzazione diario."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = StreamSlice.Loading
            )

    private val photoStateFlow = combine(_selectedPhotoBitmap, _selectedFromCamera) { bmp, cam ->
        bmp to cam
    }

    private val interactionStateFlow = combine(
        photoStateFlow,
        _analysisState,
        _snackbarMessage
    ) { photo, aiState, snackbar ->
        Triple(photo, aiState, snackbar)
    }

    val uiState: StateFlow<GlucoUiState> = combine(
        settingsSliceFlow,
        logsSliceFlow,
        interactionStateFlow
    ) { settingsSlice, logsSlice, interaction ->
        val settings = (settingsSlice as? StreamSlice.Data)?.value ?: TherapySettings()
        val logs = (logsSlice as? StreamSlice.Data)?.value ?: emptyList()
        val syncLoading = settingsSlice is StreamSlice.Loading || logsSlice is StreamSlice.Loading
        val syncError = (logsSlice as? StreamSlice.Error)?.message
            ?: (settingsSlice as? StreamSlice.Error)?.message

        GlucoUiState(
            settings = settings,
            mealLogs = logs,
            selectedPhotoBitmap = interaction.first.first,
            selectedFromCamera = interaction.first.second,
            analysisState = interaction.second,
            snackbarMessage = interaction.third,
            isSyncLoading = syncLoading,
            syncErrorMessage = syncError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GlucoUiState()
    )

    init {
        viewModelScope.launch {
            runCatching {
                aiAdvisor.warmUpProxyIfNeeded()
            }
        }
        viewModelScope.launch {
            repository.migrateLocalDataToCloudIfNeeded(currentUserId)
                .onSuccess { migratedCount ->
                    if (migratedCount > 0) {
                        _snackbarMessage.value =
                            "$migratedCount voci locali sincronizzate nel tuo account cloud."
                    }
                }
        }
    }

    fun onPhotoSelected(uri: Uri?, fromCamera: Boolean) {
        if (uri == null) return
        viewModelScope.launch {
            val bitmap = ImageBitmapHelper.loadScaledBitmap(appContext, uri)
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
                val recentLogs = repository.getRecentLogsSince(currentUserId, sinceMillis)
                val result = aiAdvisor.analyzeMeal(
                    context = appContext,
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
            ).onSuccess {
                if (clearAnalysisAfterSave) {
                    _analysisState.value = MealAnalysisUiState.Idle
                    _selectedPhotoBitmap.value = null
                    _selectedFromCamera.value = false
                }
                _snackbarMessage.value =
                    "Salvato nel cloud: ${BolusCalculator.formatUnits(insulinUnits)}"
            }.onFailure { err ->
                _snackbarMessage.value =
                    err.localizedMessage ?: "Errore nel salvataggio nel cloud."
            }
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
            ).onSuccess {
                _snackbarMessage.value = "Annotazione aggiornata nel cloud."
            }.onFailure { err ->
                _snackbarMessage.value =
                    err.localizedMessage ?: "Errore durante l'aggiornamento della voce."
            }
        }
    }

    fun deleteLog(entry: MealLogEntity) {
        viewModelScope.launch {
            repository.deleteLog(entry)
                .onSuccess {
                    _snackbarMessage.value = "Voce eliminata."
                }
                .onFailure { err ->
                    _snackbarMessage.value =
                        err.localizedMessage ?: "Errore durante l'eliminazione."
                }
        }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            repository.clearAllLogs()
                .onSuccess {
                    _snackbarMessage.value = "Diario svuotato."
                }
                .onFailure { err ->
                    _snackbarMessage.value =
                        err.localizedMessage ?: "Errore durante lo svuotamento del diario."
                }
        }
    }

    fun setInsulinDurationHours(hours: Int) {
        viewModelScope.launch {
            repository.setInsulinDurationHours(hours)
                .onFailure { err ->
                    _snackbarMessage.value =
                        err.localizedMessage ?: "Impossibile aggiornare la durata insulina."
                }
        }
    }

    fun saveTherapyParameters(
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit,
        carbRatioSchedules: List<CarbRatioSchedule> = uiState.value.settings.carbRatioSchedules
    ) {
        if (carbRatioGramsPerUnit <= 0.0 || correctionFactorMgDlPerUnit <= 0.0) {
            _snackbarMessage.value = "Inserisci valori positivi validi."
            return
        }
        viewModelScope.launch {
            repository.saveParameters(
                carbRatioGramsPerUnit = carbRatioGramsPerUnit,
                correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit,
                targetGlucoseMgDl = targetGlucoseMgDl,
                roundingStep = roundingStep,
                glucoseUnit = glucoseUnit,
                carbRatioSchedules = carbRatioSchedules
            ).onSuccess {
                _snackbarMessage.value = "Parametri salvati e sincronizzati nel cloud."
            }.onFailure { err ->
                _snackbarMessage.value =
                    err.localizedMessage ?: "Errore salvataggio parametri nel cloud."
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
