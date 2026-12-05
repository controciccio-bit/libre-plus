package com.example.ui

import android.app.Application
import android.content.Context
import android.nfc.NfcAdapter
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.LibrePulseApplication
import com.example.data.GlucoseReadingEntity
import com.example.data.GlucoseUnit
import com.example.data.ReadingSource
import com.example.data.UserSettings
import com.example.libre.DiscoveredBleSensor
import com.example.libre.InstalledLibreApp
import com.example.libre.InstalledLibreDetector
import com.example.libre.LibreLinkUpCredentialsStore
import com.example.libre.LibreLinkUpSyncWorker
import com.example.libre.LibreNotificationListenerService
import com.example.libre.LluCredentials
import com.example.libre.NfcScanResult
import com.example.notification.GlucoseMonitorService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val latestReading: GlucoseReadingEntity? = null,
    val readings: List<GlucoseReadingEntity> = emptyList(),
    val settings: UserSettings = UserSettings(),
    val lluCredentials: LluCredentials = LluCredentials(),
    val isServiceRunning: Boolean = false,
    val isListenerConnected: Boolean = false,
    val detectedLibreNotification: Boolean = false,
    val installedLibreApp: InstalledLibreApp? = null,
    val hasNotificationPermission: Boolean = false,
    val hasListenerPermission: Boolean = false,
    val hasBlePermissions: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val isNfcAvailable: Boolean = false,
    val isNfcEnabled: Boolean = false,
    val lastNfcResult: NfcScanResult? = null,
    val bleDevices: List<DiscoveredBleSensor> = emptyList(),
    val isBleScanning: Boolean = false,
    val bleError: String? = null,
    val selectedChartRangeHours: Int = 6,
    val snackbarMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as LibrePulseApplication
    private val repository = app.repository
    private val bleScanner = app.bleScanner
    private val notificationManager = app.notificationManager
    private val lluStore = LibreLinkUpCredentialsStore(application)

    private val _permissionSnapshot = MutableStateFlow(readSystemSnapshot(application))
    private val _lastNfcResult = MutableStateFlow<NfcScanResult?>(null)
    private val _selectedChartRangeHours = MutableStateFlow(6)
    private val _snackbarMessage = MutableStateFlow<String?>(null)

    private data class SystemSnapshot(
        val hasNotificationPermission: Boolean,
        val hasListenerPermission: Boolean,
        val hasBlePermissions: Boolean,
        val isBluetoothEnabled: Boolean,
        val isNfcAvailable: Boolean,
        val isNfcEnabled: Boolean,
        val installedLibreApp: InstalledLibreApp?
    )

    private fun readSystemSnapshot(context: Context): SystemSnapshot {
        val nfcAdapter = NfcAdapter.getDefaultAdapter(context)
        return SystemSnapshot(
            hasNotificationPermission = notificationManager.hasNotificationPermission(),
            hasListenerPermission = LibreNotificationListenerService.isPermissionGranted(context),
            hasBlePermissions = bleScanner.hasBlePermissions(),
            isBluetoothEnabled = bleScanner.isBluetoothEnabled(),
            isNfcAvailable = nfcAdapter != null,
            isNfcEnabled = nfcAdapter?.isEnabled == true,
            installedLibreApp = InstalledLibreDetector.findInstalledLibreApp(context)
        )
    }

    private val baseDataFlow = combine(
        repository.latestReading,
        repository.recentReadings,
        repository.settings,
        lluStore.credentialsFlow
    ) { latest, readings, settings, llu ->
        QuadData(latest, readings, settings, llu)
    }

    private val sensorStateFlow = combine(
        LibreNotificationListenerService.isConnected,
        LibreNotificationListenerService.detectedLibreActive,
        _permissionSnapshot,
        _lastNfcResult,
        _selectedChartRangeHours
    ) { listenerConnected, libreNotifActive, perms, nfcResult, chartHours ->
        SensorData(listenerConnected, libreNotifActive, perms, nfcResult, chartHours)
    }

    private val bleStateFlow = combine(
        bleScanner.discoveredDevices,
        bleScanner.isScanning,
        bleScanner.scanError,
        _snackbarMessage
    ) { devices, scanning, error, snackbar ->
        BleAndUiData(devices, scanning, error, snackbar)
    }

    val uiState: StateFlow<MainUiState> = combine(
        baseDataFlow,
        sensorStateFlow,
        bleStateFlow,
        GlucoseMonitorService.isRunning
    ) { base, sensor, ble, serviceRunning ->
        MainUiState(
            latestReading = base.latest,
            readings = base.readings,
            settings = base.settings,
            lluCredentials = base.llu,
            isServiceRunning = serviceRunning,
            isListenerConnected = sensor.listenerConnected,
            detectedLibreNotification = sensor.libreNotifActive,
            installedLibreApp = sensor.perms.installedLibreApp,
            hasNotificationPermission = sensor.perms.hasNotificationPermission,
            hasListenerPermission = sensor.perms.hasListenerPermission,
            hasBlePermissions = sensor.perms.hasBlePermissions,
            isBluetoothEnabled = sensor.perms.isBluetoothEnabled,
            isNfcAvailable = sensor.perms.isNfcAvailable,
            isNfcEnabled = sensor.perms.isNfcEnabled,
            lastNfcResult = sensor.nfcResult,
            bleDevices = ble.devices,
            isBleScanning = ble.scanning,
            bleError = ble.error,
            selectedChartRangeHours = sensor.chartHours,
            snackbarMessage = ble.snackbar
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState()
    )

    init {
        viewModelScope.launch {
            val creds = lluStore.getCredentials()
            if (creds.enabled && creds.email.isNotBlank()) {
                LibreLinkUpSyncWorker.schedule(app)
            }
        }
    }

    fun refreshSystemStatus() {
        _permissionSnapshot.value = readSystemSnapshot(app)
        LibreNotificationListenerService.scanActiveNotificationsNow()
        viewModelScope.launch {
            val settings = repository.preferences.getCurrentSettings()
            if (settings.persistentNotificationEnabled &&
                notificationManager.hasNotificationPermission() &&
                !GlucoseMonitorService.isRunning.value
            ) {
                GlucoseMonitorService.start(app)
            }
        }
    }

    fun openInstalledLibreApp() {
        val pkg = _permissionSnapshot.value.installedLibreApp?.packageName ?: return
        if (!InstalledLibreDetector.launchApp(app, pkg)) {
            _snackbarMessage.value = "Impossibile aprire FreeStyle LibreLink."
        }
    }

    fun saveLluCredentials(email: String, pass: String, region: String, enabled: Boolean) {
        viewModelScope.launch {
            lluStore.saveCredentials(email, pass, region, enabled)
            if (enabled) {
                LibreLinkUpSyncWorker.schedule(app)
                _snackbarMessage.value = "LibreLinkUp attivato: sincronizzazione ogni 1 minuto."
                testLluSync()
            } else {
                _snackbarMessage.value = "LibreLinkUp disattivato."
            }
        }
    }

    fun testLluSync() {
        viewModelScope.launch {
            _snackbarMessage.value = "Connessione a LibreLinkUp in corso..."
            val success = LibreLinkUpSyncWorker.pollNow(app)
            if (success) {
                _snackbarMessage.value = "Sincronizzazione LibreLinkUp riuscita!"
            } else {
                _snackbarMessage.value = "Errore di connessione a LibreLinkUp. Verifica email e password."
            }
        }
    }

    fun setServiceActive(enable: Boolean) {
        viewModelScope.launch {
            repository.preferences.setPersistentNotificationEnabled(enable)
            if (enable) {
                if (notificationManager.hasNotificationPermission()) {
                    GlucoseMonitorService.start(app)
                    _snackbarMessage.value = "Notifica attiva su schermo bloccato e sbloccato."
                } else {
                    _snackbarMessage.value = "Concedi prima il permesso per le notifiche."
                }
            } else {
                GlucoseMonitorService.stop(app)
                notificationManager.cancelLiveNotification()
                _snackbarMessage.value = "Notifica disattivata."
            }
        }
    }

    fun refreshNotificationNow() {
        LibreNotificationListenerService.scanActiveNotificationsNow()
        viewModelScope.launch {
            if (!notificationManager.hasNotificationPermission()) {
                _snackbarMessage.value = "Attiva il permesso notifiche."
                return@launch
            }
            if (!GlucoseMonitorService.isRunning.value) {
                GlucoseMonitorService.start(app)
            } else {
                repository.refreshNotificationNow()
            }
            _snackbarMessage.value = "Notifica aggiornata."
        }
    }

    fun handleNfcResult(result: NfcScanResult) {
        _lastNfcResult.value = result
        when (result) {
            is NfcScanResult.LibreReadingSuccess -> {
                if (result.decodedGlucoseMgDl != null) {
                    viewModelScope.launch {
                        repository.recordReading(
                            valueMgDl = result.decodedGlucoseMgDl,
                            trendArrow = result.trendArrow,
                            source = ReadingSource.NFC_SENSOR,
                            sensorSerial = result.uidHex,
                            rawNote = null,
                            forceInsert = true
                        )
                    }
                    _snackbarMessage.value =
                        "Sensore letto: ${result.decodedGlucoseMgDl} mg/dL ${result.trendArrow.symbol}"
                } else if (result.isEncryptedLibre2) {
                    val days = result.sensorAgeMinutes / (60 * 24)
                    _snackbarMessage.value =
                        "Sensore FreeStyle Libre 2 rilevato (${result.sensorStateLabel}, ${days}g)."
                } else {
                    _snackbarMessage.value = "Sensore rilevato (${result.sensorStateLabel})."
                }
            }
            is NfcScanResult.Error -> {
                _snackbarMessage.value = result.message
            }
        }
    }

    fun startBleScan() {
        bleScanner.startScan()
    }

    fun stopBleScan() {
        bleScanner.stopScan()
    }

    fun setChartRangeHours(hours: Int) {
        _selectedChartRangeHours.value = hours
    }

    fun setUnit(unit: GlucoseUnit) {
        viewModelScope.launch {
            repository.preferences.setUnit(unit)
            repository.refreshNotificationNow()
        }
    }

    fun setThresholds(lowMgDl: Int, highMgDl: Int) {
        viewModelScope.launch {
            repository.preferences.setThresholds(lowMgDl, highMgDl)
            repository.refreshNotificationNow()
        }
    }

    fun setPublicLockscreenEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setPublicLockscreenEnabled(enabled)
            repository.refreshNotificationNow()
        }
    }

    fun setAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setAlertsEnabled(enabled)
        }
    }

    fun setDynamicStatusBarIcon(enabled: Boolean) {
        viewModelScope.launch {
            repository.preferences.setDynamicStatusBarIcon(enabled)
            repository.refreshNotificationNow()
        }
    }

    fun silenceAlertsFor30Minutes() {
        viewModelScope.launch {
            repository.preferences.silenceAlertsForMinutes(30)
            _snackbarMessage.value = "Allarmi silenziati per 30 minuti."
        }
    }

    fun deleteReading(id: Long) {
        viewModelScope.launch {
            repository.deleteReading(id)
        }
    }

    fun clearAllReadings() {
        viewModelScope.launch {
            repository.clearAllReadings()
            _snackbarMessage.value = "Storico cancellato."
        }
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    private data class QuadData(
        val latest: GlucoseReadingEntity?,
        val readings: List<GlucoseReadingEntity>,
        val settings: UserSettings,
        val llu: LluCredentials
    )

    private data class SensorData(
        val listenerConnected: Boolean,
        val libreNotifActive: Boolean,
        val perms: SystemSnapshot,
        val nfcResult: NfcScanResult?,
        val chartHours: Int
    )

    private data class BleAndUiData(
        val devices: List<DiscoveredBleSensor>,
        val scanning: Boolean,
        val error: String?,
        val snackbar: String?
    )
}
