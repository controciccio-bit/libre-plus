package com.example.libre

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.LibrePulseApplication
import com.example.data.ReadingSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LibreLinkUpSyncWorker {

    companion object {
        const val ACTION_POLL = "com.example.action.POLL_LLU"

        fun schedule(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, LluPollReceiver::class.java).apply {
                action = ACTION_POLL
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                999,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val triggerAt = System.currentTimeMillis() + 60_000L

            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                } else {
                    alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                }
            }
        }

        suspend fun pollNow(context: Context): Boolean {
            val app = context.applicationContext as? LibrePulseApplication ?: return false
            val store = LluCredentialsStore(context)
            val creds = store.getCredentials()
            if (!creds.enabled || creds.email.isBlank() || creds.password.isBlank()) {
                return false
            }

            var activeRegion = creds.region
            var api = LibreLinkUpClient.create(LibreLinkUpClient.baseUrlForRegion(activeRegion))
            var token = creds.authToken
            var accountIdHash = creds.accountIdHash
            var patientId = creds.patientId

            if (token.isBlank() || accountIdHash.isBlank() || System.currentTimeMillis() > creds.tokenExpiresAt - 60_000L) {
                var loginResp = runCatching {
                    api.login(request = LibreLoginRequest(creds.email, creds.password))
                }.getOrNull()

                // Segue eventuale redirect regionale automatico (es. EU -> EU2 / DE)
                if (loginResp?.data?.redirect == true && !loginResp.data?.region.isNullOrBlank()) {
                    activeRegion = loginResp.data!!.region!!.uppercase()
                    api = LibreLinkUpClient.create(LibreLinkUpClient.baseUrlForRegion(activeRegion))
                    loginResp = runCatching {
                        api.login(request = LibreLoginRequest(creds.email, creds.password))
                    }.getOrNull()
                }

                val rawToken = loginResp?.data?.authTicket?.token
                val userId = loginResp?.data?.user?.id
                if (loginResp?.status == 0 && !rawToken.isNullOrBlank() && !userId.isNullOrBlank()) {
                    token = "Bearer $rawToken"
                    accountIdHash = LibreLinkUpClient.sha256Hex(userId)
                    val rawExpires = loginResp.data?.authTicket?.expires
                    val expiresAt = if (rawExpires != null && rawExpires > 0L) {
                        if (rawExpires < 10_000_000_000L) rawExpires * 1000L else rawExpires
                    } else {
                        System.currentTimeMillis() + 86_400_000L
                    }

                    val connResp = runCatching {
                        api.getConnections(token = token, accountIdHash = accountIdHash)
                    }.getOrNull()

                    val firstConnection = connResp?.data?.firstOrNull()
                    if (firstConnection != null && !firstConnection.patientId.isNullOrBlank()) {
                        patientId = firstConnection.patientId
                    }

                    store.saveAuthSession(
                        patientId = patientId,
                        token = token,
                        accountIdHash = accountIdHash,
                        expiresAt = expiresAt,
                        resolvedRegion = activeRegion
                    )

                    // Se la risposta /connections contiene già la misura istantanea, salvala subito
                    val liveFromConnections = firstConnection?.glucoseMeasurement
                    if (liveFromConnections?.ValueInMgDl != null) {
                        recordMeasurement(app, liveFromConnections)
                        return true
                    }
                } else {
                    Log.w("LibreLinkUp", "Login LLU fallito status=${loginResp?.status}")
                    return false
                }
            }

            if (patientId.isBlank()) {
                val connResp = runCatching {
                    api.getConnections(token = token, accountIdHash = accountIdHash)
                }.getOrNull()
                val firstConn = connResp?.data?.firstOrNull()
                if (firstConn != null && !firstConn.patientId.isNullOrBlank()) {
                    patientId = firstConn.patientId
                    store.saveAuthSession(patientId, token, accountIdHash, creds.tokenExpiresAt, activeRegion)
                }
            }

            if (patientId.isBlank()) return false

            val graphResp = runCatching {
                api.getGraphData(patientId = patientId, token = token, accountIdHash = accountIdHash)
            }.getOrNull()

            if (graphResp?.status == 0) {
                val liveMeasurement = graphResp.data?.connection?.glucoseMeasurement
                    ?: graphResp.data?.graphData?.lastOrNull()

                if (liveMeasurement?.ValueInMgDl != null) {
                    recordMeasurement(app, liveMeasurement)
                    return true
                }
            }
            return false
        }

        private suspend fun recordMeasurement(
            app: LibrePulseApplication,
            measurement: LibreGraphMeasurement
        ) {
            val mgDl = (measurement.ValueInMgDl ?: return).coerceIn(20, 600)
            val trend = LibreNotificationParser.rawLibreSlopeToTrendArrow(measurement.TrendArrow ?: 3)
            app.repository.recordReading(
                valueMgDl = mgDl,
                trendArrow = trend,
                source = ReadingSource.LIBRELINK_NOTIFICATION,
                rawNote = "LibreLinkUp",
                timestampMillis = System.currentTimeMillis()
            )
        }
    }
}

class LluPollReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        scope.launch {
            try {
                LibreLinkUpSyncWorker.pollNow(context)
                LibreLinkUpSyncWorker.schedule(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
