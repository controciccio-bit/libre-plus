package com.example.libre

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class DiscoveredBleSensor(
    val name: String,
    val address: String,
    val rssi: Int,
    val isAbbottLibre: Boolean,
    val lastSeenMillis: Long = System.currentTimeMillis()
)

class LibreBleScanner(private val context: Context) {

    companion object {
        val ABBOTT_SERVICE_UUID: UUID = UUID.fromString("0000fde3-0000-1000-8000-00805f9b34fb")
        private val ABBOTT_MAC_PREFIXES = listOf("C4:64:E3", "80:6F:B0", "F4:5E:AB", "D0:39:72")
    }

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<DiscoveredBleSensor>>(emptyList())
    val discoveredDevices: StateFlow<List<DiscoveredBleSensor>> = _discoveredDevices.asStateFlow()

    private val _scanError = MutableStateFlow<String?>(null)
    val scanError: StateFlow<String?> = _scanError.asStateFlow()

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device: BluetoothDevice = result.device ?: return
            val rawName = runCatching { device.name }.getOrNull()
                ?: result.scanRecord?.deviceName
            val serviceUuids = result.scanRecord?.serviceUuids.orEmpty()
            val hasAbbottService = serviceUuids.any { it == ParcelUuid(ABBOTT_SERVICE_UUID) }
            val hasAbbottMac = ABBOTT_MAC_PREFIXES.any {
                device.address.uppercase().startsWith(it)
            }
            val isAbbottName = rawName != null && (
                rawName.contains("ABBOTT", ignoreCase = true) ||
                    rawName.contains("LIBRE", ignoreCase = true) ||
                    rawName.contains("FSL", ignoreCase = true)
                )

            val isAbbott = hasAbbottService || isAbbottName || hasAbbottMac
            if (!isAbbott && rawName.isNullOrBlank()) return

            val displayName = when {
                !rawName.isNullOrBlank() -> rawName
                isAbbott -> "Sensore FreeStyle Libre"
                else -> return
            }

            val entry = DiscoveredBleSensor(
                name = displayName,
                address = device.address,
                rssi = result.rssi,
                isAbbottLibre = isAbbott,
                lastSeenMillis = System.currentTimeMillis()
            )
            val current = _discoveredDevices.value.toMutableList()
            val idx = current.indexOfFirst { it.address == entry.address }
            if (idx >= 0) {
                current[idx] = entry
            } else {
                current.add(entry)
            }
            _discoveredDevices.value = current.sortedWith(
                compareByDescending<DiscoveredBleSensor> { it.isAbbottLibre }
                    .thenByDescending { it.rssi }
            )
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            _scanError.value = "Impossibile avviare la ricerca Bluetooth ($errorCode)."
        }
    }

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.BLUETOOTH_CONNECT
                ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan() {
        _scanError.value = null
        val adapter = bluetoothAdapter
        if (adapter == null) {
            _scanError.value = "Bluetooth non supportato su questo dispositivo."
            return
        }
        if (!adapter.isEnabled) {
            _scanError.value = "Attiva il Bluetooth per cercare il sensore."
            return
        }
        if (!hasBlePermissions()) {
            _scanError.value = "Concedi i permessi Bluetooth per cercare il sensore."
            return
        }
        if (_isScanning.value) return

        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _scanError.value = "Ricerca Bluetooth non disponibile."
            return
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        runCatching {
            _discoveredDevices.value = emptyList()
            scanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
        }.onFailure {
            _isScanning.value = false
            _scanError.value = "Impossibile avviare la ricerca Bluetooth."
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        if (!_isScanning.value) return
        if (hasBlePermissions()) {
            runCatching { bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        }
        _isScanning.value = false
    }
}
