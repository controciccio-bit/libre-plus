package com.example.libre

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.lluDataStore by preferencesDataStore(name = "librelinkup_credentials")

data class LluCredentials(
    val email: String = "",
    val password: String = "",
    val region: String = "AUTO",
    val enabled: Boolean = false,
    val patientId: String = "",
    val authToken: String = "",
    val accountIdHash: String = "",
    val tokenExpiresAt: Long = 0L
)

class LibreLinkUpCredentialsStore(private val context: Context) {

    private object Keys {
        val EMAIL = stringPreferencesKey("llu_email")
        val PASSWORD = stringPreferencesKey("llu_password")
        val REGION = stringPreferencesKey("llu_region")
        val ENABLED = booleanPreferencesKey("llu_enabled")
        val PATIENT_ID = stringPreferencesKey("llu_patient_id")
        val AUTH_TOKEN = stringPreferencesKey("llu_auth_token")
        val ACCOUNT_ID_HASH = stringPreferencesKey("llu_account_id_hash")
        val EXPIRES_AT = longPreferencesKey("llu_expires_at")
    }

    val credentialsFlow: Flow<LluCredentials> = context.lluDataStore.data.map { prefs ->
        LluCredentials(
            email = prefs[Keys.EMAIL] ?: "",
            password = prefs[Keys.PASSWORD] ?: "",
            region = prefs[Keys.REGION] ?: "AUTO",
            enabled = prefs[Keys.ENABLED] ?: false,
            patientId = prefs[Keys.PATIENT_ID] ?: "",
            authToken = prefs[Keys.AUTH_TOKEN] ?: "",
            accountIdHash = prefs[Keys.ACCOUNT_ID_HASH] ?: "",
            tokenExpiresAt = prefs[Keys.EXPIRES_AT] ?: 0L
        )
    }

    suspend fun getCredentials(): LluCredentials = credentialsFlow.first()

    suspend fun saveCredentials(email: String, password: String, region: String, enabled: Boolean) {
        context.lluDataStore.edit {
            it[Keys.EMAIL] = email.trim()
            it[Keys.PASSWORD] = password.replace("\r", "").replace("\n", "")
            it[Keys.REGION] = region.trim().ifBlank { "AUTO" }.uppercase()
            it[Keys.ENABLED] = enabled
            // Resetta sessione precedente quando cambiano credenziali o regione
            it[Keys.AUTH_TOKEN] = ""
            it[Keys.PATIENT_ID] = ""
            it[Keys.ACCOUNT_ID_HASH] = ""
            it[Keys.EXPIRES_AT] = 0L
        }
    }

    suspend fun saveAuthSession(
        patientId: String,
        token: String,
        accountIdHash: String,
        expiresAt: Long,
        resolvedRegion: String? = null
    ) {
        context.lluDataStore.edit {
            it[Keys.PATIENT_ID] = patientId
            it[Keys.AUTH_TOKEN] = token
            it[Keys.ACCOUNT_ID_HASH] = accountIdHash
            it[Keys.EXPIRES_AT] = expiresAt
            if (!resolvedRegion.isNullOrBlank()) {
                it[Keys.REGION] = resolvedRegion.uppercase()
            }
        }
    }
}

typealias LluCredentialsStore = LibreLinkUpCredentialsStore
