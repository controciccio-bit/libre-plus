package com.example

import android.app.Application
import com.example.data.AppDatabase
import com.example.data.GlucoPulseRepository
import com.example.data.TherapyPreferences

class GlucoPulseApplication : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var preferences: TherapyPreferences
        private set

    lateinit var repository: GlucoPulseRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        preferences = TherapyPreferences(this)
        repository = GlucoPulseRepository(
            mealLogDao = database.mealLogDao(),
            preferences = preferences
        )
    }
}
