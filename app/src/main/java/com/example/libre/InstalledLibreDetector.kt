package com.example.libre

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

data class InstalledLibreApp(
    val packageName: String,
    val displayName: String
)

object InstalledLibreDetector {

    private val knownPackages = listOf(
        "com.freestylelibre.app.it",
        "com.freestylelibre.app.eu",
        "com.freestylelibre.app.de",
        "com.freestylelibre.app.fr",
        "com.freestylelibre.app.es",
        "com.freestylelibre.app.uk",
        "com.freestylelibre.app.nl",
        "com.freestylelibre.app.us",
        "com.freestylelibre3.app.it",
        "com.freestylelibre3.app.eu",
        "com.freestylelibre3.app.us",
        "com.librelink.app",
        "com.abbottdiabetescare.freestylelibre",
        "org.librelinkup.app",
        "com.abbott.librelinkup",
        "tk.glucodata",
        "com.eveningoutpost.dexdrip"
    )

    fun findInstalledLibreApp(context: Context): InstalledLibreApp? {
        val pm = context.packageManager
        for (pkg in knownPackages) {
            val info = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
            }.getOrNull()

            if (info != null) {
                val label = pm.getApplicationLabel(info).toString().ifBlank { "FreeStyle LibreLink" }
                return InstalledLibreApp(packageName = pkg, displayName = label)
            }
        }
        return null
    }

    fun launchApp(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
