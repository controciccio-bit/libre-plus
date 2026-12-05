package com.example.libre

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.example.LibrePulseApplication
import com.example.data.ReadingSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LibreNotificationListenerService : NotificationListenerService() {

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _detectedLibreActive = MutableStateFlow(false)
        val detectedLibreActive: StateFlow<Boolean> = _detectedLibreActive.asStateFlow()

        @Volatile
        private var activeInstance: LibreNotificationListenerService? = null

        fun isPermissionGranted(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val component = ComponentName(context, LibreNotificationListenerService::class.java)
            return flat.split(':').any {
                ComponentName.unflattenFromString(it) == component
            }
        }

        fun scanActiveNotificationsNow() {
            activeInstance?.scanAllActive()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onListenerConnected() {
        super.onListenerConnected()
        activeInstance = this
        _isConnected.value = true
        scanAllActive()
    }

    override fun onListenerDisconnected() {
        if (activeInstance === this) {
            activeInstance = null
        }
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (sbn != null) {
            processStatusBarNotification(sbn)
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        _isConnected.value = false
        scope.cancel()
        super.onDestroy()
    }

    private fun scanAllActive() {
        runCatching {
            val list = activeNotifications ?: return
            _detectedLibreActive.value = list.any {
                it.packageName != packageName &&
                    LibreNotificationParser.isMonitoredPackage(it.packageName)
            }
            list.forEach { processStatusBarNotification(it) }
        }
    }

    private fun processStatusBarNotification(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val app = application as? LibrePulseApplication ?: return
        scope.launch {
            val settings = app.preferences.getCurrentSettings()
            if (!LibreNotificationParser.isMonitoredPackage(pkg, settings.monitoredPackagePrefixes)) {
                return@launch
            }

            _detectedLibreActive.value = true

            val notification = sbn.notification ?: return@launch
            val extras = notification.extras

            val standardTexts = mutableListOf<CharSequence?>()
            standardTexts += extras.getCharSequence(Notification.EXTRA_TITLE)
            standardTexts += extras.getCharSequence(Notification.EXTRA_TEXT)
            standardTexts += extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            standardTexts += extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
            standardTexts += extras.getCharSequence(Notification.EXTRA_INFO_TEXT)
            standardTexts += extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)
            standardTexts += notification.tickerText
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.let { lines ->
                standardTexts.addAll(lines)
            }

            @Suppress("DEPRECATION")
            val remoteTexts = buildList {
                addAll(extractRemoteViewsTexts(notification.contentView))
                addAll(extractRemoteViewsTexts(notification.bigContentView))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    addAll(extractRemoteViewsTexts(notification.headsUpContentView))
                }
            }

            val allParts = (standardTexts + remoteTexts).distinct()
            val parsed = LibreNotificationParser.parseNotificationText(*allParts.toTypedArray())

            if (parsed != null) {
                app.repository.recordReading(
                    valueMgDl = parsed.valueMgDl,
                    trendArrow = parsed.trendArrow,
                    source = ReadingSource.LIBRELINK_NOTIFICATION,
                    rawNote = null,
                    timestampMillis = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
            }
        }
    }

    private fun extractRemoteViewsTexts(remoteViews: RemoteViews?): List<String> {
        if (remoteViews == null) return emptyList()
        return runCatching {
            val container = FrameLayout(this)
            val inflated = remoteViews.apply(this, container)
            val collected = mutableListOf<String>()
            collectTextsFromViewTree(inflated, collected)
            collected
        }.getOrDefault(emptyList())
    }

    private fun collectTextsFromViewTree(view: View, out: MutableList<String>) {
        if (view is TextView) {
            view.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        }
        view.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectTextsFromViewTree(view.getChildAt(i), out)
            }
        }
    }
}
