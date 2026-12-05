package com.example.notification

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.LibrePulseApplication
import com.example.libre.LibreLocalBroadcastReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class GlucoseMonitorService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_MONITOR_SERVICE"
        const val ACTION_STOP = "com.example.action.STOP_MONITOR_SERVICE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, GlucoseMonitorService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GlucoseMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickerJob: Job? = null
    private var dynamicReceiver: LibreLocalBroadcastReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = true
        registerLocalBroadcasts()
        startForegroundWithSafeType()
        startRelativeTimeTicker()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            GlucoseNotificationManager.ACTION_SILENCE -> {
                val app = application as LibrePulseApplication
                serviceScope.launch {
                    app.repository.preferences.silenceAlertsForMinutes(30)
                    app.repository.refreshNotificationNow()
                }
            }
            GlucoseNotificationManager.ACTION_REFRESH, ACTION_START, null -> {
                startForegroundWithSafeType()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        tickerJob?.cancel()
        unregisterLocalBroadcasts()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundWithSafeType() {
        val app = application as LibrePulseApplication
        serviceScope.launch {
            val latest = app.database.glucoseDao().getLatestSync()
            val settings = app.preferences.getCurrentSettings()
            val notification = app.notificationManager.buildLiveNotification(latest, settings)

            launch(Dispatchers.Main) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val hasBtConnect = ContextCompat.checkSelfPermission(
                        this@GlucoseMonitorService,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                    val fgsType = if (hasBtConnect) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    }
                    startForeground(
                        GlucoseNotificationManager.LIVE_NOTIFICATION_ID,
                        notification,
                        fgsType
                    )
                } else {
                    startForeground(GlucoseNotificationManager.LIVE_NOTIFICATION_ID, notification)
                }
            }
        }
    }

    private fun startRelativeTimeTicker() {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            while (isActive) {
                delay(60_000L)
                val app = application as LibrePulseApplication
                app.repository.refreshNotificationNow()
            }
        }
    }

    private fun registerLocalBroadcasts() {
        if (dynamicReceiver != null) return
        val receiver = LibreLocalBroadcastReceiver()
        val filter = IntentFilter().apply {
            addAction(LibreLocalBroadcastReceiver.ACTION_LIBRELINK_INTEGRATION)
            addAction(LibreLocalBroadcastReceiver.ACTION_XDRIP_ESTIMATE)
            addAction(LibreLocalBroadcastReceiver.ACTION_GLUCODATA)
            addAction(LibreLocalBroadcastReceiver.ACTION_FREESTYLE_UPDATE)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        dynamicReceiver = receiver
    }

    private fun unregisterLocalBroadcasts() {
        dynamicReceiver?.let {
            runCatching { unregisterReceiver(it) }
        }
        dynamicReceiver = null
    }
}
