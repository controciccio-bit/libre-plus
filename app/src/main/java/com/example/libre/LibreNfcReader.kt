package com.example.libre

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.NfcV
import com.example.data.TrendArrow
import kotlin.math.roundToInt

sealed class NfcScanResult {
    data class LibreReadingSuccess(
        val uidHex: String,
        val sensorModel: String,
        val sensorAgeMinutes: Int,
        val sensorStateLabel: String,
        val decodedGlucoseMgDl: Int?,
        val trendArrow: TrendArrow,
        val isEncryptedLibre2: Boolean
    ) : NfcScanResult()

    data class Error(val message: String) : NfcScanResult()
}

/**
 * Lettore NFC per sensori FreeStyle Libre e FreeStyle Libre 2.
 */
class LibreNfcReader(
    private val onResult: (NfcScanResult) -> Unit
) : NfcAdapter.ReaderCallback {

    fun enableReaderMode(activity: Activity): Boolean {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return false
        if (!adapter.isEnabled) return false
        val flags = NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        adapter.enableReaderMode(activity, this, flags, null)
        return true
    }

    fun disableReaderMode(activity: Activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        runCatching { adapter.disableReaderMode(activity) }
    }

    override fun onTagDiscovered(tag: Tag) {
        val nfcv = NfcV.get(tag)
        if (nfcv == null) {
            onResult(NfcScanResult.Error("Sensore non compatibile con FreeStyle Libre."))
            return
        }

        val uid = tag.id
        val uidHex = uid.reversedArray().joinToString("") { "%02X".format(it) }

        runCatching {
            nfcv.connect()

            val patchInfoCmd = byteArrayOf(0x02, 0xA1.toByte(), 0x07)
            val patchInfoResp = runCatching { nfcv.transceive(patchInfoCmd) }.getOrNull()

            val isTiSensor = uid.size >= 2 &&
                uid[uid.size - 1] == 0xE0.toByte() &&
                uid[uid.size - 2] == 0x07.toByte()

            val patchByte = if (patchInfoResp != null && patchInfoResp.size >= 2) {
                patchInfoResp[1].toInt() and 0xFF
            } else {
                -1
            }

            val isLibre2 = patchByte in listOf(0x9D, 0xE5, 0xC5, 0x76, 0xDF) &&
                patchInfoResp != null && patchInfoResp.size >= 4 &&
                (patchByte != 0xDF || (patchInfoResp[2].toInt() and 0xFF) != 0x00)

            val sensorModel = when {
                isLibre2 -> "FreeStyle Libre 2"
                isTiSensor -> "FreeStyle Libre"
                else -> "Sensore FreeStyle"
            }

            val fram = ByteArray(43 * 8)
            var blocksRead = 0
            for (block in 0 until 43) {
                val readCmd = byteArrayOf(
                    0x22,
                    0x20,
                    uid[0], uid[1], uid[2], uid[3], uid[4], uid[5], uid[6], uid[7],
                    block.toByte()
                )
                val resp = nfcv.transceive(readCmd)
                if (resp.size >= 9 && resp[0] == 0x00.toByte()) {
                    System.arraycopy(resp, 1, fram, block * 8, 8)
                    blocksRead++
                } else {
                    break
                }
            }

            nfcv.close()

            if (blocksRead < 40) {
                onResult(
                    NfcScanResult.Error("Avvicina il telefono al sensore e tienilo fermo per 1 secondo.")
                )
                return
            }

            val statusByte = fram[4].toInt() and 0xFF
            val stateLabel = when (statusByte) {
                0x01 -> "Sensore pronto"
                0x02 -> "In riscaldamento"
                0x03 -> "Sensore attivo"
                0x04 -> "Sensore scaduto"
                0x05 -> "Sensore terminato"
                else -> "Sensore rilevato"
            }

            val ageMinutes = ((fram[317].toInt() and 0xFF) shl 8) or (fram[316].toInt() and 0xFF)

            if (isLibre2) {
                onResult(
                    NfcScanResult.LibreReadingSuccess(
                        uidHex = uidHex,
                        sensorModel = sensorModel,
                        sensorAgeMinutes = ageMinutes,
                        sensorStateLabel = stateLabel,
                        decodedGlucoseMgDl = null,
                        trendArrow = TrendArrow.UNKNOWN,
                        isEncryptedLibre2 = true
                    )
                )
            } else {
                val decoded = decodeUnencryptedLibreFram(fram)
                onResult(
                    NfcScanResult.LibreReadingSuccess(
                        uidHex = uidHex,
                        sensorModel = sensorModel,
                        sensorAgeMinutes = ageMinutes,
                        sensorStateLabel = stateLabel,
                        decodedGlucoseMgDl = decoded?.first,
                        trendArrow = decoded?.second ?: TrendArrow.UNKNOWN,
                        isEncryptedLibre2 = false
                    )
                )
            }
        }.onFailure {
            runCatching { nfcv.close() }
            onResult(NfcScanResult.Error("Lettura interrotta. Riposiziona il telefono sul sensore."))
        }
    }

    private fun decodeUnencryptedLibreFram(fram: ByteArray): Pair<Int, TrendArrow>? {
        val trendIndex = fram[26].toInt() and 0xFF
        if (trendIndex !in 0..15) return null
        val prevIndex = (trendIndex + 15) % 16
        val olderIndex = (trendIndex + 12) % 16

        fun readRawAt(slot: Int): Int {
            val offset = 28 + slot * 6
            val low = fram[offset].toInt() and 0xFF
            val high = fram[offset + 1].toInt() and 0x1F
            return (high shl 8) or low
        }

        val currentRaw = readRawAt(prevIndex)
        val olderRaw = readRawAt(olderIndex)
        if (currentRaw <= 0) return null

        val mgDl = (currentRaw / 8.5).roundToInt().coerceIn(20, 600)
        val olderMgDl = (olderRaw / 8.5).roundToInt().coerceIn(20, 600)
        val slopePerMin = (mgDl - olderMgDl) / 3.0
        val arrow = LibreNotificationParser.slopeToTrendArrow(slopePerMin)
        return mgDl to arrow
    }
}
