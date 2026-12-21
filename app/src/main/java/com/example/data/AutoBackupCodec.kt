package com.example.data

import com.example.data.MiniJson.optLong
import com.example.data.MiniJson.optString
import java.security.MessageDigest

data class AutoBackupEnvelope(
    val createdAtMillis: Long,
    val sha256: String,
    val payloadJson: String
)

object AutoBackupCodec {
    fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(content.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun wrapWithChecksum(
        payloadJson: String,
        createdAtMillis: Long = System.currentTimeMillis()
    ): String {
        val hash = sha256Hex(payloadJson)
        val envelope = linkedMapOf<String, Any?>(
            "envelopeVersion" to 1,
            "createdAtMillis" to createdAtMillis,
            "sha256" to hash,
            "payloadJson" to payloadJson
        )
        return MiniJson.encode(envelope, pretty = true)
    }

    fun parseAndVerify(rawText: String): Result<GlucoPulseBackupPayload> = runCatching {
        val trimmed = rawText.trim()
        require(trimmed.isNotEmpty()) { "Copia automatica vuota." }
        val root = MiniJson.parseObject(trimmed)
        val expectedHash = root.optString("sha256").trim()
        val payloadJson = root.optString("payloadJson")
        if (expectedHash.isNotEmpty() && payloadJson.isNotEmpty()) {
            val actualHash = sha256Hex(payloadJson)
            require(actualHash.equals(expectedHash, ignoreCase = true)) {
                "Verifica integrità fallita: la copia automatica risulta alterata o corrotta."
            }
            BackupManager.parseAndValidateBackup(payloadJson).getOrThrow()
        } else {
            // Backward-compatible direct BackupManager JSON
            BackupManager.parseAndValidateBackup(trimmed).getOrThrow()
        }
    }

    fun extractTimestamp(rawText: String): Long? = runCatching {
        val root = MiniJson.parseObject(rawText.trim())
        root.optLong("createdAtMillis", 0L).takeIf { it > 0L }
    }.getOrNull()
}
