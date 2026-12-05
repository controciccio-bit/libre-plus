package com.example

import android.app.Application
import com.example.data.AppDatabase
import com.example.data.GlucoseRepository
import com.example.data.MonitorPreferences
import com.example.libre.LibreBleScanner
import com.example.notification.GlucoseNotificationManager

class LibrePulseApplication : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var preferences: MonitorPreferences
        private set

    lateinit var notificationManager: GlucoseNotificationManager
        private set

    lateinit var repository: GlucoseRepository
        private set

    lateinit var bleScanner: LibreBleScanner
        private set

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.getInstance(this)
        preferences = MonitorPreferences(this)
        notificationManager = GlucoseNotificationManager(this)
        repository = GlucoseRepository(
            glucoseDao = database.glucoseDao(),
            insulinNoteDao = database.insulinNoteDao(),
            preferences = preferences,
            notificationManager = notificationManager
        )
        bleScanner = LibreBleScanner(this)
    }
}
