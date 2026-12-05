package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

// App Check contract keys. These strings are defined by the Firebase SDK and
// the runtime harness, so do not rename them.
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

private const val GLUCOPULSE_APPCHECK_PREFS = "glucopulse_appcheck_meta"
private const val KEY_HAS_HARNESS_DEBUG_TOKEN = "has_harness_debug_token"
private const val LEGACY_INVALID_FALLBACK_TOKEN = "12345678-1234-1234-1234-123456789abc"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val firebaseApp = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        }
        if (firebaseApp == null) {
            Log.e(TAG, "FirebaseApp initialization returned null. Check google-services.json.")
            return
        }

        if (BuildConfig.DEBUG) {
            val persistenceKey = firebaseApp.persistenceKey
            val sdkPrefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            val metaPrefs = context.getSharedPreferences(
                GLUCOPULSE_APPCHECK_PREFS,
                Context.MODE_PRIVATE
            )

            // Clean up any previously written placeholder token so it never stays stuck in prefs.
            if (sdkPrefs.getString(DEBUG_SECRET_KEY, null) == LEGACY_INVALID_FALLBACK_TOKEN) {
                sdkPrefs.edit().remove(DEBUG_SECRET_KEY).commit()
                metaPrefs.edit().putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false).commit()
                Log.w(TAG, "Removed legacy invalid placeholder App Check debug token.")
            }

            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                // CRITICAL: MUST use commit() instead of apply() so the secret is written
                // synchronously before DebugAppCheckProviderFactory reads it.
                sdkPrefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                metaPrefs.edit()
                    .putBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, true)
                    .commit()
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "App Check debug secret configured from Intent and DebugAppCheckProviderFactory installed.")
                return
            }

            val hasValidSavedHarnessToken =
                metaPrefs.getBoolean(KEY_HAS_HARNESS_DEBUG_TOKEN, false) &&
                    !sdkPrefs.getString(DEBUG_SECRET_KEY, null).isNullOrEmpty()

            if (hasValidSavedHarnessToken) {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed with previously saved harness token.")
            } else {
                // On physical devices running a sideloaded debug APK without FIREBASE_APPCHECK_DEBUG_TOKEN,
                // an unregistered DebugAppCheckProviderFactory UUID always fails attestation.
                // Prefer reCAPTCHA Enterprise when configured for this package; otherwise fall back to Debug.
                val recaptchaInstalled = tryInstallRecaptchaProvider(context)
                if (!recaptchaInstalled) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        DebugAppCheckProviderFactory.getInstance()
                    )
                    Log.w(TAG, "No debug token or reCAPTCHA key; installed DebugAppCheckProviderFactory.")
                }
            }
        } else {
            tryInstallRecaptchaProvider(context)
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

private fun tryInstallRecaptchaProvider(context: Context): Boolean {
    val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
    if (resId == 0) {
        Log.e(TAG, "recaptcha_site_key string resource not found in package.")
        return false
    }
    val siteKey = context.getString(resId)
    if (siteKey.isBlank()) {
        Log.e(TAG, "recaptcha_site_key resource string is blank.")
        return false
    }
    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
    )
    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
    return true
}
