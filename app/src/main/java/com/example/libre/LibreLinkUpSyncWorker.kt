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
import retrofit2.Response

sealed class LluSyncResult {
    data class Success(val valueMgDl: Int, val patientName: String? = null) : LluSyncResult()
    data object Disabled : LluSyncResult()
    data object MissingCredentials : LluSyncResult()
    data object InvalidCredentials : LluSyncResult()
    data object TermsAcceptanceRequired : LluSyncResult()
    data class ClientVersionTooOld(val requiredVersion: String?) : LluSyncResult()
    data object RateLimited : LluSyncResult()
    data object NoConnectionsFound : LluSyncResult()
    data class ApiError(val code: Int, val detail: String) : LluSyncResult()
    data class NetworkError(val detail: String) : LluSyncResult()

    fun toUserMessage(): String = when (this) {
        is Success -> if (!patientName.isNullOrBlank()) {
            "Sincronizzato ($patientName): $valueMgDl mg/dL"
        } else {
            "Sincronizzazione riuscita: $valueMgDl mg/dL"
        }
        Disabled -> "LibreLinkUp non è attivo."
        MissingCredentials -> "Inserisci email e password di LibreLinkUp."
        InvalidCredentials -> "Email o password non riconosciuti. Verifica le credenziali dell'account LibreLinkUp (non FreeStyle LibreLink)."
        TermsAcceptanceRequired -> "Accettazione Termini richiesta: apri l'app ufficiale LibreLinkUp sul telefono, accedi una volta, accetta i termini e riprova."
        is ClientVersionTooOld -> "Versione app LibreLinkUp aggiornata richiesta (${requiredVersion ?: "nuova versione"})."
        RateLimited -> "Troppi tentativi ravvicinati: attendi qualche minuto prima di riprovare."
        NoConnectionsFound -> "Accesso riuscito, ma nessun sensore collegato. In FreeStyle LibreLink invia l'invito di condivisione al tuo account LibreLinkUp e accettalo nell'app LibreLinkUp."
        is ApiError -> "Errore dal server LibreLinkUp ($code): $detail"
        is NetworkError -> "Errore di connessione a LibreLinkUp: $detail"
    }
}

class LibreLinkUpSyncWorker {

    companion object {
        const val ACTION_POLL = "com.example.action.POLL_LLU"
        private const val TAG = "LibreLinkUp"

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
            return pollWithStatus(context) is LluSyncResult.Success
        }

