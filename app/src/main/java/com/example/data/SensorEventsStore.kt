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

class SensorEventsStore(
    private val context: Context
) {
    private val storeFile: File
        get() = File(context.filesDir, FILE_NAME)

    private val _events = MutableStateFlow<List<ImportedSensorEvent>>(emptyList())
    val events: StateFlow<List<ImportedSensorEvent>> = _events.asStateFlow()

    suspend fun loadInitial() {
        val loaded = withContext(Dispatchers.IO) {
            val file = storeFile
            if (file.exists() && file.length() > 0L) {
                runCatching {
                    FileInputStream(file).use { fis ->
                        BufferedReader(InputStreamReader(fis, Charsets.UTF_8)).use { reader ->
                            SensorEventCodec.decodeCompact(reader)
                        }
                    }
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
        }
        _events.value = loaded
    }

    suspend fun saveEvents(events: List<ImportedSensorEvent>, maxEvents: Int = SensorEventCodec.MAX_CONFIGURABLE_EVENTS) {
        val capped = events
            .sortedByDescending { it.timestampMillis }
            .take(maxEvents.coerceIn(1, SensorEventCodec.MAX_CONFIGURABLE_EVENTS))
        withContext(Dispatchers.IO) {
            writeAtomically(capped)
        }
        _events.value = capped
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) {
            runCatching {
                if (storeFile.exists()) storeFile.delete()
                val tmp = File(context.filesDir, "$FILE_NAME.tmp")
                if (tmp.exists()) tmp.delete()
            }
        }
        _events.value = emptyList()
    }

    private fun writeAtomically(events: List<ImportedSensorEvent>) {
        val target = storeFile
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        val content = SensorEventCodec.encodeCompact(events, SensorEventCodec.MAX_CONFIGURABLE_EVENTS)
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
        private const val FILE_NAME = "sensor_events.dat"
    }
}
