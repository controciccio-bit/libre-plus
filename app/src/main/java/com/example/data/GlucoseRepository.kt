package com.example.data

import com.example.notification.GlucoseNotificationManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class CaptureDiagnostics(
    val lastSourcePackage: String? = null,
    val lastRawPayload: String? = null,
    val lastCaptureTimestamp: Long? = null,
    val totalCapturedSession: Int = 0
)

class GlucoseRepository(
    private val glucoseDao: GlucoseDao,
    private val insulinNoteDao: InsulinNoteDao,
    val preferences: MonitorPreferences,
    private val notificationManager: GlucoseNotificationManager
) {
    private val recordMutex = Mutex()

    private val _diagnostics = MutableStateFlow(CaptureDiagnostics())
    val diagnostics: StateFlow<CaptureDiagnostics> = _diagnostics.asStateFlow()

    val latestReading: Flow<GlucoseReadingEntity?> = glucoseDao.observeLatestReading()
    val recentReadings: Flow<List<GlucoseReadingEntity>> = glucoseDao.observeRecentReadings(240)
    val recentInsulinNotes: Flow<List<InsulinNoteEntity>> = insulinNoteDao.observeRecentNotes(50)
    val settings: Flow<UserSettings> = preferences.settingsFlow

    fun observeReadingsSince(sinceMillis: Long): Flow<List<GlucoseReadingEntity>> =
        glucoseDao.observeReadingsSince(sinceMillis)

    suspend fun addInsulinNote(
        units: Double,
        insulinType: InsulinType,
        carbsGrams: Int?,
        note: String,
        timestampMillis: Long = System.currentTimeMillis()
    ) {
        val currentGlucose = glucoseDao.getLatestSync()?.valueMgDl
        insulinNoteDao.insert(
            InsulinNoteEntity(
                units = units.coerceIn(0.0, 200.0),
                insulinType = insulinType,
                carbsGrams = carbsGrams?.takeIf { it > 0 },
                glucoseMgDlAtEntry = currentGlucose,
                note = note.trim(),
                timestampMillis = timestampMillis
            )
        )
    }

    suspend fun getRecentInsulinNotesSince(sinceMillis: Long): List<InsulinNoteEntity> =
        insulinNoteDao.getNotesSince(sinceMillis)

    suspend fun deleteInsulinNote(id: Long) {
        insulinNoteDao.deleteById(id)
    }

    suspend fun recordReading(
        valueMgDl: Int,
        trendArrow: TrendArrow,
        source: ReadingSource,
        sensorSerial: String? = null,
        rawNote: String? = null,
        timestampMillis: Long = System.currentTimeMillis(),
        forceInsert: Boolean = false
    ): Boolean = recordMutex.withLock {
        if (valueMgDl !in 20..600) return@withLock false

        val previous = glucoseDao.getLatestSync()
        if (!forceInsert && previous != null) {
            val timeDiff = timestampMillis - previous.timestampMillis
            val sameSource = previous.source == source
            val sameValue = previous.valueMgDl == valueMgDl && previous.trendArrow == trendArrow
            // Evita duplicati se LibreLink aggiorna la notifica persistente con lo stesso valore
            if (timeDiff in 0..45_000L && sameValue && sameSource) {
                return@withLock false
            }
        }

        val computedDelta = if (previous != null && (timestampMillis - previous.timestampMillis) in 1..30 * 60_000L) {
            valueMgDl - previous.valueMgDl
        } else {
            null
        }

        val inferredTrend = if (trendArrow == TrendArrow.UNKNOWN && computedDelta != null) {
            when {
                computedDelta >= 12 -> TrendArrow.RISING_FAST
                computedDelta >= 5 -> TrendArrow.RISING
                computedDelta <= -12 -> TrendArrow.FALLING_FAST
                computedDelta <= -5 -> TrendArrow.FALLING
                else -> TrendArrow.STABLE
            }
        } else {
            trendArrow
        }

        val entity = GlucoseReadingEntity(
            valueMgDl = valueMgDl,
            trendArrow = inferredTrend,
            deltaMgDl = computedDelta,
            source = source,
            sensorSerial = sensorSerial,
            rawNote = rawNote,
            timestampMillis = timestampMillis
        )
        glucoseDao.insert(entity)

        _diagnostics.value = _diagnostics.value.copy(
            lastSourcePackage = rawNote ?: source.shortLabel,
            lastRawPayload = "${valueMgDl} mg/dL ${inferredTrend.symbol}",
            lastCaptureTimestamp = timestampMillis,
            totalCapturedSession = _diagnostics.value.totalCapturedSession + 1
        )

        val currentSettings = preferences.getCurrentSettings()
        if (currentSettings.persistentNotificationEnabled) {
            notificationManager.postOrUpdateLiveNotification(entity, currentSettings)
        }
        notificationManager.maybeTriggerThresholdAlert(entity, currentSettings)
        true
    }

    suspend fun refreshNotificationNow() {
        val latest = glucoseDao.getLatestSync()
        val currentSettings = preferences.getCurrentSettings()
        if (currentSettings.persistentNotificationEnabled) {
            notificationManager.postOrUpdateLiveNotification(latest, currentSettings)
        }
    }

    suspend fun deleteReading(id: Long) {
        glucoseDao.deleteById(id)
    }

    suspend fun clearAllReadings() {
        glucoseDao.deleteAll()
        val currentSettings = preferences.getCurrentSettings()
        if (currentSettings.persistentNotificationEnabled) {
            notificationManager.postOrUpdateLiveNotification(null, currentSettings)
        }
    }
}