        suspend fun pollWithStatus(
            context: Context,
            forceSync: Boolean = false,
            forceFreshLogin: Boolean = false
        ): LluSyncResult {
            val app = context.applicationContext as? LibrePulseApplication
                ?: return LluSyncResult.ApiError(-1, "App context non disponibile")
            val store = LluCredentialsStore(context)
            val creds = store.getCredentials()

            if (!forceSync && !creds.enabled) {
                return LluSyncResult.Disabled
            }
            if (creds.email.isBlank() || creds.password.isBlank()) {
                return LluSyncResult.MissingCredentials
            }

            var activeRegion = creds.region.trim().ifBlank { "AUTO" }.uppercase()
            var api = LibreLinkUpClient.create(LibreLinkUpClient.baseUrlForRegion(activeRegion))
            var token = creds.authToken
            var accountIdHash = creds.accountIdHash
            var patientId = creds.patientId
            var expiresAt = creds.tokenExpiresAt

            val needsLogin = forceFreshLogin ||
                token.isBlank() ||
                accountIdHash.isBlank() ||
                System.currentTimeMillis() > expiresAt - 60_000L

            if (needsLogin) {
                when (val loginOutcome = performFullLogin(api, activeRegion, creds.email.trim(), creds.password)) {
                    is LoginOutcome.Failure -> return loginOutcome.result
                    is LoginOutcome.Authenticated -> {
                        activeRegion = loginOutcome.resolvedRegion
                        api = loginOutcome.api
                        token = loginOutcome.token
                        accountIdHash = loginOutcome.accountIdHash
                        expiresAt = loginOutcome.expiresAt
                    }
                }
            }

            var connectionsOutcome = fetchConnectionsWithAutoRetry(
                api = api,
                token = token,
                accountIdHash = accountIdHash
            )

            // Se il token salvato in cache è stato invalidato dal server, riesegui il login una volta
            if (connectionsOutcome is ConnectionsOutcome.Unauthorized && !needsLogin) {
                when (val loginOutcome = performFullLogin(api, activeRegion, creds.email.trim(), creds.password)) {
                    is LoginOutcome.Failure -> return loginOutcome.result
                    is LoginOutcome.Authenticated -> {
                        activeRegion = loginOutcome.resolvedRegion
                        api = loginOutcome.api
                        token = loginOutcome.token
                        accountIdHash = loginOutcome.accountIdHash
                        expiresAt = loginOutcome.expiresAt
                    }
                }
                connectionsOutcome = fetchConnectionsWithAutoRetry(
                    api = api,
                    token = token,
                    accountIdHash = accountIdHash
                )
            }

            val connectionsList: List<LibrePatientConnection>? = when (connectionsOutcome) {
                is ConnectionsOutcome.Success -> connectionsOutcome.connections
                is ConnectionsOutcome.Failure -> {
                    store.saveAuthSession(patientId, token, accountIdHash, expiresAt, activeRegion)
                    return connectionsOutcome.result
                }
                ConnectionsOutcome.Unauthorized -> {
                    return LluSyncResult.InvalidCredentials
                }
            }

            val firstConnection = connectionsList?.firstOrNull()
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

            if (connectionsList.isNullOrEmpty() || patientId.isBlank()) {
                return LluSyncResult.NoConnectionsFound
            }

            val patientName = listOfNotNull(
                firstConnection?.firstName?.takeIf { it.isNotBlank() },
                firstConnection?.lastName?.takeIf { it.isNotBlank() }
            ).joinToString(" ").ifBlank { null }

            val liveFromConnections = firstConnection?.glucoseMeasurement
            if (liveFromConnections?.ValueInMgDl != null) {
                val mgDl = recordMeasurement(app, liveFromConnections)
                if (mgDl != null) {
                    return LluSyncResult.Success(mgDl, patientName)
                }
            }

            val graphResponse = try {
                api.getGraphData(patientId = patientId, token = token, accountIdHash = accountIdHash)
            } catch (e: Exception) {
                Log.w(TAG, "Errore rete getGraphData", e)
                return LluSyncResult.NetworkError(e.localizedMessage ?: "connessione assente")
            }

            if (!graphResponse.isSuccessful) {
                return LluSyncResult.ApiError(graphResponse.code(), graphResponse.message().ifBlank { "HTTP ${graphResponse.code()}" })
            }

            val graphBody = graphResponse.body()
            if (graphBody?.status == 0) {
                val liveMeasurement = graphBody.data?.connection?.glucoseMeasurement
                    ?: graphBody.data?.graphData?.lastOrNull()
                val mgDl = liveMeasurement?.let { recordMeasurement(app, it) }
                if (mgDl != null) {
                    return LluSyncResult.Success(mgDl, patientName)
                }
                return LluSyncResult.ApiError(0, "Nessuna lettura recente disponibile dal sensore.")
            }

            return LluSyncResult.ApiError(
                graphBody?.status ?: graphResponse.code(),
                graphBody?.error?.message ?: "Impossibile leggere i dati del grafico."
            )
        }

        internal sealed class LoginOutcome {
            data class Authenticated(
                val resolvedRegion: String,
                val api: LibreLinkUpApi,
                val token: String,
                val accountIdHash: String,
                val expiresAt: Long
            ) : LoginOutcome()

            data class Failure(val result: LluSyncResult) : LoginOutcome()
        }

        private suspend fun performFullLogin(
            initialApi: LibreLinkUpApi,
            initialRegion: String,
            email: String,
            password: String
        ): LoginOutcome {
            var currentRegion = initialRegion
            var currentApi = initialApi
            var attempt = executeLoginWithVersionUpgrade(currentApi, email, password)

            // Se l'utente aveva una regione specifica (es. EU) ed ottiene status 2,
            // prova una volta l'endpoint globale api.libreview.io per eventuale redirect automatico (es. EU2/DE/US)
            if (attempt is SingleLoginAttempt.Parsed &&
                attempt.body?.status == 2 &&
                currentRegion != "AUTO" &&
                currentRegion != "GLOBAL"
            ) {
                val globalApi = LibreLinkUpClient.create(LibreLinkUpClient.GLOBAL_BASE_URL)
                val globalAttempt = executeLoginWithVersionUpgrade(globalApi, email, password)
                if (globalAttempt is SingleLoginAttempt.Parsed &&
                    (globalAttempt.body?.status == 0 || globalAttempt.body?.data?.redirect == true || globalAttempt.body?.status == 4)
                ) {
                    currentApi = globalApi
                    currentRegion = "AUTO"
                    attempt = globalAttempt
                }
            }

            // Segue eventuale redirect regionale (fino a 2 salti)
            var hops = 0
            while (attempt is SingleLoginAttempt.Parsed && hops < 2) {
                val redirectData = attempt.body?.data
                val redirectRegion = redirectData?.region?.trim()
                if (redirectData?.redirect != true || redirectRegion.isNullOrBlank()) break
                hops++
                currentRegion = redirectRegion.uppercase()
                currentApi = LibreLinkUpClient.create(LibreLinkUpClient.baseUrlForRegion(currentRegion))
                attempt = executeLoginWithVersionUpgrade(currentApi, email, password)
            }

            return interpretFinalLoginAttempt(attempt, currentRegion, currentApi)
        }

