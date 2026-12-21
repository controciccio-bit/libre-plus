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
import com.example.data.AdviceEngine
import com.example.data.AdvicePreferencesState
import com.example.data.AutoBackupCodec
import com.example.data.BackupManager
import com.example.data.BolusCalculator
import com.example.data.BolusDeliveryMode
import com.example.data.CarbRatioSchedule
import com.example.data.DeviceReminderConfig
import com.example.data.DeviceReminderPlanner
import com.example.data.DoseCategory
import com.example.data.EmergencyCardData
import com.example.data.ExtendedBolusPreset
import com.example.data.ExtendedBolusPresets
import com.example.data.ExtendedBolusSplit
import com.example.data.FavoriteMeal
import com.example.data.DiscoveredCsvCandidate
import com.example.data.GlucoPulseBackupPayload
import com.example.data.GlucoPulseRepository
import com.example.data.GlucoseUnit
import com.example.data.ImportedEventType
import com.example.data.ImportedSensorEvent
import com.example.data.LastImportedSensorFile
import com.example.data.LibreViewDownloadHelper
import com.example.data.LibreViewScanOutcome
import com.example.data.MealLogEntity
import com.example.data.ParameterChangeCodec
import com.example.data.ParameterChangeEntry
import com.example.data.ParameterChangeTracker
import com.example.data.PatternAnalyzer
import com.example.data.PatternCategory
import com.example.data.PdfReportGenerator
import com.example.data.PenRoundingStep
import com.example.data.SensorEventCodec
import com.example.data.SensorEventsStore
import com.example.data.SensorStatisticsEngine
import com.example.data.VisitQuestionGenerator
import com.example.data.SensorImportDiagnostics
import com.example.data.SensorImportException
import com.example.data.SensorImportParser
import com.example.data.SensorImportPeriod
import com.example.data.SensorImportPreview
import com.example.data.SensorReading
import com.example.data.SensorReadingsStore
import com.example.widget.GlucoPulseWidgetProvider
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.text.NumberFormat
import java.util.Locale
import com.example.data.SecondPartAction
import com.example.data.SecondPartOutcomeHelper
import com.example.data.SecondPartStatus
import com.example.data.TherapySettings
import com.example.notifications.ReminderScheduler
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LibreViewFlowUiState {
    data object Idle : LibreViewFlowUiState
    data class ExplainFolderPermission(val openGuideAfterGrant: Boolean = true) : LibreViewFlowUiState
    data object GuidedSteps : LibreViewFlowUiState
    data object ScanningFolder : LibreViewFlowUiState
    data object NoNewCsvFound : LibreViewFlowUiState
    data class MultipleCandidatesFound(val candidates: List<DiscoveredCsvCandidate>) : LibreViewFlowUiState
    data class AlreadyImportedNotice(val candidate: DiscoveredCsvCandidate) : LibreViewFlowUiState
    data object PermissionRevokedOrDenied : LibreViewFlowUiState
}

sealed interface SensorImportUiState {
    data object Idle : SensorImportUiState
    data class Scanning(val linesRead: Int) : SensorImportUiState
    data class PreviewReady(
        val uriString: String,
        val fileName: String,
        val preview: SensorImportPreview,
        val selectedPeriod: SensorImportPeriod,
        val selectedLimit: Int,
        val selectedEventTypes: Set<ImportedEventType> = preview.detectedEventTypes,
        val candidateMetadata: DiscoveredCsvCandidate? = null
    ) : SensorImportUiState
    data class Importing(val linesRead: Int) : SensorImportUiState
    data class Error(val diagnostics: SensorImportDiagnostics) : SensorImportUiState
}

