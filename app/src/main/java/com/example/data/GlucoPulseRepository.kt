package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class GlucoPulseRepository(
    private val mealLogDao: MealLogDao,
    val preferences: TherapyPreferences,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(
        context: Context,
        mealLogDao: MealLogDao,
        preferences: TherapyPreferences
    ) : this(
        mealLogDao = mealLogDao,
        preferences = preferences,
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    companion object {
        private const val TAG = "GlucoPulseRepository"
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Devi accedere con Google per salvare i dati nel cloud.")
    }

    private fun mealLogsCollection(uid: String) =
        db.collection("users").document(uid).collection("meal_logs")

    private fun therapySettingsDoc(uid: String) =
        db.collection("users").document(uid).collection("settings").document("therapy")

    fun observeUserMealLogs(userId: String): Flow<List<MealLogEntity>> = flow {
        if (userId.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$userId/meal_logs"
        emitAll(
            mealLogsCollection(userId)
                .orderBy("timestampMillis", Query.Direction.DESCENDING)
                .limit(200)
                .snapshots()
                .map { snapshot ->
                    val mapped = snapshot.toObjects(
                        FirestoreMealLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).map { it.toMealLogEntity() }
                    runCatching { mirrorCloudLogsToLocal(mapped) }
                    mapped
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getAllLocalLogs(): List<MealLogEntity> = mealLogDao.getAllLogs()

    suspend fun getLocalLogByCloudId(cloudId: String): MealLogEntity? {
        if (cloudId.isBlank()) return null
        return if (cloudId.startsWith("local_")) {
            val id = cloudId.removePrefix("local_").toLongOrNull() ?: return null
            mealLogDao.getAllLogs().firstOrNull { it.id == id }
        } else {
            mealLogDao.getByCloudId(cloudId)
        }
    }

    private suspend fun mirrorCloudLogsToLocal(cloudLogs: List<MealLogEntity>) {
        // Keep any offline-created entries that haven't been pushed to Firestore yet
        val pending = mealLogDao.getPendingSyncLogs()
        mealLogDao.deleteAllCloudSynced()
        if (cloudLogs.isNotEmpty()) {
            mealLogDao.insertAll(cloudLogs.map { it.copy(syncPending = false) })
        }
        if (pending.isNotEmpty()) {
            val cloudIds = cloudLogs.map { it.cloudId }.toSet()
            pending.filterNot { it.cloudId in cloudIds }.forEach { mealLogDao.insert(it) }
        }
    }

    suspend fun syncPendingLocalLogs(userId: String): Int {
        val uid = auth.currentUser?.uid?.takeIf { it == userId && it.isNotBlank() } ?: return 0
        val pending = mealLogDao.getPendingSyncLogs()
        if (pending.isEmpty()) return 0
        var synced = 0
        for (entry in pending) {
            try {
                if (entry.cloudId.isBlank() || entry.cloudId.startsWith("local_")) {
                    val docRef = mealLogsCollection(uid).document()
                    docRef.set(buildCreateMealLogPayload(uid, entry)).await()
                    mealLogDao.deleteById(entry.id)
                    mealLogDao.insert(
                        entry.copy(
                            id = FirestoreMealLog.stableNumericId(docRef.id),
                            cloudId = docRef.id,
                            syncPending = false
                        )
                    )
                } else {
                    mealLogsCollection(uid).document(entry.cloudId)
                        .set(buildCreateMealLogPayload(uid, entry))
                        .await()
                    mealLogDao.insert(entry.copy(syncPending = false))
                }
                synced++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Offline log sync deferred for ${entry.id}", e)
            }
        }
        return synced
    }

    fun observeUserSettings(userId: String): Flow<TherapySettings> = flow {
        if (userId.isBlank()) {
            emitAll(preferences.settingsFlow)
            return@flow
        }
        val path = "users/$userId/settings/therapy"
        val fallbackLocal = preferences.getCurrentSettings()
        emitAll(
            therapySettingsDoc(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        val cloud = snapshot.toObject(
                            FirestoreTherapySettings::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )?.toTherapySettings()
                        if (cloud != null) {
                            preferences.saveFullSettings(cloud)
                            cloud
                        } else {
                            fallbackLocal
                        }
                    } else {
                        fallbackLocal
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun migrateLocalDataToCloudIfNeeded(userId: String): Result<Int> {
        var currentPath = "users/$userId/meal_logs"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Account utente cambiato durante la migrazione." }

            var migratedCount = 0
            val localLogs = mealLogDao.getAllLogs()
            for (local in localLogs) {
                if (local.cloudId.isBlank()) {
                    val docRef = mealLogsCollection(uid).document()
                    currentPath = docRef.path
                    val payload = buildCreateMealLogPayload(uid, local)
                    docRef.set(payload).await()
                    migratedCount++
                }
                mealLogDao.deleteById(local.id)
            }

            currentPath = "users/$uid/settings/therapy"
            val settingsDoc = therapySettingsDoc(uid)
            val existingSettings = settingsDoc.get().await()
            if (!existingSettings.exists()) {
                val localSettings = preferences.getCurrentSettings()
                settingsDoc.set(buildCreateSettingsPayload(uid, localSettings)).await()
            }

            Result.success(migratedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Log.w(TAG, "Local-to-cloud migration deferred", e)
            Result.failure(e)
        }
    }

    suspend fun saveMealLog(entry: MealLogEntity): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs"
        return try {
            val uid = requireUserId()
            val docRef = mealLogsCollection(uid).document()
            docPath = docRef.path
            val payload = buildCreateMealLogPayload(uid, entry)
            docRef.set(payload).await()
            val mirrored = entry.copy(
                id = FirestoreMealLog.stableNumericId(docRef.id),
                cloudId = docRef.id,
                syncPending = false
            )
            runCatching { mealLogDao.insert(mirrored) }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline-first fallback: always save locally so diary, IOB, and alarms never fail offline
            val localId = runCatching {
                mealLogDao.insert(entry.copy(id = 0L, cloudId = "", syncPending = true))
            }.getOrNull()
            if (localId != null && localId > 0L) {
                val localKey = "local_$localId"
                runCatching {
                    mealLogDao.insert(entry.copy(id = localId, cloudId = localKey, syncPending = true))
                }
                Log.w(TAG, "Saved offline as $localKey (Firestore unavailable: ${e.message})")
                return Result.success(localKey)
            }
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveMealLog(
        title: String,
        recognizedItemsSummary: String,
        estimatedCarbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseMgDl: Int?,
        usedCamera: Boolean,
        note: String,
        timestampMillis: Long = System.currentTimeMillis(),
        structuredNotes: String = "",
        ketonesMmolL: Double? = null,
        illnessDetails: String = ""
    ): Result<String> = saveMealLog(
        MealLogEntity(
            title = title,
            recognizedItemsSummary = recognizedItemsSummary,
            estimatedCarbsGrams = estimatedCarbsGrams,
            insulinUnits = insulinUnits,
            category = category,
            glucoseMgDl = glucoseMgDl,
            usedCamera = usedCamera,
            note = note,
            timestampMillis = timestampMillis,
            structuredNotes = structuredNotes,
            ketonesMmolL = ketonesMmolL?.takeIf { it in 0.0..15.0 },
            illnessDetails = illnessDetails.trim().take(300)
        )
    )

    suspend fun getMealLogByCloudId(userId: String, cloudId: String): MealLogEntity? {
        if (userId.isBlank() || cloudId.isBlank()) return null
        val path = "users/$userId/meal_logs/$cloudId"
        return try {
            val snap = mealLogsCollection(userId).document(cloudId).get().await()
            if (!snap.exists()) return null
            snap.toObject(
                FirestoreMealLog::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )?.toMealLogEntity()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            null
        }
    }

    suspend fun updateMealLog(entry: MealLogEntity): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs/${entry.cloudId}"
        return try {
            val uid = requireUserId()
            require(entry.cloudId.isNotBlank()) { "ID documento cloud mancante per l'aggiornamento." }
            val docRef = mealLogsCollection(uid).document(entry.cloudId)
            docPath = docRef.path

            val cleanTitle = entry.title.trim().ifBlank { entry.category.labelIt }.take(120)
            val cleanSummary = entry.recognizedItemsSummary.trim().take(500)
            val cleanCarbs = entry.estimatedCarbsGrams.coerceIn(0, 1000).toLong()
            val cleanUnits = entry.insulinUnits.coerceIn(0.0, 200.0)
            val cleanGlucose = entry.glucoseMgDl?.takeIf { it in 20..600 }?.toLong()
            val cleanNote = entry.note.trim().take(500)
            val cleanTimestamp = entry.timestampMillis.coerceAtLeast(1L)

            val updatePayload = mutableMapOf<String, Any>(
                "title" to cleanTitle,
                "recognizedItemsSummary" to cleanSummary,
                "estimatedCarbsGrams" to cleanCarbs,
                "insulinUnits" to cleanUnits,
                "category" to entry.category.name,
                "note" to cleanNote,
                "timestampMillis" to cleanTimestamp,
                "isExtendedBolus" to entry.isExtendedBolus,
                "immediatePercent" to entry.immediatePercent.coerceIn(0, 100).toLong(),
                "immediateUnits" to entry.immediateUnits.coerceIn(0.0, 200.0),
                "extendedUnits" to entry.extendedUnits.coerceIn(0.0, 200.0),
                "extendedDurationHours" to entry.extendedDurationHours.coerceIn(0, 3).toLong(),
                "secondPartStatus" to entry.secondPartStatus.name,
                "secondPartLog" to entry.secondPartLog.trim().take(500),
                "deliveryModeUsed" to entry.deliveryModeUsed.name,
                "twoHourReminderScheduled" to entry.twoHourReminderScheduled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanGlucose != null) {
                updatePayload["glucoseMgDl"] = cleanGlucose
            } else {
                updatePayload["glucoseMgDl"] = FieldValue.delete()
            }
            if (entry.secondPartScheduledAtMillis != null && entry.secondPartScheduledAtMillis > 0L) {
                updatePayload["secondPartScheduledAtMillis"] = entry.secondPartScheduledAtMillis
            } else {
                updatePayload["secondPartScheduledAtMillis"] = FieldValue.delete()
            }
            if (entry.secondPartActionAtMillis != null && entry.secondPartActionAtMillis > 0L) {
                updatePayload["secondPartActionAtMillis"] = entry.secondPartActionAtMillis
            } else {
                updatePayload["secondPartActionAtMillis"] = FieldValue.delete()
            }
            val cleanPost2h = entry.postMealGlucose2hMgDl?.takeIf { it in 20..600 }?.toLong()
            if (cleanPost2h != null) {
                updatePayload["postMealGlucose2hMgDl"] = cleanPost2h
            } else {
                updatePayload["postMealGlucose2hMgDl"] = FieldValue.delete()
            }
            if (entry.postMealGlucose2hAtMillis != null && entry.postMealGlucose2hAtMillis > 0L) {
                updatePayload["postMealGlucose2hAtMillis"] = entry.postMealGlucose2hAtMillis
            } else {
                updatePayload["postMealGlucose2hAtMillis"] = FieldValue.delete()
            }
            val cleanMin = entry.carbsUncertaintyMinGrams?.takeIf { it in 0..1000 }?.toLong()
            val cleanMax = entry.carbsUncertaintyMaxGrams?.takeIf { it in 0..1500 }?.toLong()
            if (cleanMin != null && cleanMax != null) {
                updatePayload["carbsUncertaintyMinGrams"] = cleanMin
                updatePayload["carbsUncertaintyMaxGrams"] = cleanMax
            } else {
                updatePayload["carbsUncertaintyMinGrams"] = FieldValue.delete()
                updatePayload["carbsUncertaintyMaxGrams"] = FieldValue.delete()
            }
            val cleanStructuredNotes = entry.structuredNotes.trim().take(100)
            if (cleanStructuredNotes.isNotEmpty()) {
                updatePayload["structuredNotes"] = cleanStructuredNotes
            } else {
                updatePayload["structuredNotes"] = FieldValue.delete()
            }
            val cleanPred2h = entry.predictedGlucose2hMgDl?.takeIf { it in 20..600 }?.toLong()
            if (cleanPred2h != null) {
                updatePayload["predictedGlucose2hMgDl"] = cleanPred2h
            } else {
                updatePayload["predictedGlucose2hMgDl"] = FieldValue.delete()
            }
            val cleanKetones = entry.ketonesMmolL?.takeIf { !it.isNaN() && it in 0.0..15.0 }
            if (cleanKetones != null) {
                updatePayload["ketonesMmolL"] = cleanKetones
            } else {
                updatePayload["ketonesMmolL"] = FieldValue.delete()
            }
            val cleanIllness = entry.illnessDetails.trim().take(300)
            if (cleanIllness.isNotEmpty()) {
                updatePayload["illnessDetails"] = cleanIllness
            } else {
                updatePayload["illnessDetails"] = FieldValue.delete()
            }

            docRef.update(updatePayload).await()
            runCatching { mealLogDao.insert(entry) }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordSecondPartOutcome(
        entry: MealLogEntity,
        action: SecondPartAction,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<MealLogEntity> {
        val updated = SecondPartOutcomeHelper.applyAction(entry, action, nowMillis)
        runCatching { mealLogDao.insert(updated) }
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs/${entry.cloudId}"
        return try {
            val uid = requireUserId()
            require(entry.cloudId.isNotBlank()) { "ID documento cloud mancante." }
            val docRef = mealLogsCollection(uid).document(entry.cloudId)
            docPath = docRef.path
            val payload = mutableMapOf<String, Any>(
                "secondPartStatus" to updated.secondPartStatus.name,
                "secondPartActionAtMillis" to (updated.secondPartActionAtMillis ?: nowMillis),
                "secondPartLog" to updated.secondPartLog.trim().take(500),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            updated.secondPartScheduledAtMillis?.takeIf { it > 0L }?.let {
                payload["secondPartScheduledAtMillis"] = it
            }
            docRef.update(payload).await()
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markSecondPartExpired(
        entry: MealLogEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<MealLogEntity> {
        val updated = SecondPartOutcomeHelper.markExpired(entry, nowMillis)
        if (updated == entry) return Result.success(entry)
        runCatching { mealLogDao.insert(updated) }
        if (entry.cloudId.isBlank() || entry.cloudId.startsWith("local_")) {
            return Result.success(updated)
        }
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() } ?: return Result.success(updated)
        val docPath = "users/$uid/meal_logs/${entry.cloudId}"
        return try {
            mealLogsCollection(uid).document(entry.cloudId).update(
                mapOf(
                    "secondPartStatus" to updated.secondPartStatus.name,
                    "secondPartActionAtMillis" to (updated.secondPartActionAtMillis ?: nowMillis),
                    "secondPartLog" to updated.secondPartLog.trim().take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordPostMealGlucose2h(
        cloudId: String,
        glucoseMgDl: Int,
        recordedAtMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs/$cloudId"
        return try {
            val uid = requireUserId()
            require(cloudId.isNotBlank()) { "ID documento cloud mancante." }
            val safeGlucose = glucoseMgDl.coerceIn(20, 600).toLong()
            val docRef = mealLogsCollection(uid).document(cloudId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "postMealGlucose2hMgDl" to safeGlucose,
                    "postMealGlucose2hAtMillis" to recordedAtMillis.coerceAtLeast(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            mealLogDao.getByCloudId(cloudId)?.let { local ->
                runCatching {
                    mealLogDao.insert(
                        local.copy(
                            postMealGlucose2hMgDl = safeGlucose.toInt(),
                            postMealGlucose2hAtMillis = recordedAtMillis.coerceAtLeast(1L)
                        )
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val local = getLocalLogByCloudId(cloudId)
            if (local != null) {
                runCatching {
                    mealLogDao.insert(
                        local.copy(
                            postMealGlucose2hMgDl = glucoseMgDl.coerceIn(20, 600),
                            postMealGlucose2hAtMillis = recordedAtMillis.coerceAtLeast(1L),
                            syncPending = true
                        )
                    )
                }
                return Result.success(Unit)
            }
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordHypoRecheckGlucose(
        cloudId: String,
        glucoseMgDl: Int,
        recordedAtMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        val safeGlucose = glucoseMgDl.coerceIn(20, 600)
        val local = getLocalLogByCloudId(cloudId)
        if (local != null) {
            runCatching {
                mealLogDao.insert(
                    local.copy(
                        hypoRecheckGlucoseMgDl = safeGlucose,
                        hypoRecheckAtMillis = recordedAtMillis.coerceAtLeast(1L),
                        syncPending = cloudId.startsWith("local_")
                    )
                )
            }
        }
        if (cloudId.isBlank() || cloudId.startsWith("local_")) return Result.success(Unit)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs/$cloudId"
        return try {
            val uid = requireUserId()
            val docRef = mealLogsCollection(uid).document(cloudId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "hypoRecheckGlucoseMgDl" to safeGlucose.toLong(),
                    "hypoRecheckAtMillis" to recordedAtMillis.coerceAtLeast(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (local != null) {
                runCatching {
                    mealLogDao.insert(
                        local.copy(
                            hypoRecheckGlucoseMgDl = safeGlucose,
                            hypoRecheckAtMillis = recordedAtMillis.coerceAtLeast(1L),
                            syncPending = true
                        )
                    )
                }
                return Result.success(Unit)
            }
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun getRecentLogsSince(userId: String, sinceMillis: Long): List<MealLogEntity> {
        val path = "users/$userId/meal_logs"
        return try {
            if (userId.isBlank()) return emptyList()
            mealLogsCollection(userId)
                .orderBy("timestampMillis", Query.Direction.DESCENDING)
                .limit(200)
                .get()
                .await()
                .toObjects(
                    FirestoreMealLog::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                .map { it.toMealLogEntity() }
                .filter { it.timestampMillis >= sinceMillis }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            emptyList()
        }
    }

    suspend fun deleteLog(entry: MealLogEntity): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs/${entry.cloudId}"
        return try {
            val uid = requireUserId()
            require(entry.cloudId.isNotBlank()) { "ID documento cloud mancante per l'eliminazione." }
            val docRef = mealLogsCollection(uid).document(entry.cloudId)
            docPath = docRef.path
            docRef.delete().await()
            runCatching { mealLogDao.deleteByCloudId(entry.cloudId) }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearAllLogs(): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs"
        return try {
            val uid = requireUserId()
            val collectionRef = mealLogsCollection(uid)
            path = collectionRef.path
            val snapshot = collectionRef.get().await()
            val docs = snapshot.documents
            for (chunk in docs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            mealLogDao.deleteAll()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun restoreBackup(backup: GlucoPulseBackupPayload): Result<Int> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/therapy"
        return try {
            val uid = requireUserId()
            val sanitizedSettings = backup.settings.copy(
                carbRatioSchedules = sanitizeSchedules(backup.settings.carbRatioSchedules),
                extendedBolusPresets = sanitizePresets(backup.settings.extendedBolusPresets)
            )
            preferences.saveFullSettings(sanitizedSettings)

            val settingsRef = therapySettingsDoc(uid)
            val existingSettings = settingsRef.get().await()
            if (existingSettings.exists()) {
                settingsRef.update(buildUpdateSettingsPayload(sanitizedSettings)).await()
            } else {
                settingsRef.set(buildCreateSettingsPayload(uid, sanitizedSettings)).await()
            }

            // Replace diary entries atomically per batch
            val col = mealLogsCollection(uid)
            path = col.path
            val oldDocs = col.get().await().documents
            for (chunk in oldDocs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            mealLogDao.deleteAll()

            var restored = 0
            for (chunk in backup.mealLogs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { log ->
                    val docRef = col.document()
                    batch.set(docRef, buildCreateMealLogPayload(uid, log))
                    restored++
                }
                batch.commit().await()
            }
            Result.success(restored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveParameters(
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit,
        carbRatioSchedules: List<CarbRatioSchedule> = emptyList(),
        useInsulinPump: Boolean? = null,
        highDoseConfirmationThresholdUnits: Double? = null,
        enableTwoHourGlucoseReminder: Boolean? = null,
        extendedBolusPresets: List<ExtendedBolusPreset>? = null
    ): Result<Unit> {
        val currentLocal = preferences.getCurrentSettings()
        val updated = TherapySettings(
            glucoseUnit = glucoseUnit,
            carbRatioGramsPerUnit = carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
            correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0),
            targetGlucoseMgDl = targetGlucoseMgDl.coerceIn(70, 200),
            roundingStep = roundingStep,
            insulinDurationHours = currentLocal.insulinDurationHours.coerceIn(3, 6),
            carbRatioSchedules = sanitizeSchedules(carbRatioSchedules),
            useInsulinPump = useInsulinPump ?: currentLocal.useInsulinPump,
            highDoseConfirmationThresholdUnits = (highDoseConfirmationThresholdUnits
                ?: currentLocal.highDoseConfirmationThresholdUnits).coerceIn(1.0, 100.0),
            enableTwoHourGlucoseReminder = enableTwoHourGlucoseReminder
                ?: currentLocal.enableTwoHourGlucoseReminder,
            extendedBolusPresets = sanitizePresets(
                extendedBolusPresets ?: currentLocal.extendedBolusPresets
            )
        )
        preferences.saveFullSettings(updated)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/therapy"
        return try {
            val uid = requireUserId()
            val docRef = therapySettingsDoc(uid)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(buildUpdateSettingsPayload(updated)).await()
            } else {
                docRef.set(buildCreateSettingsPayload(uid, updated)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveExtendedBolusPresets(presets: List<ExtendedBolusPreset>): Result<Unit> {
        val clean = sanitizePresets(presets)
        preferences.saveExtendedBolusPresets(clean)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/therapy"
        return try {
            val uid = requireUserId()
            val docRef = therapySettingsDoc(uid)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "extendedBolusPresets" to serializePresets(clean),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val local = preferences.getCurrentSettings().copy(extendedBolusPresets = clean)
                docRef.set(buildCreateSettingsPayload(uid, local)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveSafetyAndModePreferences(
        useInsulinPump: Boolean,
        highDoseThresholdUnits: Double,
        enableTwoHourGlucoseReminder: Boolean,
        antiStackingThresholdUnits: Double? = null
    ): Result<Unit> {
        val clampedThreshold = highDoseThresholdUnits.coerceIn(1.0, 100.0)
        val clampedAntiStack = (antiStackingThresholdUnits ?: preferences.getCurrentSettings().antiStackingIobThresholdUnits)
            .coerceIn(0.1, 50.0)
        preferences.saveSafetyAndModePreferences(
            useInsulinPump = useInsulinPump,
            highDoseThresholdUnits = clampedThreshold,
            enableTwoHourGlucoseReminder = enableTwoHourGlucoseReminder,
            antiStackingThresholdUnits = clampedAntiStack
        )
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/therapy"
        return try {
            val uid = requireUserId()
            val docRef = therapySettingsDoc(uid)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "useInsulinPump" to useInsulinPump,
                        "highDoseConfirmationThresholdUnits" to clampedThreshold,
                        "antiStackingIobThresholdUnits" to clampedAntiStack,
                        "enableTwoHourGlucoseReminder" to enableTwoHourGlucoseReminder,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val local = preferences.getCurrentSettings().copy(
                    useInsulinPump = useInsulinPump,
                    highDoseConfirmationThresholdUnits = clampedThreshold,
                    antiStackingIobThresholdUnits = clampedAntiStack,
                    enableTwoHourGlucoseReminder = enableTwoHourGlucoseReminder
                )
                docRef.set(buildCreateSettingsPayload(uid, local)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            // Keep local DataStore success even offline
            Result.success(Unit)
        }
    }

    suspend fun setInsulinDurationHours(hours: Int): Result<Unit> {
        val clamped = hours.coerceIn(3, 6)
        preferences.setInsulinDurationHours(clamped)
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/therapy"
        return try {
            val uid = requireUserId()
            val docRef = therapySettingsDoc(uid)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "insulinDurationHours" to clamped.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val local = preferences.getCurrentSettings().copy(insulinDurationHours = clamped)
                docRef.set(buildCreateSettingsPayload(uid, local)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    private fun buildCreateMealLogPayload(
        userId: String,
        entry: MealLogEntity
    ): Map<String, Any> {
        val cleanTitle = entry.title.trim().ifBlank { entry.category.labelIt }.take(120)
        val cleanSummary = entry.recognizedItemsSummary.trim().take(500)
        val cleanCarbs = entry.estimatedCarbsGrams.coerceIn(0, 1000).toLong()
        val cleanUnits = entry.insulinUnits.coerceIn(0.0, 200.0)
        val cleanGlucose = entry.glucoseMgDl?.takeIf { it in 20..600 }?.toLong()
        val cleanNote = entry.note.trim().take(500)
        val cleanTimestamp = entry.timestampMillis.coerceAtLeast(1L)

        val map = mutableMapOf<String, Any>(
            "userId" to userId,
            "title" to cleanTitle,
            "recognizedItemsSummary" to cleanSummary,
            "estimatedCarbsGrams" to cleanCarbs,
            "insulinUnits" to cleanUnits,
            "category" to entry.category.name,
            "usedCamera" to entry.usedCamera,
            "note" to cleanNote,
            "timestampMillis" to cleanTimestamp,
            "isExtendedBolus" to entry.isExtendedBolus,
            "immediatePercent" to entry.immediatePercent.coerceIn(0, 100).toLong(),
            "immediateUnits" to entry.immediateUnits.coerceIn(0.0, 200.0),
            "extendedUnits" to entry.extendedUnits.coerceIn(0.0, 200.0),
            "extendedDurationHours" to entry.extendedDurationHours.coerceIn(0, 3).toLong(),
            "secondPartStatus" to entry.secondPartStatus.name,
            "secondPartLog" to entry.secondPartLog.trim().take(500),
            "deliveryModeUsed" to entry.deliveryModeUsed.name,
            "twoHourReminderScheduled" to entry.twoHourReminderScheduled,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (cleanGlucose != null) map["glucoseMgDl"] = cleanGlucose
        entry.secondPartScheduledAtMillis?.takeIf { it > 0L }?.let {
            map["secondPartScheduledAtMillis"] = it
        }
        entry.secondPartActionAtMillis?.takeIf { it > 0L }?.let {
            map["secondPartActionAtMillis"] = it
        }
        entry.postMealGlucose2hMgDl?.takeIf { it in 20..600 }?.let {
            map["postMealGlucose2hMgDl"] = it.toLong()
        }
        entry.postMealGlucose2hAtMillis?.takeIf { it > 0L }?.let {
            map["postMealGlucose2hAtMillis"] = it
        }
        val minCho = entry.carbsUncertaintyMinGrams?.takeIf { it in 0..1000 }?.toLong()
        val maxCho = entry.carbsUncertaintyMaxGrams?.takeIf { it in 0..1500 }?.toLong()
        if (minCho != null && maxCho != null) {
            map["carbsUncertaintyMinGrams"] = minCho
            map["carbsUncertaintyMaxGrams"] = maxCho
        }
        if (entry.isHypoEvent) map["isHypoEvent"] = true
        if (entry.hypoTreatmentFood.isNotBlank()) {
            map["hypoTreatmentFood"] = entry.hypoTreatmentFood.trim().take(200)
        }
        entry.hypoTreatmentCarbsGrams?.takeIf { it in 0..200 }?.let {
            map["hypoTreatmentCarbsGrams"] = it.toLong()
        }
        entry.hypoRecheckGlucoseMgDl?.takeIf { it in 20..600 }?.let {
            map["hypoRecheckGlucoseMgDl"] = it.toLong()
        }
        entry.hypoRecheckAtMillis?.takeIf { it > 0L }?.let {
            map["hypoRecheckAtMillis"] = it
        }
        if (entry.hypoRecheckReminderScheduled) map["hypoRecheckReminderScheduled"] = true
        if (entry.structuredNotes.isNotBlank()) {
            map["structuredNotes"] = entry.structuredNotes.trim().take(100)
        }
        entry.predictedGlucose2hMgDl?.takeIf { it in 20..600 }?.let {
            map["predictedGlucose2hMgDl"] = it.toLong()
        }
        entry.ketonesMmolL?.takeIf { !it.isNaN() && it in 0.0..15.0 }?.let {
            map["ketonesMmolL"] = it
        }
        if (entry.illnessDetails.isNotBlank()) {
            map["illnessDetails"] = entry.illnessDetails.trim().take(300)
        }
        return map
    }

    private fun buildCreateSettingsPayload(
        userId: String,
        settings: TherapySettings
    ): Map<String, Any> {
        val cleanSchedules = sanitizeSchedules(settings.carbRatioSchedules)
        val cleanPresets = sanitizePresets(settings.extendedBolusPresets)
        return mapOf(
            "userId" to userId,
            "glucoseUnit" to settings.glucoseUnit.name,
            "carbRatioGramsPerUnit" to settings.carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
            "correctionFactorMgDlPerUnit" to settings.correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0),
            "targetGlucoseMgDl" to settings.targetGlucoseMgDl.coerceIn(70, 200).toLong(),
            "roundingStep" to settings.roundingStep.name,
            "insulinDurationHours" to settings.insulinDurationHours.coerceIn(3, 6).toLong(),
            "carbRatioSchedules" to serializeSchedules(cleanSchedules),
            "useInsulinPump" to settings.useInsulinPump,
            "highDoseConfirmationThresholdUnits" to settings.highDoseConfirmationThresholdUnits.coerceIn(1.0, 100.0),
            "antiStackingIobThresholdUnits" to settings.antiStackingIobThresholdUnits.coerceIn(0.1, 50.0),
            "enableTwoHourGlucoseReminder" to settings.enableTwoHourGlucoseReminder,
            "extendedBolusPresets" to serializePresets(cleanPresets),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    private fun buildUpdateSettingsPayload(settings: TherapySettings): Map<String, Any> {
        val cleanSchedules = sanitizeSchedules(settings.carbRatioSchedules)
        val cleanPresets = sanitizePresets(settings.extendedBolusPresets)
        return mapOf(
            "glucoseUnit" to settings.glucoseUnit.name,
            "carbRatioGramsPerUnit" to settings.carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
            "correctionFactorMgDlPerUnit" to settings.correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0),
            "targetGlucoseMgDl" to settings.targetGlucoseMgDl.coerceIn(70, 200).toLong(),
            "roundingStep" to settings.roundingStep.name,
            "insulinDurationHours" to settings.insulinDurationHours.coerceIn(3, 6).toLong(),
            "carbRatioSchedules" to serializeSchedules(cleanSchedules),
            "useInsulinPump" to settings.useInsulinPump,
            "highDoseConfirmationThresholdUnits" to settings.highDoseConfirmationThresholdUnits.coerceIn(1.0, 100.0),
            "antiStackingIobThresholdUnits" to settings.antiStackingIobThresholdUnits.coerceIn(0.1, 50.0),
            "enableTwoHourGlucoseReminder" to settings.enableTwoHourGlucoseReminder,
            "extendedBolusPresets" to serializePresets(cleanPresets),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    private fun sanitizeSchedules(schedules: List<CarbRatioSchedule>): List<CarbRatioSchedule> {
        return schedules
            .mapNotNull { slot ->
                val cleanLabel = slot.label.trim().take(40)
                val start = slot.startMinutes.coerceIn(0, CarbRatioSchedule.MINUTES_PER_DAY - 1)
                val end = slot.endMinutes.coerceIn(0, CarbRatioSchedule.MINUTES_PER_DAY - 1)
                if (cleanLabel.isEmpty() || start == end) return@mapNotNull null
                CarbRatioSchedule(
                    id = slot.id.trim().ifBlank { "${start}_${end}" }.take(64),
                    label = cleanLabel,
                    startMinutes = start,
                    endMinutes = end,
                    carbRatioGramsPerUnit = slot.carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
                    correctionFactorMgDlPerUnit = slot.correctionFactorMgDlPerUnit?.takeIf { it in 5.0..250.0 },
                    targetGlucoseMgDl = slot.targetGlucoseMgDl?.takeIf { it in 70..200 }
                )
            }
            .take(CarbRatioSchedule.MAX_SCHEDULES)
            .sortedBy { it.startMinutes }
    }

    private fun sanitizePresets(presets: List<ExtendedBolusPreset>): List<ExtendedBolusPreset> {
        return presets
            .filter { !it.isBuiltIn }
            .mapNotNull { preset ->
                val cleanLabel = preset.label.trim().take(40)
                if (cleanLabel.isEmpty()) return@mapNotNull null
                ExtendedBolusPreset(
                    id = preset.id.trim().ifBlank { "custom_${cleanLabel.lowercase().hashCode()}" }.take(64),
                    label = cleanLabel,
                    immediatePercent = preset.immediatePercent.coerceIn(0, 100),
                    durationHours = preset.durationHours.coerceIn(1, 3),
                    isBuiltIn = false
                )
            }
            .take(ExtendedBolusPresets.MAX_CUSTOM_PRESETS)
    }

    private fun serializeSchedules(schedules: List<CarbRatioSchedule>): List<Map<String, Any>> {
        return schedules.take(CarbRatioSchedule.MAX_SCHEDULES).map { slot ->
            val item = mutableMapOf<String, Any>(
                "id" to slot.id.trim().ifBlank { "${slot.startMinutes}_${slot.endMinutes}" }.take(64),
                "label" to slot.label.trim().ifBlank { "Fascia" }.take(40),
                "startMinutes" to slot.startMinutes.coerceIn(0, CarbRatioSchedule.MINUTES_PER_DAY - 1).toLong(),
                "endMinutes" to slot.endMinutes.coerceIn(0, CarbRatioSchedule.MINUTES_PER_DAY - 1).toLong(),
                "carbRatioGramsPerUnit" to slot.carbRatioGramsPerUnit.coerceIn(1.0, 100.0)
            )
            slot.correctionFactorMgDlPerUnit?.takeIf { it in 5.0..250.0 }?.let { isf ->
                item["correctionFactorMgDlPerUnit"] = isf
            }
            slot.targetGlucoseMgDl?.takeIf { it in 70..200 }?.let { target ->
                item["targetGlucoseMgDl"] = target.toLong()
            }
            item
        }
    }

    private fun serializePresets(presets: List<ExtendedBolusPreset>): List<Map<String, Any>> {
        return presets.take(ExtendedBolusPresets.MAX_CUSTOM_PRESETS).map { preset ->
            mapOf(
                "id" to preset.id.trim().ifBlank { "custom_${preset.label.hashCode()}" }.take(64),
                "label" to preset.label.trim().ifBlank { "Pasto" }.take(40),
                "immediatePercent" to preset.immediatePercent.coerceIn(0, 100).toLong(),
                "durationHours" to preset.durationHours.coerceIn(1, 3).toLong()
            )
        }
    }
}
