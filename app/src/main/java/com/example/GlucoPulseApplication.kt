package com.example

import android.app.Application
import android.util.Log
import com.example.data.AppDatabase
import com.example.data.GlucoPulseRepository
import com.example.data.TherapyPreferences
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.firestore.FirebaseFirestore

class GlucoPulseApplication : Application() {

    companion object {
        private const val TAG = "GlucoPulseApplication"
    }

    lateinit var database: AppDatabase
        private set

    lateinit var preferences: TherapyPreferences
        private set

    lateinit var firestore: FirebaseFirestore
        private set

    lateinit var repository: GlucoPulseRepository
        private set

    override fun onCreate() {
        super.onCreate()
        try {
            if (FirebaseApp.getApps(this).isEmpty()) {
                val initialized = FirebaseApp.initializeApp(this)
                if (initialized == null && FirebaseApp.getApps(this).isEmpty()) {
                    val options = FirebaseOptions.Builder()
                        .setApplicationId("1:462085041611:android:497d8edd20096286a99a4e")
                        .setApiKey("AIzaSyDYPvoQg1H0LlQrif9A6jHozk_EsdWajuQ")
                        .setGcmSenderId("462085041611")
                        .setProjectId("gen-lang-client-0800912831")
                        .setStorageBucket("gen-lang-client-0800912831.firebasestorage.app")
                        .build()
                    FirebaseApp.initializeApp(this, options)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Firebase in Application onCreate", e)
        }

        database = AppDatabase.getInstance(this)
        preferences = TherapyPreferences(this)
        firestore = FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        repository = GlucoPulseRepository(
            mealLogDao = database.mealLogDao(),
            preferences = preferences,
            db = firestore
        )
    }
}
