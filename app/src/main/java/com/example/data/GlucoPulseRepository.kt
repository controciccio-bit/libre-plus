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
                    snapshot.toObjects(
                        FirestoreMealLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).map { it.toMealLogEntity() }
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
                            preferences.saveParameters(
                                carbRatioGramsPerUnit = cloud.carbRatioGramsPerUnit,
                                correctionFactorMgDlPerUnit = cloud.correctionFactorMgDlPerUnit,
                                targetGlucoseMgDl = cloud.targetGlucoseMgDl,
                                roundingStep = cloud.roundingStep,
                                glucoseUnit = cloud.glucoseUnit,
                                carbRatioSchedules = cloud.carbRatioSchedules
                            )
                            preferences.setInsulinDurationHours(cloud.insulinDurationHours)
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
                    val payload = buildCreateMealLogPayload(
                        userId = uid,
                        title = local.title,
                        recognizedItemsSummary = local.recognizedItemsSummary,
                        estimatedCarbsGrams = local.estimatedCarbsGrams,
                        insulinUnits = local.insulinUnits,
                        category = local.category,
                        glucoseMgDl = local.glucoseMgDl,
                        usedCamera = local.usedCamera,
                        note = local.note,
                        timestampMillis = local.timestampMillis
                    )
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

    suspend fun saveMealLog(
        title: String,
        recognizedItemsSummary: String,
        estimatedCarbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseMgDl: Int?,
        usedCamera: Boolean,
        note: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/meal_logs"
        return try {
            val uid = requireUserId()
            val docRef = mealLogsCollection(uid).document()
            docPath = docRef.path
            val payload = buildCreateMealLogPayload(
                userId = uid,
                title = title,
                recognizedItemsSummary = recognizedItemsSummary,
                estimatedCarbsGrams = estimatedCarbsGrams,
                insulinUnits = insulinUnits,
                category = category,
                glucoseMgDl = glucoseMgDl,
                usedCamera = usedCamera,
                note = note,
                timestampMillis = timestampMillis
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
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
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanGlucose != null) {
                updatePayload["glucoseMgDl"] = cleanGlucose
            } else {
                updatePayload["glucoseMgDl"] = FieldValue.delete()
            }

            docRef.update(updatePayload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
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

    suspend fun saveParameters(
        carbRatioGramsPerUnit: Double,
        correctionFactorMgDlPerUnit: Double,
        targetGlucoseMgDl: Int,
        roundingStep: PenRoundingStep,
        glucoseUnit: GlucoseUnit,
        carbRatioSchedules: List<CarbRatioSchedule> = emptyList()
    ): Result<Unit> {
        val cleanSchedules = sanitizeSchedules(carbRatioSchedules)
        preferences.saveParameters(
            carbRatioGramsPerUnit = carbRatioGramsPerUnit,
            correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit,
            targetGlucoseMgDl = targetGlucoseMgDl,
            roundingStep = roundingStep,
            glucoseUnit = glucoseUnit,
            carbRatioSchedules = cleanSchedules
        )
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/therapy"
        return try {
            val uid = requireUserId()
            val docRef = therapySettingsDoc(uid)
            docPath = docRef.path
            val currentDuration = preferences.getCurrentSettings().insulinDurationHours.coerceIn(3, 6)
            val updated = TherapySettings(
                glucoseUnit = glucoseUnit,
                carbRatioGramsPerUnit = carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
                correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0),
                targetGlucoseMgDl = targetGlucoseMgDl.coerceIn(70, 200),
                roundingStep = roundingStep,
                insulinDurationHours = currentDuration,
                carbRatioSchedules = cleanSchedules
            )
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "glucoseUnit" to updated.glucoseUnit.name,
                        "carbRatioGramsPerUnit" to updated.carbRatioGramsPerUnit,
                        "correctionFactorMgDlPerUnit" to updated.correctionFactorMgDlPerUnit,
                        "targetGlucoseMgDl" to updated.targetGlucoseMgDl.toLong(),
                        "roundingStep" to updated.roundingStep.name,
                        "insulinDurationHours" to updated.insulinDurationHours.toLong(),
                        "carbRatioSchedules" to serializeSchedules(cleanSchedules),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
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
        title: String,
        recognizedItemsSummary: String,
        estimatedCarbsGrams: Int,
        insulinUnits: Double,
        category: DoseCategory,
        glucoseMgDl: Int?,
        usedCamera: Boolean,
        note: String,
        timestampMillis: Long
    ): Map<String, Any> {
        val cleanTitle = title.trim().ifBlank { category.labelIt }.take(120)
        val cleanSummary = recognizedItemsSummary.trim().take(500)
        val cleanCarbs = estimatedCarbsGrams.coerceIn(0, 1000).toLong()
        val cleanUnits = insulinUnits.coerceIn(0.0, 200.0)
        val cleanGlucose = glucoseMgDl?.takeIf { it in 20..600 }?.toLong()
        val cleanNote = note.trim().take(500)
        val cleanTimestamp = timestampMillis.coerceAtLeast(1L)

        val map = mutableMapOf<String, Any>(
            "userId" to userId,
            "title" to cleanTitle,
            "recognizedItemsSummary" to cleanSummary,
            "estimatedCarbsGrams" to cleanCarbs,
            "insulinUnits" to cleanUnits,
            "category" to category.name,
            "usedCamera" to usedCamera,
            "note" to cleanNote,
            "timestampMillis" to cleanTimestamp,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (cleanGlucose != null) {
            map["glucoseMgDl"] = cleanGlucose
        }
        return map
    }

    private fun buildCreateSettingsPayload(
        userId: String,
        settings: TherapySettings
    ): Map<String, Any> {
        val cleanSchedules = sanitizeSchedules(settings.carbRatioSchedules)
        return mapOf(
            "userId" to userId,
            "glucoseUnit" to settings.glucoseUnit.name,
            "carbRatioGramsPerUnit" to settings.carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
            "correctionFactorMgDlPerUnit" to settings.correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0),
            "targetGlucoseMgDl" to settings.targetGlucoseMgDl.coerceIn(70, 200).toLong(),
            "roundingStep" to settings.roundingStep.name,
            "insulinDurationHours" to settings.insulinDurationHours.coerceIn(3, 6).toLong(),
            "carbRatioSchedules" to serializeSchedules(cleanSchedules),
            "createdAt" to FieldValue.serverTimestamp(),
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
}