        internal fun interpretFinalLoginAttempt(
            attempt: SingleLoginAttempt,
            resolvedRegion: String,
            api: LibreLinkUpApi
        ): LoginOutcome {
            return when (attempt) {
                is SingleLoginAttempt.NetworkFailure -> {
                    LoginOutcome.Failure(LluSyncResult.NetworkError(attempt.detail))
                }
                is SingleLoginAttempt.Parsed -> {
                    val body = attempt.body
                    val httpCode = attempt.httpCode
                    val status = body?.status

                    when {
                        httpCode == 429 || status == 429 -> LoginOutcome.Failure(LluSyncResult.RateLimited)
                        status == 4 -> LoginOutcome.Failure(LluSyncResult.TermsAcceptanceRequired)
                        status == 920 -> LoginOutcome.Failure(
                            LluSyncResult.ClientVersionTooOld(body.data?.minimumVersion)
                        )
                        status == 0 -> {
                            val rawToken = body.data?.authTicket?.token
                            val userId = body.data?.user?.id
                            if (!rawToken.isNullOrBlank() && !userId.isNullOrBlank()) {
                                val rawExpires = body.data.authTicket.expires
                                val expiresAt = if (rawExpires != null && rawExpires > 0L) {
                                    if (rawExpires < 10_000_000_000L) rawExpires * 1000L else rawExpires
                                } else {
                                    System.currentTimeMillis() + 86_400_000L
                                }
                                LoginOutcome.Authenticated(
                                    resolvedRegion = body.data.region?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
                                        ?: resolvedRegion,
                                    api = api,
                                    token = "Bearer $rawToken",
                                    accountIdHash = LibreLinkUpClient.sha256Hex(userId),
                                    expiresAt = expiresAt
                                )
                            } else {
                                LoginOutcome.Failure(
                                    LluSyncResult.ApiError(httpCode, "Risposta di accesso priva di token.")
                                )
                            }
                        }
                        status == 2 || httpCode == 401 -> LoginOutcome.Failure(LluSyncResult.InvalidCredentials)
                        else -> {
                            val msg = body?.error?.message?.takeIf { it.isNotBlank() }
                                ?: attempt.httpMessage.ifBlank { "HTTP $httpCode" }
                            Log.w(TAG, "Login LLU fallito http=$httpCode status=$status msg=$msg")
                            LoginOutcome.Failure(LluSyncResult.ApiError(status ?: httpCode, msg))
                        }
                    }
                }
            }
        }

        internal sealed class SingleLoginAttempt {
            data class Parsed(
                val httpCode: Int,
                val httpMessage: String,
                val body: LibreLoginResponse?
            ) : SingleLoginAttempt()

            data class NetworkFailure(val detail: String) : SingleLoginAttempt()
        }

        private suspend fun executeLoginWithVersionUpgrade(
            api: LibreLinkUpApi,
            email: String,
            password: String
        ): SingleLoginAttempt {
            val first = executeSingleLogin(api, email, password)
            if (first is SingleLoginAttempt.Parsed && first.body?.status == 920) {
                val minVersion = first.body.data?.minimumVersion?.trim()
                if (!minVersion.isNullOrBlank() && minVersion != LibreLinkUpClient.activeVersion) {
                    LibreLinkUpClient.activeVersion = minVersion
                    return executeSingleLogin(api, email, password)
                }
            }
            return first
        }

