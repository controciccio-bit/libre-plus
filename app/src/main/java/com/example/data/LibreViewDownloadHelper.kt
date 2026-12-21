package com.example.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import com.example.data.MiniJson.optLong
import com.example.data.MiniJson.optString
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import kotlin.math.abs

data class DiscoveredCsvCandidate(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val mimeType: String? = null
)

data class LastImportedSensorFile(
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val importedAtMillis: Long
) {
    fun matches(candidate: DiscoveredCsvCandidate): Boolean {
        if (fileName.isBlank()) return false
        return fileName == candidate.displayName &&
            sizeBytes == candidate.sizeBytes &&
            abs(lastModifiedMillis - candidate.lastModifiedMillis) <= 1_000L
    }

    companion object {
        fun encode(record: LastImportedSensorFile): String {
            return MiniJson.encode(
                linkedMapOf<String, Any?>(
                    "fileName" to record.fileName,
                    "sizeBytes" to record.sizeBytes,
                    "lastModifiedMillis" to record.lastModifiedMillis,
                    "importedAtMillis" to record.importedAtMillis
                )
            )
        }

        fun decode(raw: String?): LastImportedSensorFile? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = MiniJson.parseObject(raw)
                val name = obj.optString("fileName").trim()
                if (name.isEmpty()) return@runCatching null
                val size = obj.optLong("sizeBytes", -1L).takeIf { it >= 0L } ?: return@runCatching null
                val modified = obj.optLong("lastModifiedMillis", -1L).takeIf { it >= 0L } ?: return@runCatching null
                val importedAt = obj.optLong("importedAtMillis", 0L)
                LastImportedSensorFile(
                    fileName = name,
                    sizeBytes = size,
                    lastModifiedMillis = modified,
                    importedAtMillis = importedAt
                )
            }.getOrNull()
        }
    }
}

sealed interface LibreViewScanOutcome {
    data object FolderNotConfigured : LibreViewScanOutcome
    data object PermissionRevoked : LibreViewScanOutcome
    data object NoNewCsvFound : LibreViewScanOutcome
    data class SingleCandidate(
        val candidate: DiscoveredCsvCandidate,
        val isAlreadyImportedFile: Boolean
    ) : LibreViewScanOutcome
    data class MultipleCandidates(
        val candidates: List<DiscoveredCsvCandidate>
    ) : LibreViewScanOutcome
}

object LibreViewDownloadHelper {
    const val LIBREVIEW_HOME_URL = "https://www.libreview.com"
    const val CLOCK_TOLERANCE_MS = 5_000L
    const val HEADER_PEEK_MAX_LINES = 25