data class GlucoUiState(
    val settings: TherapySettings = TherapySettings(),
    val mealLogs: List<MealLogEntity> = emptyList(),
    val selectedPhotoBitmap: Bitmap? = null,
    val selectedFromCamera: Boolean = false,
    val analysisState: MealAnalysisUiState = MealAnalysisUiState.Idle,
    val snackbarMessage: String? = null,
    val isSyncLoading: Boolean = true,
    val syncErrorMessage: String? = null,
    val exactAlarmDenied: Boolean = false,
    val isOnline: Boolean = true,
    val favoriteMeals: List<FavoriteMeal> = emptyList(),
    val parameterHistory: List<ParameterChangeEntry> = emptyList(),
    val lastAutoBackupMillis: Long = 0L,
    val sensorReadings: List<SensorReading> = emptyList(),
    val importedSensorEvents: List<ImportedSensorEvent> = emptyList(),
    val sensorMaxReadingsLimit: Int = SensorImportParser.DEFAULT_MAX_STORED_READINGS,
    val sensorImportState: SensorImportUiState = SensorImportUiState.Idle,
    val libreViewFolderUri: String? = null,
    val libreViewFolderLabel: String? = null,
    val libreViewLastImportedFile: LastImportedSensorFile? = null,
    val libreViewFlowState: LibreViewFlowUiState = LibreViewFlowUiState.Idle,
    val advicePreferences: AdvicePreferencesState = AdvicePreferencesState(),
    val deviceReminderConfig: DeviceReminderConfig = DeviceReminderConfig(),
    val emergencyCardData: EmergencyCardData = EmergencyCardData()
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
    private val _exactAlarmDenied = MutableStateFlow(!ReminderScheduler.canScheduleExactAlarms(appContext))
    private val _isOnline = MutableStateFlow(com.example.data.NetworkStatusHelper.isOnline(appContext))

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

    private val favoriteMealsFlow: StateFlow<List<FavoriteMeal>> =
        repository.preferences.favoriteMealsFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val parameterHistoryFlow: StateFlow<List<ParameterChangeEntry>> =
        repository.preferences.parameterHistoryRawFlow
            .map { ParameterChangeCodec.decode(it) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = emptyList()
            )

    private val lastAutoBackupMillisFlow: StateFlow<Long> =
        repository.preferences.lastAutoBackupMillisFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = 0L
        )

    private val sensorReadingsStore = SensorReadingsStore(appContext, repository.preferences)
    private val sensorEventsStore = SensorEventsStore(appContext)
    private val _sensorImportState = MutableStateFlow<SensorImportUiState>(SensorImportUiState.Idle)
    private val _libreViewFlowState = MutableStateFlow<LibreViewFlowUiState>(LibreViewFlowUiState.Idle)
    private var sensorImportJob: Job? = null
    private var libreViewScanJob: Job? = null
    private var pendingLibreViewResumeCheck: Boolean = false
    private var lastLibreViewBrowserOpenedAtMillis: Long? = null

    private val sensorMaxReadingsLimitFlow: StateFlow<Int> =
        repository.preferences.sensorMaxReadingsLimitFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SensorImportParser.DEFAULT_MAX_STORED_READINGS
        )

    private val libreViewFolderUriFlow: StateFlow<String?> =
        repository.preferences.libreViewTreeUriFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    private val libreViewFolderLabelFlow: StateFlow<String?> =
        repository.preferences.libreViewTreeLabelFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    private val libreViewLastImportedFileFlow: StateFlow<LastImportedSensorFile?> =
        repository.preferences.libreViewLastImportedFileFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null
        )

    private data class LibreViewBundle(
        val folderUri: String?,
        val folderLabel: String?,
        val lastImportedFile: LastImportedSensorFile?,
        val flowState: LibreViewFlowUiState
    )

    private val libreViewBundleFlow = combine(
        libreViewFolderUriFlow,
        libreViewFolderLabelFlow,
        libreViewLastImportedFileFlow,
        _libreViewFlowState
    ) { uri, label, lastFile, flowState ->
        LibreViewBundle(uri, label, lastFile, flowState)
    }

    private data class SensorBundle(
        val readings: List<SensorReading>,
        val events: List<ImportedSensorEvent>,
        val maxLimit: Int,
        val importState: SensorImportUiState,
        val libreView: LibreViewBundle
    )

    private val sensorBundleFlow = combine(
        sensorReadingsStore.readings,
        sensorEventsStore.events,
        sensorMaxReadingsLimitFlow,
        _sensorImportState,
        libreViewBundleFlow
    ) { readings, events, maxLimit, importState, libreView ->
        SensorBundle(readings, events, maxLimit, importState, libreView)
    }

    private val advicePreferencesFlow: StateFlow<AdvicePreferencesState> =
        repository.preferences.advicePreferencesFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AdvicePreferencesState()
        )

    private val deviceReminderConfigFlow: StateFlow<DeviceReminderConfig> =
        repository.preferences.deviceReminderConfigFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = DeviceReminderConfig()
        )

    private val emergencyCardDataFlow: StateFlow<EmergencyCardData> =
        repository.preferences.emergencyCardDataFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = EmergencyCardData()
        )

    private val deviceAndEmergencyFlow = combine(deviceReminderConfigFlow, emergencyCardDataFlow) { d, e -> d to e }

    private data class LocalExtras(
        val favorites: List<FavoriteMeal>,
        val history: List<ParameterChangeEntry>,
        val lastAutoBackupMillis: Long,
        val sensorBundle: SensorBundle,
        val advicePrefs: AdvicePreferencesState,
        val deviceAndEmergency: Pair<DeviceReminderConfig, EmergencyCardData>
    )

    private val localExtrasFlow = combine(
        favoriteMealsFlow,
        parameterHistoryFlow,
        lastAutoBackupMillisFlow,
        sensorBundleFlow,
        advicePreferencesFlow,
        deviceAndEmergencyFlow
    ) { arr ->
        @Suppress("UNCHECKED_CAST")
        LocalExtras(
            favorites = arr[0] as List<FavoriteMeal>,
            history = arr[1] as List<ParameterChangeEntry>,
            lastAutoBackupMillis = arr[2] as Long,
            sensorBundle = arr[3] as SensorBundle,
            advicePrefs = arr[4] as AdvicePreferencesState,
            deviceAndEmergency = arr[5] as Pair<DeviceReminderConfig, EmergencyCardData>
        )
    }

    private val photoStateFlow = combine(_selectedPhotoBitmap, _selectedFromCamera) { bmp, cam ->
        bmp to cam
    }

    private val interactionStateFlow = combine(
        photoStateFlow,
        _analysisState,
        _snackbarMessage,
        _exactAlarmDenied,
        _isOnline
    ) { photo, aiState, snackbar, alarmDenied, online ->
        InteractionState(photo.first, photo.second, aiState, snackbar, alarmDenied, online)
    }

    private data class InteractionState(
        val photo: Bitmap?,
        val fromCamera: Boolean,
        val analysisState: MealAnalysisUiState,
        val snackbar: String?,
        val exactAlarmDenied: Boolean,
        val isOnline: Boolean
    )

    val uiState: StateFlow<GlucoUiState> = combine(
        settingsSliceFlow,
        logsSliceFlow,
        interactionStateFlow,
        localExtrasFlow
    ) { settingsSlice, logsSlice, interaction, extras ->
        val settings = (settingsSlice as? StreamSlice.Data)?.value ?: TherapySettings()
        val logs = (logsSlice as? StreamSlice.Data)?.value ?: emptyList()
        val syncLoading = settingsSlice is StreamSlice.Loading || logsSlice is StreamSlice.Loading
        val syncError = (logsSlice as? StreamSlice.Error)?.message
            ?: (settingsSlice as? StreamSlice.Error)?.message

        GlucoUiState(
            settings = settings,
            mealLogs = logs,
            selectedPhotoBitmap = interaction.photo,
            selectedFromCamera = interaction.fromCamera,
            analysisState = interaction.analysisState,
            snackbarMessage = interaction.snackbar,
            isSyncLoading = syncLoading,
            syncErrorMessage = syncError,
            exactAlarmDenied = interaction.exactAlarmDenied,
            isOnline = interaction.isOnline,
            favoriteMeals = extras.favorites,
            parameterHistory = extras.history,
            lastAutoBackupMillis = extras.lastAutoBackupMillis,
            sensorReadings = extras.sensorBundle.readings,
            importedSensorEvents = extras.sensorBundle.events,
            sensorMaxReadingsLimit = extras.sensorBundle.maxLimit,
            sensorImportState = extras.sensorBundle.importState,
            libreViewFolderUri = extras.sensorBundle.libreView.folderUri,
            libreViewFolderLabel = extras.sensorBundle.libreView.folderLabel,
            libreViewLastImportedFile = extras.sensorBundle.libreView.lastImportedFile,
            libreViewFlowState = extras.sensorBundle.libreView.flowState,
            advicePreferences = extras.advicePrefs,
            deviceReminderConfig = extras.deviceAndEmergency.first,
            emergencyCardData = extras.deviceAndEmergency.second
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GlucoUiState(
            exactAlarmDenied = !ReminderScheduler.canScheduleExactAlarms(appContext),
            isOnline = com.example.data.NetworkStatusHelper.isOnline(appContext)
        )
    )

    init {
        ReminderScheduler.ensureChannels(appContext)
        viewModelScope.launch {
            runCatching { sensorReadingsStore.loadInitial() }
            runCatching { sensorEventsStore.loadInitial() }
        }
        viewModelScope.launch {
            runCatching { aiAdvisor.warmUpProxyIfNeeded() }
        }
        viewModelScope.launch {
            repository.migrateLocalDataToCloudIfNeeded(currentUserId)
                .onSuccess { migratedCount ->
                    if (migratedCount > 0) {
                        _snackbarMessage.value =
                            "$migratedCount voci locali sincronizzate nel tuo account cloud."
                    }
                }
            runCatching {
                val synced = repository.syncPendingLocalLogs(currentUserId)
                if (synced > 0) {
                    _snackbarMessage.value = "$synced voci salvate offline sincronizzate nel cloud."
                }
            }
            runCatching {
                val allExact = ReminderScheduler.rescheduleAllFromLocalDb(appContext, currentUserId)
                _exactAlarmDenied.value = !allExact
            }
        }
    }

    fun refreshExactAlarmStatus() {
        _exactAlarmDenied.value = !ReminderScheduler.canScheduleExactAlarms(appContext)
        val online = com.example.data.NetworkStatusHelper.isOnline(appContext)
        val cameOnline = online && !_isOnline.value
        _isOnline.value = online
        if (cameOnline) {
            viewModelScope.launch {
                runCatching {
                    val synced = repository.syncPendingLocalLogs(currentUserId)
                    if (synced > 0) {
                        _snackbarMessage.value = "$synced voci salvate offline sincronizzate nel cloud."
                    }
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

        val online = com.example.data.NetworkStatusHelper.isOnline(appContext)
        _isOnline.value = online
        if (!online) {
            _analysisState.value = MealAnalysisUiState.Error(
                "Sei offline: solo l'analisi AI richiede internet. Inserisci i carboidrati manualmente qui sopra per calcolare la dose."
            )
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
                    FoodInsulinAiAdvisor.UNAVAILABLE_AI_MESSAGE
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Meal AI analysis failed", e)
                val friendlyMessage = e.localizedMessage?.takeIf {
                    it.contains("carboidrati manualmente", ignoreCase = true) ||
                        it.contains("Valore glicemia", ignoreCase = true) ||
                        it.contains("Scatta o carica", ignoreCase = true)
                } ?: FoodInsulinAiAdvisor.UNAVAILABLE_AI_MESSAGE
                _analysisState.value = MealAnalysisUiState.Error(friendlyMessage)
            }
        }
    }

    fun calculateManualMealEstimate(
        mealTitle: String,
        carbsGrams: Int,
        glucoseRaw: String,
        extraNote: String
    ) {
        val safeCarbs = carbsGrams.coerceIn(0, 600)
        if (safeCarbs <= 0) {
            _snackbarMessage.value = "Inserisci un valore valido di carboidrati (g)."
            return
        }
        val settings = uiState.value.settings
        val trimmedGlucose = glucoseRaw.trim()
        val parsedGlucoseMgDl = if (trimmedGlucose.isNotEmpty()) {
            val parsed = BolusCalculator.parseGlucoseInputToMgDl(trimmedGlucose, settings.glucoseUnit)
            if (parsed == null) {
                _snackbarMessage.value = "Valore glicemia non valido (${settings.glucoseUnit.unitLabel})."
                return
            }
            parsed
        } else null

        val targetMgDl = settings.resolveTargetGlucoseForTimestamp()
        val estimate = BolusCalculator.calculateReference(
            carbsGrams = safeCarbs.toDouble(),
            currentGlucoseMgDl = parsedGlucoseMgDl,
            settings = settings
        )
        val baseline = parsedGlucoseMgDl ?: targetMgDl
        val curve = com.example.data.GlycemicCurveEstimator.buildFallbackCurve(
            carbsGrams = safeCarbs,
            baselineMgDl = baseline,
            speedLabel = "Medio"
        )
        val warnings = mutableListOf<String>()
        if (parsedGlucoseMgDl != null && BolusCalculator.isHypoglycemia(parsedGlucoseMgDl)) {
            warnings.add("Attenzione: glicemia attuale in zona ipoglicemia. Nessuna quota di correzione aggiunta.")
        } else if (parsedGlucoseMgDl != null && parsedGlucoseMgDl < targetMgDl) {
            warnings.add("Glicemia sotto il target ($targetMgDl mg/dL): nessuna quota di correzione aggiunta.")
        }
        val title = mealTitle.trim().ifBlank { "Pasto manuale ($safeCarbs g)" }
        _analysisState.value = MealAnalysisUiState.Success(
            com.example.ai.MealAnalysisResult(
                mealTitle = title,
                recognizedFoods = listOf(com.example.ai.RecognizedFoodItem(title, safeCarbs)),
                totalCarbsGrams = safeCarbs,
                confidenceLabel = "Manuale",
                mealUnits = estimate.mealUnits,
                correctionUnits = estimate.correctionUnits,
                suggestedUnits = estimate.totalRoundedUnits,
                glycemicSpeedLabel = "Medio",
                explanationIt = "Calcolo manuale con I:C 1:${settings.resolveCarbRatioForTimestamp()}g, ISF ${settings.resolveCorrectionFactorForTimestamp()} e target $targetMgDl mg/dL.",
                warningsIt = warnings,
                predictedCurvePoints = curve,
                usedDefaultBaseline = parsedGlucoseMgDl == null,
                carbsUncertainty = BolusCalculator.computeCarbUncertaintyRange(safeCarbs, "Alta")
            )
        )
    }

    fun saveAnalyzedMealLog(
        title: String,
        recognizedItemsSummary: String,
        estimatedCarbsGrams: Int,
        approvedUnits: Double,
        glucoseRaw: String,
        note: String,
        extendedSplit: ExtendedBolusSplit?,
        carbsUncertaintyMin: Int?,
        carbsUncertaintyMax: Int?,
        scheduleTwoHourReminder: Boolean,
        structuredNotes: String = "",
        predictedGlucose2hMgDl: Int? = null
    ) {
        val currentSettings = uiState.value.settings
        val glucoseMgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseRaw, currentSettings.glucoseUnit)
        val nowMillis = System.currentTimeMillis()
        val deliveryMode = currentSettings.activeDeliveryMode
        val isExt = extendedSplit != null && extendedSplit.extendedUnits > 0.0

        val entity = MealLogEntity(
            title = title,
            recognizedItemsSummary = recognizedItemsSummary,
            estimatedCarbsGrams = estimatedCarbsGrams,
            insulinUnits = if (isExt) extendedSplit!!.approvedTotalUnits else approvedUnits,
            category = DoseCategory.MEAL_BOLUS,
            glucoseMgDl = glucoseMgDl,
            usedCamera = _selectedFromCamera.value,
            note = note,
            timestampMillis = nowMillis,
            isExtendedBolus = isExt,
            immediatePercent = if (isExt) extendedSplit!!.immediatePercent else 100,
            immediateUnits = if (isExt) extendedSplit!!.immediateUnits else approvedUnits,
            extendedUnits = if (isExt) extendedSplit!!.extendedUnits else 0.0,
            extendedDurationHours = if (isExt) extendedSplit!!.durationHours else 0,
            secondPartScheduledAtMillis = if (isExt) extendedSplit!!.scheduledSecondPartAtMillis else null,
            secondPartStatus = when {
                !isExt -> SecondPartStatus.NOT_APPLICABLE
                deliveryMode == BolusDeliveryMode.PUMP -> SecondPartStatus.DONE
                else -> SecondPartStatus.PENDING
            },
            secondPartActionAtMillis = if (isExt && deliveryMode == BolusDeliveryMode.PUMP) nowMillis else null,
            secondPartLog = if (isExt && deliveryMode == BolusDeliveryMode.PUMP) {
                "Programmato su microinfusore (${extendedSplit!!.durationHours}h)"
            } else "",
            deliveryModeUsed = deliveryMode,
            carbsUncertaintyMinGrams = carbsUncertaintyMin,
            carbsUncertaintyMaxGrams = carbsUncertaintyMax,
            twoHourReminderScheduled = scheduleTwoHourReminder,
            structuredNotes = structuredNotes,
            predictedGlucose2hMgDl = predictedGlucose2hMgDl
        )

        viewModelScope.launch {
            repository.saveMealLog(entity)
                .onSuccess { cloudId ->
                    GlucoPulseWidgetProvider.requestUpdate(appContext)
                    // Schedule local notifications cleanly when needed
                    var usedFallback = false
                    if (isExt && deliveryMode == BolusDeliveryMode.PEN) {
                        val exact = ReminderScheduler.scheduleSecondPartReminder(
                            context = appContext,
                            cloudId = cloudId,
                            userId = currentUserId,
                            mealTitle = title,
                            extendedUnits = extendedSplit!!.extendedUnits,
                            triggerAtMillis = extendedSplit.scheduledSecondPartAtMillis
                        )
                        if (!exact) usedFallback = true
                    }
                    if (scheduleTwoHourReminder) {
                        val exact = ReminderScheduler.scheduleTwoHourGlucoseReminder(
                            context = appContext,
                            cloudId = cloudId,
                            userId = currentUserId,
                            mealTitle = title,
                            mealTimestampMillis = nowMillis
                        )
                        if (!exact) usedFallback = true
                    }
                    _exactAlarmDenied.value = usedFallback || !ReminderScheduler.canScheduleExactAlarms(appContext)

                    _analysisState.value = MealAnalysisUiState.Idle
                    _selectedPhotoBitmap.value = null
                    _selectedFromCamera.value = false

                    val msg = buildString {
                        append("Salvato: ${BolusCalculator.formatUnits(entity.insulinUnits)}")
                        if (isExt) {
                            append(" (${BolusCalculator.formatUnits(entity.immediateUnits)} + ${BolusCalculator.formatUnits(entity.extendedUnits)})")
                            if (deliveryMode == BolusDeliveryMode.PEN) append(" • promemoria attivo")
                        }
                    }
                    _snackbarMessage.value = msg
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore nel salvataggio nel cloud."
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
        clearAnalysisAfterSave: Boolean = true,
        structuredNotes: String = "",
        ketonesMmolL: Double? = null,
        illnessDetails: String = ""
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
                timestampMillis = timestampMillis,
                structuredNotes = structuredNotes,
                ketonesMmolL = ketonesMmolL,
                illnessDetails = illnessDetails
            ).onSuccess {
                GlucoPulseWidgetProvider.requestUpdate(appContext)
                if (clearAnalysisAfterSave) {
                    _analysisState.value = MealAnalysisUiState.Idle
                    _selectedPhotoBitmap.value = null
                    _selectedFromCamera.value = false
                }
                _snackbarMessage.value =
                    "Salvato nel diario: ${BolusCalculator.formatUnits(insulinUnits)}"
            }.onFailure { err ->
                _snackbarMessage.value =
                    err.localizedMessage ?: "Errore nel salvataggio nel diario."
            }
        }
    }

    fun recordSecondPartOutcome(entry: MealLogEntity, action: SecondPartAction) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repository.recordSecondPartOutcome(entry, action, now)
                .onSuccess { updated ->
                    GlucoPulseWidgetProvider.requestUpdate(appContext)
                    when (action) {
                        SecondPartAction.MARK_DONE, SecondPartAction.SKIP -> {
                            ReminderScheduler.cancelSecondPartReminder(appContext, entry.cloudId)
                        }
                        SecondPartAction.SNOOZE_15M -> {
                            val nextAt = updated.secondPartScheduledAtMillis
                                ?: (now + SecondPartOutcomeHelper.SNOOZE_DURATION_MILLIS)
                            ReminderScheduler.scheduleSecondPartReminder(
                                context = appContext,
                                cloudId = entry.cloudId,
                                userId = currentUserId,
                                mealTitle = entry.title,
                                extendedUnits = entry.effectiveExtendedUnits(),
                                triggerAtMillis = nextAt
                            )
                        }
                    }
                    _snackbarMessage.value = when (action) {
                        SecondPartAction.MARK_DONE -> "Seconda parte registrata come somministrata."
                        SecondPartAction.SNOOZE_15M -> "Promemoria seconda parte rimandato di 15 minuti."
                        SecondPartAction.SKIP -> "Seconda parte segnata come saltata."
                    }
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Impossibile aggiornare lo stato."
                }
        }
    }

    fun recordPostMealGlucose2h(entry: MealLogEntity, glucoseRaw: String) {
        val currentSettings = uiState.value.settings
        val mgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseRaw, currentSettings.glucoseUnit)
        if (mgDl == null) {
            _snackbarMessage.value = "Valore glicemia non valido."
            return
        }
        viewModelScope.launch {
            repository.recordPostMealGlucose2h(entry.cloudId, mgDl, System.currentTimeMillis())
                .onSuccess {
                    ReminderScheduler.cancelTwoHourGlucoseReminder(appContext, entry.cloudId)
                    _snackbarMessage.value = "Glicemia 2h registrata: ${BolusCalculator.formatGlucose(mgDl, currentSettings.glucoseUnit)}"
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore salvataggio glicemia 2h."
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
        timestampMillis: Long,
        postMealGlucose2hRaw: String = "",
        structuredNotes: String = originalEntry.structuredNotes,
        ketonesMmolL: Double? = originalEntry.ketonesMmolL,
        illnessDetails: String = originalEntry.illnessDetails
    ) {
        val currentSettings = uiState.value.settings
        val glucoseMgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseRaw, currentSettings.glucoseUnit)
        val post2hMgDl = if (postMealGlucose2hRaw.isBlank()) {
            originalEntry.postMealGlucose2hMgDl
        } else {
            BolusCalculator.parseGlucoseInputToMgDl(postMealGlucose2hRaw, currentSettings.glucoseUnit)
        }
        val post2hAt = if (post2hMgDl != null && post2hMgDl != originalEntry.postMealGlucose2hMgDl) {
            System.currentTimeMillis()
        } else {
            originalEntry.postMealGlucose2hAtMillis
        }

        viewModelScope.launch {
            repository.updateMealLog(
                originalEntry.copy(
                    title = title,
                    estimatedCarbsGrams = carbsGrams,
                    insulinUnits = insulinUnits,
                    category = category,
                    glucoseMgDl = glucoseMgDl,
                    note = note,
                    timestampMillis = timestampMillis,
                    postMealGlucose2hMgDl = post2hMgDl,
                    postMealGlucose2hAtMillis = post2hAt,
                    structuredNotes = structuredNotes,
                    ketonesMmolL = ketonesMmolL?.takeIf { it in 0.0..15.0 },
                    illnessDetails = illnessDetails.trim().take(300)
                )
            ).onSuccess {
                GlucoPulseWidgetProvider.requestUpdate(appContext)
                _snackbarMessage.value = "Annotazione aggiornata."
            }.onFailure { err ->
                _snackbarMessage.value =
                    err.localizedMessage ?: "Errore durante l'aggiornamento della voce."
            }
        }
    }

    fun deleteLog(entry: MealLogEntity) {
        ReminderScheduler.cancelSecondPartReminder(appContext, entry.cloudId)
        ReminderScheduler.cancelTwoHourGlucoseReminder(appContext, entry.cloudId)
        viewModelScope.launch {
            repository.deleteLog(entry)
                .onSuccess {
                    GlucoPulseWidgetProvider.requestUpdate(appContext)
                    _snackbarMessage.value = "Voce eliminata."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore durante l'eliminazione."
                }
        }
    }

    fun clearAllLogs() {
        uiState.value.mealLogs.forEach {
            ReminderScheduler.cancelSecondPartReminder(appContext, it.cloudId)
            ReminderScheduler.cancelTwoHourGlucoseReminder(appContext, it.cloudId)
        }
        viewModelScope.launch {
            repository.clearAllLogs()
                .onSuccess {
                    GlucoPulseWidgetProvider.requestUpdate(appContext)
                    _snackbarMessage.value = "Diario svuotato."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore durante lo svuotamento del diario."
                }
        }
    }

    fun setInsulinDurationHours(hours: Int) {
        val oldSettings = uiState.value.settings
        val newSettings = oldSettings.copy(insulinDurationHours = hours.coerceIn(3, 6))
        viewModelScope.launch {
            repository.setInsulinDurationHours(hours)
                .onSuccess { recordParameterDiff(oldSettings, newSettings) }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Impossibile aggiornare la durata insulina."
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
        val oldSettings = uiState.value.settings
        val newSettings = oldSettings.copy(
            carbRatioGramsPerUnit = carbRatioGramsPerUnit,
            correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit,
            targetGlucoseMgDl = targetGlucoseMgDl,
            roundingStep = roundingStep,
            glucoseUnit = glucoseUnit,
            carbRatioSchedules = carbRatioSchedules
        )
        viewModelScope.launch {
            repository.saveParameters(
                carbRatioGramsPerUnit = carbRatioGramsPerUnit,
                correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit,
                targetGlucoseMgDl = targetGlucoseMgDl,
                roundingStep = roundingStep,
                glucoseUnit = glucoseUnit,
                carbRatioSchedules = carbRatioSchedules
            ).onSuccess {
                recordParameterDiff(oldSettings, newSettings)
                _snackbarMessage.value = "Parametri salvati e sincronizzati."
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Errore salvataggio parametri."
            }
        }
    }

    fun saveHypoEvent(
        glucoseRaw: String,
        treatmentFood: String,
        carbsGrams: Int?,
        scheduleRecheck15m: Boolean
    ) {
        val settings = uiState.value.settings
        val mgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseRaw, settings.glucoseUnit)
        if (!com.example.data.HypoEventHelper.isValidHypoEntry(mgDl, carbsGrams)) {
            _snackbarMessage.value = "Valore glicemia ipo non valido."
            return
        }
        val now = System.currentTimeMillis()
        val entry = MealLogEntity(
            title = "Ipoglicemia",
            recognizedItemsSummary = treatmentFood.ifBlank { "Correzione ipoglicemia" },
            estimatedCarbsGrams = (carbsGrams ?: 0).coerceIn(0, 200),
            insulinUnits = 0.0,
            category = DoseCategory.MEAL_ONLY,
            glucoseMgDl = mgDl,
            note = if (treatmentFood.isNotBlank()) "Ipo trattata con: $treatmentFood" else "Episodio ipoglicemia",
            timestampMillis = now,
            isHypoEvent = true,
            hypoTreatmentFood = treatmentFood.trim().take(200),
            hypoTreatmentCarbsGrams = carbsGrams?.coerceIn(0, 200),
            hypoRecheckReminderScheduled = scheduleRecheck15m
        )
        viewModelScope.launch {
            repository.saveMealLog(entry)
                .onSuccess { key ->
                    GlucoPulseWidgetProvider.requestUpdate(appContext)
                    if (scheduleRecheck15m) {
                        val exact = ReminderScheduler.scheduleHypoRecheckReminder(
                            context = appContext,
                            cloudId = key,
                            userId = currentUserId,
                            eventTimestampMillis = now
                        )
                        if (!exact) _exactAlarmDenied.value = true
                    }
                    _snackbarMessage.value = buildString {
                        append("Ipoglicemia registrata")
                        if (scheduleRecheck15m) append(" • ricontrollo tra 15 min")
                    }
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore salvataggio ipoglicemia."
                }
        }
    }

    fun recordHypoRecheckGlucose(entry: MealLogEntity, glucoseRaw: String) {
        val settings = uiState.value.settings
        val mgDl = BolusCalculator.parseGlucoseInputToMgDl(glucoseRaw, settings.glucoseUnit)
        if (mgDl == null) {
            _snackbarMessage.value = "Valore glicemia ricontrollo non valido."
            return
        }
        viewModelScope.launch {
            repository.recordHypoRecheckGlucose(entry.cloudId, mgDl, System.currentTimeMillis())
                .onSuccess {
                    ReminderScheduler.cancelHypoRecheckReminder(appContext, entry.cloudId)
                    _snackbarMessage.value = "Ricontrollo ipo salvato: ${BolusCalculator.formatGlucose(mgDl, settings.glucoseUnit)}"
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore salvataggio ricontrollo ipo."
                }
        }
    }

    fun saveSafetyAndModePreferences(
        useInsulinPump: Boolean,
        highDoseThresholdUnits: Double,
        antiStackingThresholdUnits: Double,
        enableTwoHourGlucoseReminder: Boolean
    ) {
        val oldSettings = uiState.value.settings
        val newSettings = oldSettings.copy(
            useInsulinPump = useInsulinPump,
            highDoseConfirmationThresholdUnits = highDoseThresholdUnits,
            antiStackingIobThresholdUnits = antiStackingThresholdUnits,
            enableTwoHourGlucoseReminder = enableTwoHourGlucoseReminder
        )
        viewModelScope.launch {
            repository.saveSafetyAndModePreferences(
                useInsulinPump = useInsulinPump,
                highDoseThresholdUnits = highDoseThresholdUnits,
                enableTwoHourGlucoseReminder = enableTwoHourGlucoseReminder,
                antiStackingThresholdUnits = antiStackingThresholdUnits
            ).onSuccess {
                recordParameterDiff(oldSettings, newSettings)
                _snackbarMessage.value = if (useInsulinPump) {
                    "Modalità microinfusore salvata."
                } else {
                    "Preferenze sicurezza e modalità penna salvate."
                }
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Errore salvataggio preferenze."
            }
        }
    }

    fun addCustomExtendedPreset(label: String, immediatePercent: Int, durationHours: Int) {
        val current = uiState.value.settings.extendedBolusPresets
        if (current.size >= ExtendedBolusPresets.MAX_CUSTOM_PRESETS) {
            _snackbarMessage.value = "Hai raggiunto il limite massimo di preimpostazioni personalizzate."
            return
        }
        val preset = ExtendedBolusPreset(
            id = "custom_${System.currentTimeMillis()}",
            label = label.trim().take(40),
            immediatePercent = immediatePercent.coerceIn(0, 100),
            durationHours = durationHours.coerceIn(1, 3),
            isBuiltIn = false
        )
        viewModelScope.launch {
            repository.saveExtendedBolusPresets(current + preset)
                .onSuccess { _snackbarMessage.value = "Preimpostazione \"${preset.label}\" salvata." }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore salvataggio preimpostazione."
                }
        }
    }

    fun deleteCustomExtendedPreset(preset: ExtendedBolusPreset) {
        val updated = uiState.value.settings.extendedBolusPresets.filterNot { it.id == preset.id }
        viewModelScope.launch {
            repository.saveExtendedBolusPresets(updated)
                .onSuccess { _snackbarMessage.value = "Preimpostazione eliminata." }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore eliminazione preimpostazione."
                }
        }
    }

    fun saveFavoriteMeal(meal: FavoriteMeal) {
        val current = uiState.value.favoriteMeals
        val updated = if (current.any { it.id == meal.id }) {
            current.map { if (it.id == meal.id) meal else it }
        } else {
            (current + meal).take(com.example.data.FavoriteMealsCodec.MAX_FAVORITE_MEALS)
        }
        viewModelScope.launch {
            repository.preferences.saveFavoriteMeals(updated)
            _snackbarMessage.value = "Pasto preferito \"${meal.name}\" salvato."
        }
    }

    fun deleteFavoriteMeal(meal: FavoriteMeal) {
        val updated = uiState.value.favoriteMeals.filterNot { it.id == meal.id }
        viewModelScope.launch {
            repository.preferences.saveFavoriteMeals(updated)
            _snackbarMessage.value = "Pasto preferito eliminato."
        }
    }

    private suspend fun recordParameterDiff(oldSettings: TherapySettings, newSettings: TherapySettings) {
        val changes = ParameterChangeTracker.diff(oldSettings, newSettings, System.currentTimeMillis())
        if (changes.isEmpty()) return
        val existing = ParameterChangeCodec.decode(repository.preferences.getParameterHistoryRaw())
        val updated = (changes + existing).take(ParameterChangeCodec.MAX_HISTORY_ENTRIES)
        repository.preferences.saveParameterHistoryRaw(ParameterChangeCodec.encode(updated))
    }

    fun buildBackupJson(): String = BackupManager.exportBackupJson(
        settings = uiState.value.settings,
        logs = uiState.value.mealLogs,
        favoriteMeals = uiState.value.favoriteMeals,
        parameterHistoryRaw = ParameterChangeCodec.encode(uiState.value.parameterHistory)
    )

    fun runAutoBackupNow() {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val payloadJson = buildBackupJson()
            val wrapped = AutoBackupCodec.wrapWithChecksum(payloadJson, now)
            val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val dir = File(appContext.filesDir, "auto_backups").apply { mkdirs() }
                    File(dir, "latest_backup.json").writeText(wrapped, Charsets.UTF_8)
                }
            }
            res.onSuccess {
                repository.preferences.setLastAutoBackupMillis(now)
                _snackbarMessage.value = "Copia automatica locale salvata e verificata (SHA-256)."
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Impossibile creare copia locale."
            }
        }
    }

    suspend fun loadLastAutoBackupPayload(): Result<GlucoPulseBackupPayload> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val file = File(appContext.filesDir, "auto_backups/latest_backup.json")
                require(file.exists()) { "Nessuna copia automatica locale trovata." }
                AutoBackupCodec.parseAndVerify(file.readText(Charsets.UTF_8)).getOrThrow()
            }
        }

    suspend fun generatePdfReport(periodDays: Int): Result<File> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val snap = uiState.value
            val now = System.currentTimeMillis()
            val stats14 = if (snap.sensorReadings.isNotEmpty()) {
                SensorStatisticsEngine.compute(snap.sensorReadings, snap.importedSensorEvents, 14, now)
            } else null
            val stats90 = if (snap.sensorReadings.isNotEmpty()) {
                SensorStatisticsEngine.compute(snap.sensorReadings, snap.importedSensorEvents, 90, now)
            } else null
            val patterns = PatternAnalyzer.analyze(
                sensorReadings = snap.sensorReadings,
                importedEvents = snap.importedSensorEvents,
                mealLogs = snap.mealLogs,
                settings = snap.settings,
                periodDays = periodDays.coerceAtLeast(14),
                nowMillis = now
            )
            val questions = VisitQuestionGenerator.generate(
                patterns = patterns,
                stats14 = stats14,
                stats90 = stats90,
                parameterHistory = snap.parameterHistory
            )
            PdfReportGenerator.generate(
                context = appContext,
                periodDays = periodDays,
                settings = snap.settings,
                logs = snap.mealLogs,
                parameterHistory = snap.parameterHistory,
                sensorReadings = snap.sensorReadings,
                importedEvents = snap.importedSensorEvents,
                visitQuestions = questions
            )
        }

    fun restoreBackup(backup: GlucoPulseBackupPayload) {
        viewModelScope.launch {
            if (backup.favoriteMeals.isNotEmpty()) {
                repository.preferences.saveFavoriteMeals(backup.favoriteMeals)
            }
            if (!backup.parameterHistoryRaw.isNullOrBlank()) {
                repository.preferences.saveParameterHistoryRaw(backup.parameterHistoryRaw)
            }
            repository.restoreBackup(backup)
                .onSuccess { count ->
                    GlucoPulseWidgetProvider.requestUpdate(appContext)
                    _snackbarMessage.value = "Backup ripristinato: $count voci di diario e parametri aggiornati."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore durante il ripristino del backup."
                }
        }
    }

    fun onLibreViewDownloadClicked() {
        val uriStr = libreViewFolderUriFlow.value
        val hasPerm = !uriStr.isNullOrBlank() &&
            LibreViewDownloadHelper.hasPersistedReadPermission(appContext, Uri.parse(uriStr))
        if (hasPerm) {
            _libreViewFlowState.value = LibreViewFlowUiState.GuidedSteps
        } else {
            if (!uriStr.isNullOrBlank()) {
                viewModelScope.launch { repository.preferences.saveLibreViewFolder(null, null) }
            }
            _libreViewFlowState.value = LibreViewFlowUiState.ExplainFolderPermission(openGuideAfterGrant = true)
        }
    }

    fun onLibreViewFolderSelected(uri: Uri?, openGuideAfterGrant: Boolean = true) {
        if (uri == null) {
            _libreViewFlowState.value = LibreViewFlowUiState.PermissionRevokedOrDenied
            return
        }
        val label = LibreViewDownloadHelper.describeTreeUri(uri)
        viewModelScope.launch {
            repository.preferences.saveLibreViewFolder(uri.toString(), label)
            _libreViewFlowState.value = if (openGuideAfterGrant) {
                LibreViewFlowUiState.GuidedSteps
            } else {
                _snackbarMessage.value = "$label configurata per il rilevamento CSV."
                LibreViewFlowUiState.Idle
            }
        }
    }

    fun onRevokeLibreViewFolderPermission(releasePermission: (Uri) -> Unit) {
        val uriStr = libreViewFolderUriFlow.value
        if (!uriStr.isNullOrBlank()) {
            runCatching { releasePermission(Uri.parse(uriStr)) }
        }
        viewModelScope.launch {
            repository.preferences.saveLibreViewFolder(null, null)
            _snackbarMessage.value = "Permesso cartella Download revocato."
        }
    }

    fun onOpenLibreViewInBrowser(): String {
        lastLibreViewBrowserOpenedAtMillis = System.currentTimeMillis()
        pendingLibreViewResumeCheck = true
        _libreViewFlowState.value = LibreViewFlowUiState.Idle
        return LibreViewDownloadHelper.LIBREVIEW_HOME_URL
    }

    fun onAppResumed() {
        _exactAlarmDenied.value = !ReminderScheduler.canScheduleExactAlarms(appContext)
        _isOnline.value = com.example.data.NetworkStatusHelper.isOnline(appContext)
        if (pendingLibreViewResumeCheck) {
            pendingLibreViewResumeCheck = false
            scanLibreViewDownloadFolder()
        }
    }

    fun onRecheckLibreViewFolder() {
        scanLibreViewDownloadFolder()
    }

    private fun scanLibreViewDownloadFolder() {
        val uriStr = libreViewFolderUriFlow.value
        if (uriStr.isNullOrBlank()) {
            _libreViewFlowState.value = LibreViewFlowUiState.PermissionRevokedOrDenied
            return
        }
        val treeUri = Uri.parse(uriStr)
        val openedAt = lastLibreViewBrowserOpenedAtMillis ?: (System.currentTimeMillis() - 15 * 60_000L)
        val lastImported = libreViewLastImportedFileFlow.value

        libreViewScanJob?.cancel()
        _libreViewFlowState.value = LibreViewFlowUiState.ScanningFolder
        libreViewScanJob = viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                LibreViewDownloadHelper.scanDownloadTree(
                    context = appContext,
                    treeUri = treeUri,
                    browserOpenedAtMillis = openedAt,
                    lastImported = lastImported
                )
            }
            when (outcome) {
                LibreViewScanOutcome.FolderNotConfigured,
                LibreViewScanOutcome.PermissionRevoked -> {
                    repository.preferences.saveLibreViewFolder(null, null)
                    _libreViewFlowState.value = LibreViewFlowUiState.PermissionRevokedOrDenied
                }
                LibreViewScanOutcome.NoNewCsvFound -> {
                    _libreViewFlowState.value = LibreViewFlowUiState.NoNewCsvFound
                }
                is LibreViewScanOutcome.SingleCandidate -> {
                    if (outcome.isAlreadyImportedFile) {
                        _libreViewFlowState.value = LibreViewFlowUiState.AlreadyImportedNotice(outcome.candidate)
                    } else {
                        _libreViewFlowState.value = LibreViewFlowUiState.Idle
                        onSelectLibreViewCandidate(outcome.candidate)
                    }
                }
                is LibreViewScanOutcome.MultipleCandidates -> {
                    _libreViewFlowState.value = LibreViewFlowUiState.MultipleCandidatesFound(outcome.candidates)
                }
            }
        }
    }

    fun onSelectLibreViewCandidate(candidate: DiscoveredCsvCandidate) {
        _libreViewFlowState.value = LibreViewFlowUiState.Idle
        startSensorImportPreview(
            uri = Uri.parse(candidate.uriString),
            fileName = candidate.displayName,
            defaultPeriodOverride = SensorImportPeriod.LAST_14_DAYS,
            candidateMetadata = candidate
        )
    }

    fun cancelLibreViewScan() {
        libreViewScanJob?.cancel()
        libreViewScanJob = null
        _libreViewFlowState.value = LibreViewFlowUiState.Idle
    }

    fun dismissLibreViewFlow() {
        _libreViewFlowState.value = LibreViewFlowUiState.Idle
    }

    fun startSensorImportPreview(
        uri: Uri,
        fileName: String,
        defaultPeriodOverride: SensorImportPeriod? = null,
        candidateMetadata: DiscoveredCsvCandidate? = null
    ) {
        sensorImportJob?.cancel()
        _sensorImportState.value = SensorImportUiState.Scanning(linesRead = 0)
        sensorImportJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = appContext.contentResolver.openInputStream(uri)
                        ?: throw SensorImportException(
                            SensorImportDiagnostics(
                                linesRead = 0,
                                reason = "Impossibile aprire il file selezionato."
                            )
                        )
                    stream.use { input ->
                        BufferedReader(InputStreamReader(input, Charsets.UTF_8), 32 * 1024).use { reader ->
                            SensorImportParser.previewStream(
                                reader = reader,
                                referenceNowMillis = System.currentTimeMillis(),
                                onProgress = { lines ->
                                    _sensorImportState.value = SensorImportUiState.Scanning(lines)
                                },
                                isCancelled = { !this@launch.isActive }
                            ).getOrThrow()
                        }
                    }
                }
            }

            result.onSuccess { preview ->
                val defaultLimit = sensorMaxReadingsLimitFlow.value
                val defaultPeriod = defaultPeriodOverride ?: when {
                    preview.countLast14Days > 0 && preview.validCountTotal > defaultLimit ->
                        SensorImportPeriod.LAST_90_DAYS.takeIf { preview.countLast90Days > 0 } ?: SensorImportPeriod.LAST_14_DAYS
                    else -> SensorImportPeriod.ALL
                }
                val availableInPreview = preview.eventCountsAll.filterValues { it > 0 }.keys
                    .ifEmpty { preview.detectedEventTypes }
                _sensorImportState.value = SensorImportUiState.PreviewReady(
                    uriString = uri.toString(),
                    fileName = fileName,
                    preview = preview,
                    selectedPeriod = defaultPeriod,
                    selectedLimit = defaultLimit,
                    selectedEventTypes = availableInPreview,
                    candidateMetadata = candidateMetadata
                )
            }.onFailure { err ->
                if (err is CancellationException) {
                    _sensorImportState.value = SensorImportUiState.Idle
                    _snackbarMessage.value = "Analisi file sensore annullata."
                } else {
                    val diag = (err as? SensorImportException)?.diagnostics
                        ?: SensorImportDiagnostics(
                            linesRead = 0,
                            reason = err.localizedMessage ?: "Errore durante la lettura del file sensore."
                        )
                    _sensorImportState.value = SensorImportUiState.Error(diag)
                }
            }
        }
    }

    fun updateSensorImportPeriod(period: SensorImportPeriod) {
        val current = _sensorImportState.value as? SensorImportUiState.PreviewReady ?: return
        _sensorImportState.value = current.copy(selectedPeriod = period)
    }

    fun updateSensorImportLimit(limit: Int) {
        val safe = limit.coerceIn(500, SensorImportParser.MAX_CONFIGURABLE_READINGS)
        val current = _sensorImportState.value as? SensorImportUiState.PreviewReady ?: return
        _sensorImportState.value = current.copy(selectedLimit = safe)
    }

    fun toggleSensorImportEventType(type: ImportedEventType) {
        val current = _sensorImportState.value as? SensorImportUiState.PreviewReady ?: return
        val updated = if (type in current.selectedEventTypes) {
            current.selectedEventTypes - type
        } else {
            current.selectedEventTypes + type
        }
        _sensorImportState.value = current.copy(selectedEventTypes = updated)
    }

    fun confirmSensorImport() {
        val ready = _sensorImportState.value as? SensorImportUiState.PreviewReady ?: return
        if (ready.selectedEventTypes.isEmpty()) {
            _snackbarMessage.value = "Seleziona almeno un tipo di dato da importare."
            return
        }
        val uri = runCatching { Uri.parse(ready.uriString) }.getOrNull() ?: return
        val period = ready.selectedPeriod
        val limit = ready.selectedLimit
        val selectedTypes = ready.selectedEventTypes
        val maxTs = ready.preview.lastTimestampMillis
        val now = System.currentTimeMillis()
        val anchorMillis = if (maxTs != null) {
            SensorImportParser.chooseAnchorMillis(maxTs, now)
        } else {
            now
        }

        sensorImportJob?.cancel()
        _sensorImportState.value = SensorImportUiState.Importing(linesRead = 0)
        sensorImportJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = appContext.contentResolver.openInputStream(uri)
                        ?: throw SensorImportException(
                            SensorImportDiagnostics(
                                linesRead = 0,
                                reason = "Impossibile riaprire il file selezionato per l'importazione."
                            )
                        )
                    stream.use { input ->
                        BufferedReader(InputStreamReader(input, Charsets.UTF_8), 32 * 1024).use { reader ->
                            SensorImportParser.parseStream(
                                reader = reader,
                                period = period,
                                maxStoredReadings = limit,
                                referenceNowMillis = anchorMillis,
                                selectedEventTypes = selectedTypes,
                                onProgress = { lines ->
                                    _sensorImportState.value = SensorImportUiState.Importing(lines)
                                },
                                isCancelled = { !this@launch.isActive }
                            ).getOrThrow()
                        }
                    }
                }
            }

            result.onSuccess { importRes ->
                repository.preferences.saveSensorMaxReadingsLimit(limit)

                var addedReadings = 0
                var existingReadingsIgnored = 0
                var trimmedReadings = importRes.diagnostics.trimmedByLimitRows
                if (ImportedEventType.GLUCOSE_SENSOR in selectedTypes && importRes.readings.isNotEmpty()) {
                    val existing = sensorReadingsStore.readings.value
                    val mergeRes = SensorImportParser.mergeReadingsByTimestamp(
                        existing = existing,
                        incoming = importRes.readings,
                        maxReadings = limit
                    )
                    sensorReadingsStore.saveReadings(mergeRes.readings, limit)
                    addedReadings = mergeRes.newlyAddedCount
                    existingReadingsIgnored = mergeRes.alreadyPresentCount
                    trimmedReadings += mergeRes.trimmedCount
                }

                var addedEvents = 0
                var existingEventsIgnored = 0
                if (importRes.importedEvents.isNotEmpty()) {
                    val eventMerge = SensorEventCodec.mergeEvents(
                        existing = sensorEventsStore.events.value,
                        incoming = importRes.importedEvents
                    )
                    sensorEventsStore.saveEvents(eventMerge.events)
                    addedEvents = eventMerge.newlyAddedCount
                    existingEventsIgnored = eventMerge.alreadyPresentCount
                }

                ready.candidateMetadata?.let { meta ->
                    repository.preferences.saveLibreViewLastImportedFile(
                        LastImportedSensorFile(
                            fileName = meta.displayName,
                            sizeBytes = meta.sizeBytes,
                            lastModifiedMillis = meta.lastModifiedMillis,
                            importedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
                _sensorImportState.value = SensorImportUiState.Idle
                val numFmt = NumberFormat.getIntegerInstance(Locale.ITALY)
                val totalAdded = addedReadings + addedEvents
                val totalIgnored = existingReadingsIgnored + existingEventsIgnored
                val msg = buildString {
                    if (totalAdded == 0 && totalIgnored > 0) {
                        append("Nessun nuovo dato aggiunto: tutti i ${numFmt.format(totalIgnored)} elementi erano già presenti (nessun duplicato).")
                    } else {
                        append("Importati (${period.labelIt}): ")
                        val parts = buildList {
                            if (addedReadings > 0) add("${numFmt.format(addedReadings)} letture glucosio")
                            if (addedEvents > 0) add("${numFmt.format(addedEvents)} eventi")
                        }
                        append(if (parts.isEmpty()) "0 elementi" else parts.joinToString(" e "))
                        if (totalIgnored > 0) {
                            append(" • ${numFmt.format(totalIgnored)} duplicati ignorati")
                        }
                        if (importRes.convertedFromMmol) {
                            append(" • convertiti da mmol/L (× 18,018)")
                        }
                        if (trimmedReadings > 0) {
                            append(" • glucosio limitato alle ${numFmt.format(limit)} recenti")
                        }
                        append(".")
                    }
                }
                _snackbarMessage.value = msg
                checkAndNotifyNewPatternTip()
            }.onFailure { err ->
                if (err is CancellationException) {
                    _sensorImportState.value = SensorImportUiState.Idle
                    _snackbarMessage.value = "Importazione annullata dall'utente."
                } else {
                    val diag = (err as? SensorImportException)?.diagnostics
                        ?: SensorImportDiagnostics(
                            linesRead = 0,
                            reason = err.localizedMessage ?: "Errore durante l'importazione del file sensore."
                        )
                    _sensorImportState.value = SensorImportUiState.Error(diag)
                }
            }
        }
    }

    fun cancelSensorImport() {
        sensorImportJob?.cancel()
        sensorImportJob = null
        _sensorImportState.value = SensorImportUiState.Idle
    }

    fun dismissSensorImportDialog() {
        _sensorImportState.value = SensorImportUiState.Idle
    }

    fun importSensorFileContent(rawContent: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                SensorImportParser.parseFileContent(rawContent)
            }
            res.onSuccess { readings ->
                val limit = sensorMaxReadingsLimitFlow.value
                sensorReadingsStore.saveReadings(readings, limit)
                _snackbarMessage.value = "Importate ${readings.size} letture dal file sensore."
            }.onFailure { err ->
                val diag = (err as? SensorImportException)?.diagnostics
                    ?: SensorImportDiagnostics(
                        linesRead = 0,
                        reason = err.localizedMessage ?: "File sensore non valido."
                    )
                _sensorImportState.value = SensorImportUiState.Error(diag)
            }
        }
    }

    fun clearSensorReadings() {
        viewModelScope.launch {
            sensorReadingsStore.clear()
            sensorEventsStore.clear()
            _snackbarMessage.value = "Dati ed eventi storici del sensore rimossi."
        }
    }

    fun toggleFavoriteAdviceCard(cardId: String) {
        viewModelScope.launch {
            repository.preferences.toggleFavoriteAdviceCard(cardId)
        }
    }

    fun setAdviceContextualAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setAdviceContextualAlertsEnabled(enabled)
        }
    }

    fun toggleMutedAdviceCategory(category: PatternCategory) {
        viewModelScope.launch {
            repository.preferences.toggleMutedAdviceCategory(category)
        }
    }

    fun checkAndNotifyNewPatternTip() {
        viewModelScope.launch {
            val snap = uiState.value
            if (!snap.advicePreferences.contextualAlertsEnabled) return@launch
            val patterns = withContext(Dispatchers.Default) {
                PatternAnalyzer.analyze(
                    sensorReadings = snap.sensorReadings,
                    importedEvents = snap.importedSensorEvents,
                    mealLogs = snap.mealLogs,
                    settings = snap.settings,
                    periodDays = 14
                )
            }
            val nextTip = AdviceEngine.selectNextUnnotifiedTip(patterns, snap.advicePreferences) ?: return@launch
            ReminderScheduler.showContextualAdviceNotification(
                context = appContext,
                signature = nextTip.signature,
                title = "Osservazione: ${nextTip.categoryLabel}",
                message = nextTip.prudentMessage
            )
            repository.preferences.markAdviceSignatureNotified(nextTip.signature)
        }
    }

    fun saveDeviceReminderConfig(config: DeviceReminderConfig) {
        viewModelScope.launch {
            repository.preferences.saveDeviceReminderConfig(config)
            ReminderScheduler.rescheduleDeviceReminders(appContext, config)
        }
    }

    fun markSensorReplacedNow() {
        viewModelScope.launch {
            val updated = DeviceReminderPlanner.markSensorReplaced(uiState.value.deviceReminderConfig)
            repository.preferences.saveDeviceReminderConfig(updated)
            ReminderScheduler.cancelDeviceNotification(appContext, com.example.data.DeviceReminderKind.SENSOR_EXPIRY)
            ReminderScheduler.rescheduleDeviceReminders(appContext, updated)
            _snackbarMessage.value = "Sostituzione sensore registrata: nuovo promemoria programmato."
        }
    }

    fun markSiteReplacedNow() {
        viewModelScope.launch {
            val updated = DeviceReminderPlanner.markSiteReplaced(uiState.value.deviceReminderConfig)
            repository.preferences.saveDeviceReminderConfig(updated)
            ReminderScheduler.cancelDeviceNotification(appContext, com.example.data.DeviceReminderKind.NEEDLE_OR_SITE_CHANGE)
            ReminderScheduler.rescheduleDeviceReminders(appContext, updated)
            _snackbarMessage.value = "Cambio ago/set registrato: nuovo promemoria programmato."
        }
    }

    fun saveEmergencyCardData(card: EmergencyCardData) {
        viewModelScope.launch {
            repository.preferences.saveEmergencyCardData(card)
            _snackbarMessage.value = "Scheda di emergenza salvata localmente."
        }
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }
}