        private suspend fun executeSingleLogin(
            api: LibreLinkUpApi,
            email: String,
            password: String
        ): SingleLoginAttempt {
            val response: Response<LibreLoginResponse> = try {
                api.login(
                    version = LibreLinkUpClient.activeVersion,
                    request = LibreLoginRequest(email, password)
                )
            } catch (e: Exception) {
                Log.w(TAG, "Errore rete login LLU", e)
                return SingleLoginAttempt.NetworkFailure(e.localizedMessage ?: "connessione assente")
            }

            val parsedBody = response.body() ?: LibreLinkUpClient.parseLoginErrorBody(
                runCatching { response.errorBody()?.string() }.getOrNull()
            )
            return SingleLoginAttempt.Parsed(
                httpCode = response.code(),
                httpMessage = response.message(),
                body = parsedBody
            )
        }

        private sealed class ConnectionsOutcome {
            data class Success(val connections: List<LibrePatientConnection>?) : ConnectionsOutcome()
            data object Unauthorized : ConnectionsOutcome()
            data class Failure(val result: LluSyncResult) : ConnectionsOutcome()
        }

        private suspend fun fetchConnectionsWithAutoRetry(
            api: LibreLinkUpApi,
            token: String,
            accountIdHash: String
        ): ConnectionsOutcome {
            var response = try {
                api.getConnections(
                    version = LibreLinkUpClient.activeVersion,
                    token = token,
                    accountIdHash = accountIdHash
                )
            } catch (e: Exception) {
                Log.w(TAG, "Errore rete getConnections", e)
                return ConnectionsOutcome.Failure(LluSyncResult.NetworkError(e.localizedMessage ?: "connessione assente"))
            }

            var rawErr: String? = null
            if (!response.isSuccessful) {
                rawErr = runCatching { response.errorBody()?.string() }.getOrNull()
                val errAsLogin = LibreLinkUpClient.parseLoginErrorBody(rawErr)
                if (errAsLogin?.status == 920) {
                    val minVersion = errAsLogin.data?.minimumVersion?.trim()
                    if (!minVersion.isNullOrBlank() && minVersion != LibreLinkUpClient.activeVersion) {
                        LibreLinkUpClient.activeVersion = minVersion
                        response = try {
                            api.getConnections(
                                version = LibreLinkUpClient.activeVersion,
                                token = token,
                                accountIdHash = accountIdHash
                            )
                        } catch (e: Exception) {
                            return ConnectionsOutcome.Failure(
                                LluSyncResult.NetworkError(e.localizedMessage ?: "connessione assente")
                            )
                        }
                    }
                }
            }

            if (response.code() == 401) {
                return ConnectionsOutcome.Unauthorized
            }
            if (response.code() == 429) {
                return ConnectionsOutcome.Failure(LluSyncResult.RateLimited)
            }

            val body = response.body() ?: LibreLinkUpClient.parseConnectionsErrorBody(
                rawErr ?: runCatching { response.errorBody()?.string() }.getOrNull()
            )

            return when {
                body?.status == 4 -> ConnectionsOutcome.Failure(LluSyncResult.TermsAcceptanceRequired)
                body?.status == 920 -> ConnectionsOutcome.Failure(LluSyncResult.ClientVersionTooOld(null))
                response.isSuccessful && body?.status == 0 -> ConnectionsOutcome.Success(body.data)
                else -> ConnectionsOutcome.Failure(
                    LluSyncResult.ApiError(
                        body?.status ?: response.code(),
                        body?.error?.message ?: response.message().ifBlank { "HTTP ${response.code()}" }
                    )
                )
            }
        }

        private suspend fun recordMeasurement(
            app: LibrePulseApplication,
            measurement: LibreGraphMeasurement
        ): Int? {
            val mgDl = (measurement.ValueInMgDl ?: return null).coerceIn(20, 600)
            val trend = LibreNotificationParser.rawLibreSlopeToTrendArrow(measurement.TrendArrow ?: 3)
            app.repository.recordReading(
                valueMgDl = mgDl,
                trendArrow = trend,
                source = ReadingSource.LIBRELINK_NOTIFICATION,
                rawNote = "LibreLinkUp",
                timestampMillis = System.currentTimeMillis()
            )
            return mgDl
        }
    }
}

class LluPollReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        scope.launch {
            try {
                LibreLinkUpSyncWorker.pollWithStatus(context)
                LibreLinkUpSyncWorker.schedule(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
