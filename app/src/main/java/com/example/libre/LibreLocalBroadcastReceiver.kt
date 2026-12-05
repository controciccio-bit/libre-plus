package com.example.libre

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.LibrePulseApplication
import com.example.data.ReadingSource
import com.example.data.TrendArrow
import com.example.notification.GlucoseMonitorService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class LibreLocalBroadcastReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_LIBRELINK_INTEGRATION =
            "com.librelink.app.ThirdPartyIntegration.GLUCOSE_READING"
        const val ACTION_XDRIP_ESTIMATE = "com.eveningoutpost.dexdrip.BgEstimate"
        const val ACTION_GLUCODATA = "glucodata.glucodatahandler.DATA"
        const val ACTION_FREESTYLE_UPDATE = "com.freestylelibre.app.GLUCOSE_UPDATE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val extras = intent.extras ?: return
        val app = context.applicationContext as? LibrePulseApplication ?: return

        val rawDouble = sequenceOf(
            "glucose",
            "glucoseValue",
            "value",
            "mgdl",
            "com.eveningoutpost.dexdrip.Extras.BgEstimate"
        ).mapNotNull { key ->
            when {
                extras.containsKey(key) -> {
                    val obj = extras.get(key)
                    when (obj) {
                        is Number -> obj.toDouble()
                        is String -> obj.replace(',', '.').toDoubleOrNull()
                        else -> null
                    }
                }
                else -> null
            }
        }.firstOrNull() ?: return

        val valueMgDl = LibreNotificationParser.normalizeGlucoseValue(rawDouble)
        if (valueMgDl !in 20..600) return

        val trend = when {
            extras.containsKey("trend") -> {
                val t = extras.get("trend")
                when (t) {
                    is Int -> LibreNotificationParser.rawLibreSlopeToTrendArrow(t)
                    is String -> LibreNotificationParser.detectTrendArrow(t)
                    else -> TrendArrow.UNKNOWN
                }
            }
            extras.containsKey("slope") -> {
                val slope = (extras.get("slope") as? Number)?.toDouble()
                if (slope != null) LibreNotificationParser.slopeToTrendArrow(slope) else TrendArrow.UNKNOWN
            }
            extras.containsKey("com.eveningoutpost.dexdrip.Extras.BgSlopeName") -> {
                val slopeName = extras.getString("com.eveningoutpost.dexdrip.Extras.BgSlopeName") ?: ""
                LibreNotificationParser.detectTrendArrow(slopeName)
            }
            else -> TrendArrow.UNKNOWN
        }

        val serial = extras.getString("sensorSerial")
            ?: extras.getString("serial")
            ?: extras.getString("com.eveningoutpost.dexdrip.Extras.SensorSerial")

        val timestamp = extras.getLong("timestamp", 0L).takeIf { it > 1_000_000_000_000L }
            ?: System.currentTimeMillis()

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.repository.recordReading(
                    valueMgDl = valueMgDl,
                    trendArrow = trend,
                    source = ReadingSource.LOCAL_BROADCAST,
                    sensorSerial = serial,
                    rawNote = intent.action ?: "Local Broadcast",
                    timestampMillis = timestamp
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? LibrePulseApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.preferences.getCurrentSettings()
                if (settings.persistentNotificationEnabled) {
                    GlucoseMonitorService.start(context)
                }
                val lluCreds = LibreLinkUpCredentialsStore(context).getCredentials()
                if (lluCreds.enabled && lluCreds.email.isNotBlank()) {
                    LibreLinkUpSyncWorker.schedule(context)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
