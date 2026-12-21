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
import com.example.data.BackupManager
import com.example.data.BolusCalculator
import com.example.data.BolusDeliveryMode
import com.example.data.CarbRatioSchedule
import com.example.data.DoseCategory
import com.example.data.ExtendedBolusPreset
import com.example.data.ExtendedBolusPresets
import com.example.data.ExtendedBolusSplit
import com.example.data.GlucoPulseBackupPayload
import com.example.data.GlucoPulseRepository
import com.example.data.GlucoseUnit
import com.example.data.MealLogEntity
import com.example.data.PenRoundingStep
import com.example.data.SecondPartAction
import com.example.data.SecondPartOutcomeHelper
import com.example.data.SecondPartStatus
import com.example.data.TherapySettings
import com.example.notifications.ReminderScheduler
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
        ReminderScheduler.ensureChannels(appContext)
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
                val friendlyMessage = e.localizedMessage ?: "Errore durante l'analisi AI del pasto."
                _analysisState.value = MealAnalysisUiState.Error(friendlyMessage)
            }
        }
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
        scheduleTwoHourReminder: Boolean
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
            twoHourReminderScheduled = scheduleTwoHourReminder
        )

        viewModelScope.launch {
            repository.saveMealLog(entity)
                .onSuccess { cloudId ->
                    // Schedule local notifications cleanly when needed
                    if (isExt && deliveryMode == BolusDeliveryMode.PEN) {
                        ReminderScheduler.scheduleSecondPartReminder(
                            context = appContext,
                            cloudId = cloudId,
                            userId = currentUserId,
                            mealTitle = title,
                            extendedUnits = extendedSplit!!.extendedUnits,
                            triggerAtMillis = extendedSplit.scheduledSecondPartAtMillis
                        )
                    }
                    if (scheduleTwoHourReminder) {
                        ReminderScheduler.scheduleTwoHourGlucoseReminder(
                            context = appContext,
                            cloudId = cloudId,
                            userId = currentUserId,
                            mealTitle = title,
                            mealTimestampMillis = nowMillis
                        )
                    }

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

    fun recordSecondPartOutcome(entry: MealLogEntity, action: SecondPartAction) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            repository.recordSecondPartOutcome(entry, action, now)
                .onSuccess { updated ->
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
        postMealGlucose2hRaw: String = ""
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
                    postMealGlucose2hAtMillis = post2hAt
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
        ReminderScheduler.cancelSecondPartReminder(appContext, entry.cloudId)
        ReminderScheduler.cancelTwoHourGlucoseReminder(appContext, entry.cloudId)
        viewModelScope.launch {
            repository.deleteLog(entry)
                .onSuccess { _snackbarMessage.value = "Voce eliminata." }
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
                .onSuccess { _snackbarMessage.value = "Diario svuotato." }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore durante lo svuotamento del diario."
                }
        }
    }

    fun setInsulinDurationHours(hours: Int) {
        viewModelScope.launch {
            repository.setInsulinDurationHours(hours)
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
                _snackbarMessage.value = err.localizedMessage ?: "Errore salvataggio parametri nel cloud."
            }
        }
    }

    fun saveSafetyAndModePreferences(
        useInsulinPump: Boolean,
        highDoseThresholdUnits: Double,
        enableTwoHourGlucoseReminder: Boolean
    ) {
        viewModelScope.launch {
            repository.saveSafetyAndModePreferences(
                useInsulinPump = useInsulinPump,
                highDoseThresholdUnits = highDoseThresholdUnits,
                enableTwoHourGlucoseReminder = enableTwoHourGlucoseReminder
            ).onSuccess {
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

    fun buildBackupJson(): String = BackupManager.exportBackupJson(
        settings = uiState.value.settings,
        logs = uiState.value.mealLogs
    )

    fun restoreBackup(backup: GlucoPulseBackupPayload) {
        viewModelScope.launch {
            repository.restoreBackup(backup)
                .onSuccess { count ->
                    _snackbarMessage.value = "Backup ripristinato: $count voci di diario e parametri aggiornati."
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Errore durante il ripristino del backup."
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
