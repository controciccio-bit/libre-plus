package com.example.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

class SensorReadingsStore(
    private val context: Context,
    private val preferences: TherapyPreferences
) {
    private val storeFile: File
        get() = File(context.filesDir, FILE_NAME)

    private val _readings = MutableStateFlow<List<SensorReading>>(emptyList())
    val readings: StateFlow<List<SensorReading>> = _readings.asStateFlow()

    suspend fun loadInitial() {
        val loaded = withContext(Dispatchers.IO) {
            val file = storeFile
            if (file.exists() && file.length() > 0L) {
                runCatching {
                    FileInputStream(file).use { fis ->
                        BufferedReader(InputStreamReader(fis, Charsets.UTF_8)).use { reader ->
                            SensorImportParser.decodeCompact(reader)
                        }
                    }
                }.getOrDefault(emptyList())
            } else {
                // Backward-compatible migration from legacy DataStore JSON key
                val legacyRaw = preferences.getLegacySensorReadingsRaw()
                val legacyList = SensorImportParser.decode(legacyRaw)
                if (legacyList.isNotEmpty()) {
                    writeAtomically(legacyList)
                }
                legacyList
            }
        }
        _readings.value = loaded
    }

    suspend fun saveReadings(readings: List<SensorReading>, maxReadings: Int) {
        val capped = readings
            .sortedByDescending { it.timestampMillis }
            .take(maxReadings.coerceIn(1, SensorImportParser.MAX_CONFIGURABLE_READINGS))
        withContext(Dispatchers.IO) {
            writeAtomically(capped)
        }
        // Clear legacy large JSON from DataStore if present so DataStore stays tiny
        if (!preferences.getLegacySensorReadingsRaw().isNullOrBlank()) {
            preferences.saveSensorReadingsRaw("")
        }
        _readings.value = capped
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) {
            runCatching {
                if (storeFile.exists()) storeFile.delete()
                val tmp = File(context.filesDir, "$FILE_NAME.tmp")
                if (tmp.exists()) tmp.delete()
            }
        }
        if (!preferences.getLegacySensorReadingsRaw().isNullOrBlank()) {
            preferences.saveSensorReadingsRaw("")
        }
        _readings.value = emptyList()
    }

    private fun writeAtomically(readings: List<SensorReading>) {
        val target = storeFile
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        val content = SensorImportParser.encodeCompact(readings, SensorImportParser.MAX_CONFIGURABLE_READINGS)
        FileOutputStream(tmp).use { fos ->
            OutputStreamWriter(fos, Charsets.UTF_8).use { writer ->
                writer.write(content)
                writer.flush()
            }
            runCatching { fos.fd.sync() }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        private const val FILE_NAME = "sensor_readings.dat"
    }
}