    fun isCandidateCsvFileNameOrMime(displayName: String, mimeType: String?): Boolean {
        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) return false
        val lowerName = displayName.trim().lowercase(Locale.ROOT)
        val lowerMime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (lowerName.endsWith(".csv")) return true
        if (lowerMime in setOf("text/csv", "text/comma-separated-values", "application/csv", "application/vnd.ms-excel")) {
            return true
        }
        if ((lowerName.endsWith(".txt") || lowerMime == "text/plain") && isLikelyLibreViewFileName(lowerName)) {
            return true
        }
        return false
    }

    fun isLikelyLibreViewFileName(displayName: String): Boolean {
        val lower = displayName.lowercase(Locale.ROOT)
        return lower.contains("glucose") ||
            lower.contains("glucosio") ||
            lower.contains("libre") ||
            lower.contains("freestyle") ||
            lower.contains("cgm") ||
            lower.contains("glicemia")
    }

    fun selectRecentCandidates(
        candidates: List<DiscoveredCsvCandidate>,
        browserOpenedAtMillis: Long,
        lastImported: LastImportedSensorFile?,
        headerVerifier: (DiscoveredCsvCandidate) -> Boolean
    ): LibreViewScanOutcome {
        val minAllowedTimestamp = (browserOpenedAtMillis - CLOCK_TOLERANCE_MS).coerceAtLeast(0L)
        val recentCompatible = candidates
            .asSequence()
            .filter { isCandidateCsvFileNameOrMime(it.displayName, it.mimeType) }
            .filter { it.lastModifiedMillis >= minAllowedTimestamp }
            .filter { isLikelyLibreViewFileName(it.displayName) || headerVerifier(it) }
            .sortedByDescending { it.lastModifiedMillis }
            .toList()

        return when {
            recentCompatible.isEmpty() -> LibreViewScanOutcome.NoNewCsvFound
            recentCompatible.size == 1 -> {
                val single = recentCompatible.first()
                LibreViewScanOutcome.SingleCandidate(
                    candidate = single,
                    isAlreadyImportedFile = lastImported?.matches(single) == true
                )
            }
            else -> LibreViewScanOutcome.MultipleCandidates(recentCompatible)
        }
    }

    fun initialDownloadTreeUriHint(): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        return runCatching {
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Download"
            )
        }.getOrNull()
    }

    fun describeTreeUri(uri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        return when {
            docId.equals("primary:Download", ignoreCase = true) ||
                docId.equals("primary:Downloads", ignoreCase = true) -> "Cartella Download"
            docId.startsWith("primary:") -> "Cartella: ${docId.removePrefix("primary:")}"
            docId.isNotBlank() -> "Cartella: $docId"
            else -> uri.lastPathSegment?.substringAfterLast(':')?.ifBlank { null }?.let { "Cartella: $it" }
                ?: "Cartella selezionata"
        }
    }

    fun hasPersistedReadPermission(context: Context, treeUri: Uri): Boolean {
        return runCatching {
            context.contentResolver.persistedUriPermissions.any { perm ->
                perm.uri == treeUri && perm.isReadPermission
            }
        }.getOrDefault(false)
    }

    fun scanDownloadTree(
        context: Context,
        treeUri: Uri,
        browserOpenedAtMillis: Long,
        lastImported: LastImportedSensorFile?
    ): LibreViewScanOutcome {
        if (!hasPersistedReadPermission(context, treeUri)) {
            return LibreViewScanOutcome.PermissionRevoked
        }

        val resolver = context.contentResolver
        return try {
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE
            )

            val discovered = mutableListOf<DiscoveredCsvCandidate>()
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val modIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = cursor.getString(mimeIdx)
                    val lastMod = if (cursor.isNull(modIdx)) 0L else cursor.getLong(modIdx)
                    val size = if (cursor.isNull(sizeIdx)) 0L else cursor.getLong(sizeIdx)

                    if (!isCandidateCsvFileNameOrMime(name, mime)) continue
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    discovered.add(
                        DiscoveredCsvCandidate(
                            uriString = docUri.toString(),
                            displayName = name,
                            sizeBytes = size,
                            lastModifiedMillis = lastMod,
                            mimeType = mime
                        )
                    )
                }
            } ?: return LibreViewScanOutcome.PermissionRevoked

            selectRecentCandidates(
                candidates = discovered,
                browserOpenedAtMillis = browserOpenedAtMillis,
                lastImported = lastImported,
                headerVerifier = { candidate ->
                    peekHeaderLines(context, Uri.parse(candidate.uriString))?.let { lines ->
                        SensorImportParser.isValidCsvHeaderSample(lines)
                    } == true
                }
            )
        } catch (_: SecurityException) {
            LibreViewScanOutcome.PermissionRevoked
        } catch (_: Exception) {
            LibreViewScanOutcome.NoNewCsvFound
        }
    }

    private fun peekHeaderLines(context: Context, docUri: Uri): List<String>? {
        return runCatching {
            context.contentResolver.openInputStream(docUri)?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8), 4096).use { reader ->
                    val lines = ArrayList<String>(HEADER_PEEK_MAX_LINES)
                    var count = 0
                    var line: String? = null
                    while (count < HEADER_PEEK_MAX_LINES && reader.readLine().also { line = it } != null) {
                        lines.add(line ?: break)
                        count++
                    }
                    lines
                }
            }
        }.getOrNull()
    }

    fun formatFileSizeIt(sizeBytes: Long): String {
        if (sizeBytes <= 0L) return "dimensione n/d"
        return when {
            sizeBytes < 1024L -> "$sizeBytes B"
            sizeBytes < 1024L * 1024L -> "${(sizeBytes / 1024.0).toInt().coerceAtLeast(1)} KB"
            else -> String.format(Locale.ITALY, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
        }
    }
}
