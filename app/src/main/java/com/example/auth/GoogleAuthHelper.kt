package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest

data class AuthFailureInfo(
    val message: String,
    val suggestAddAccount: Boolean = false,
    val runtimeSha1: String? = null,
    val isSha1Mismatch: Boolean = false
)

object GoogleAuthHelper {

    private const val TAG = "Auth"
    const val EXPECTED_FIREBASE_SHA1 =
        "90:D8:C0:91:73:A1:84:BB:AB:0C:7C:C9:A6:E8:C3:9D:75:82:73:82"

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    fun getAppSigningSha1(context: Context): String? {
        return runCatching {
            val pm = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                info.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
                @Suppress("DEPRECATION")
                info.signatures
            }
            val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return null
            val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
            digest.joinToString(":") { byte -> "%02X".format(byte) }
        }.getOrNull()
    }

    fun openAddGoogleAccountSettings(context: Context): Boolean {
        val activity = context.findActivity()
        val addAccountIntent = Intent(Settings.ACTION_ADD_ACCOUNT).apply {
            putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google"))
            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching {
            (activity ?: context).startActivity(addAccountIntent)
        }.isSuccess
        if (launched) return true

        val fallbackIntent = Intent(Settings.ACTION_SETTINGS).apply {
            if (activity == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            (activity ?: context).startActivity(fallbackIntent)
        }.isSuccess
    }

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onUnauthenticated: () -> Unit,
        scope: CoroutineScope
    ): Job? {
        if (Firebase.auth.currentUser != null) {
            onAuthSuccess()
            return null
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onUnauthenticated()
            return null
        }
        val activityContext = context.findActivity() ?: context
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return scope.launch {
            try {
                val result = withTimeoutOrNull(3_500L) {
                    credentialManager.getCredential(activityContext, request)
                }
                val cred = result?.credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(
                        GoogleAuthProvider.getCredential(token, null)
                    ).await()
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun onGoogleSignInClicked(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onAuthFailure: (AuthFailureInfo) -> Unit,
        scope: CoroutineScope
    ) {
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onAuthFailure(
                AuthFailureInfo("Configurazione Google Sign-In mancante: default_web_client_id non trovato.")
            )
            return
        }
        val activityContext = context.findActivity()
        if (activityContext == null) {
            onAuthFailure(
                AuthFailureInfo("Contesto Activity non disponibile per l'accesso Google.")
            )
            return
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            val runtimeSha1 = getAppSigningSha1(activityContext)
            val sha1Mismatch = runtimeSha1 != null &&
                !runtimeSha1.equals(EXPECTED_FIREBASE_SHA1, ignoreCase = true)

            try {
                val cred = credentialManager.getCredential(activityContext, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(
                        GoogleAuthProvider.getCredential(token, null)
                    ).await()
                    onAuthSuccess()
                } else {
                    onAuthFailure(
                        AuthFailureInfo("Tipo di credenziale Google non riconosciuto.")
                    )
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
                val detail = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: e.message?.takeIf { it.isNotBlank() }
                    ?: "Operazione annullata"
                val message = if (sha1Mismatch) {
                    "Questo APK è firmato con un certificato SHA-1 non registrato su Firebase.\n" +
                        "SHA-1 APK attuale: $runtimeSha1\n" +
                        "SHA-1 registrato: $EXPECTED_FIREBASE_SHA1\n" +
                        "Dettaglio: $detail"
                } else {
                    "Accesso con Google non completato.\n" +
                        "Dettaglio: $detail" +
                        (runtimeSha1?.let { "\nSHA-1 APK: $it" } ?: "")
                }
                onAuthFailure(
                    AuthFailureInfo(
                        message = message,
                        suggestAddAccount = false,
                        runtimeSha1 = runtimeSha1,
                        isSha1Mismatch = sha1Mismatch
                    )
                )
            } catch (e: NoCredentialException) {
                Log.w(TAG, "No Google credentials available on device: ${e.message}", e)
                onAuthFailure(
                    AuthFailureInfo(
                        message = "Nessun account Google trovato su questo dispositivo o emulatore. Aggiungi un account Google nelle Impostazioni Android e riprova.",
                        suggestAddAccount = true,
                        runtimeSha1 = runtimeSha1,
                        isSha1Mismatch = sha1Mismatch
                    )
                )
            } catch (e: GetCredentialException) {
                Log.e(TAG, "Credential Manager Google Sign-In error: ${e.type} - ${e.message}", e)
                val detail = e.errorMessage?.toString()?.takeIf { it.isNotBlank() }
                    ?: e.localizedMessage
                    ?: e.type
                val message = if (sha1Mismatch) {
                    "Certificato APK non autorizzato per Google Sign-In.\n" +
                        "SHA-1 APK attuale: $runtimeSha1\n" +
                        "Dettaglio: $detail"
                } else {
                    "Errore Credential Manager: $detail" +
                        (runtimeSha1?.let { "\nSHA-1 APK: $it" } ?: "")
                }
                onAuthFailure(
                    AuthFailureInfo(
                        message = message,
                        suggestAddAccount = !sha1Mismatch,
                        runtimeSha1 = runtimeSha1,
                        isSha1Mismatch = sha1Mismatch
                    )
                )
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                onAuthFailure(
                    AuthFailureInfo(
                        message = e.localizedMessage ?: "Accesso con Google non riuscito.",
                        runtimeSha1 = runtimeSha1,
                        isSha1Mismatch = sha1Mismatch
                    )
                )
            }
        }
    }

    fun signOut(
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onSignOutComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to clear credential state: ${e.message}")
                } finally {
                    Firebase.auth.signOut()
                    onSignOutComplete()
                }
            }
        }
    }
}
