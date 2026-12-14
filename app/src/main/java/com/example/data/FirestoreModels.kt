package com.example.data

import android.util.Log
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

@Keep
@IgnoreExtraProperties
data class FirestoreMealLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val recognizedItemsSummary: String = "",
    val estimatedCarbsGrams: Long = 0L,
    val insulinUnits: Double = 0.0,
    val category: String = DoseCategory.MEAL_BOLUS.name,
    val glucoseMgDl: Long? = null,
    val usedCamera: Boolean = false,
    val note: String = "",
    val timestampMillis: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toMealLogEntity(): MealLogEntity {
        val parsedCategory = DoseCategory.entries.firstOrNull { it.name == category }
            ?: DoseCategory.MEAL_BOLUS
        return MealLogEntity(
            id = stableNumericId(id),
            title = title.ifBlank { parsedCategory.labelIt },
            recognizedItemsSummary = recognizedItemsSummary,
            estimatedCarbsGrams = estimatedCarbsGrams.toInt().coerceIn(0, 1000),
            insulinUnits = insulinUnits.coerceIn(0.0, 200.0),
            category = parsedCategory,
            glucoseMgDl = glucoseMgDl?.toInt()?.takeIf { it in 20..600 },
            usedCamera = usedCamera,
            note = note,
            timestampMillis = timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            cloudId = id
        )
    }

    companion object {
        fun stableNumericId(docId: String): Long {
            if (docId.isBlank()) return 1L
            var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
            for (ch in docId) {
                hash = hash xor ch.code.toLong()
                hash *= 1099511628211L
            }
            return (hash and Long.MAX_VALUE).coerceAtLeast(1L)
        }
    }
}

@Keep
@IgnoreExtraProperties
data class FirestoreCarbRatioSchedule(
    val id: String = "",
    val label: String = "",
    val startMinutes: Long = 0L,
    val endMinutes: Long = 0L,
    val carbRatioGramsPerUnit: Double = 10.0,
    val correctionFactorMgDlPerUnit: Double? = null,
    val targetGlucoseMgDl: Long? = null
) {
    fun toDomain(): CarbRatioSchedule? {
        val cleanLabel = label.trim().take(40)
        val start = startMinutes.toInt().coerceIn(0, CarbRatioSchedule.MINUTES_PER_DAY - 1)
        val end = endMinutes.toInt().coerceIn(0, CarbRatioSchedule.MINUTES_PER_DAY - 1)
        if (cleanLabel.isEmpty() || start == end) return null
        return CarbRatioSchedule(
            id = id.trim().ifBlank { "${start}_${end}" }.take(64),
            label = cleanLabel,
            startMinutes = start,
            endMinutes = end,
            carbRatioGramsPerUnit = carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
            correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit?.takeIf { it in 5.0..250.0 },
            targetGlucoseMgDl = targetGlucoseMgDl?.toInt()?.takeIf { it in 70..200 }
        )
    }
}

@Keep
@IgnoreExtraProperties
data class FirestoreTherapySettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val glucoseUnit: String = GlucoseUnit.MG_DL.name,
    val carbRatioGramsPerUnit: Double = 10.0,
    val correctionFactorMgDlPerUnit: Double = 50.0,
    val targetGlucoseMgDl: Long = 110L,
    val roundingStep: String = PenRoundingStep.HALF.name,
    val insulinDurationHours: Long = 5L,
    val carbRatioSchedules: List<FirestoreCarbRatioSchedule> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toTherapySettings(): TherapySettings {
        val defaults = TherapySettings()
        val unit = GlucoseUnit.entries.firstOrNull { it.name == glucoseUnit }
            ?: defaults.glucoseUnit
        val step = PenRoundingStep.entries.firstOrNull { it.name == roundingStep }
            ?: defaults.roundingStep
        val cleanSchedules = carbRatioSchedules
            .mapNotNull { it.toDomain() }
            .take(CarbRatioSchedule.MAX_SCHEDULES)
            .sortedBy { it.startMinutes }
        return TherapySettings(
            glucoseUnit = unit,
            carbRatioGramsPerUnit = carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
            correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0),
            targetGlucoseMgDl = targetGlucoseMgDl.toInt().coerceIn(70, 200),
            roundingStep = step,
            insulinDurationHours = insulinDurationHours.toInt().coerceIn(3, 6),
            carbRatioSchedules = cleanSchedules
        )
    }
}
