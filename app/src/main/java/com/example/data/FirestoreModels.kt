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
    // Optional extended bolus & follow-up fields for full backward compatibility
    val isExtendedBolus: Boolean = false,
    val immediatePercent: Long? = null,
    val immediateUnits: Double? = null,
    val extendedUnits: Double? = null,
    val extendedDurationHours: Long? = null,
    val secondPartScheduledAtMillis: Long? = null,
    val secondPartStatus: String? = null,
    val secondPartActionAtMillis: Long? = null,
    val secondPartLog: String? = null,
    val deliveryModeUsed: String? = null,
    val postMealGlucose2hMgDl: Long? = null,
    val postMealGlucose2hAtMillis: Long? = null,
    val carbsUncertaintyMinGrams: Long? = null,
    val carbsUncertaintyMaxGrams: Long? = null,
    val twoHourReminderScheduled: Boolean? = null,
    // Fase 2–4 optional fields
    val isHypoEvent: Boolean? = null,
    val hypoTreatmentFood: String? = null,
    val hypoTreatmentCarbsGrams: Long? = null,
    val hypoRecheckGlucoseMgDl: Long? = null,
    val hypoRecheckAtMillis: Long? = null,
    val hypoRecheckReminderScheduled: Boolean? = null,
    val structuredNotes: String? = null,
    val predictedGlucose2hMgDl: Long? = null,
    val ketonesMmolL: Double? = null,
    val illnessDetails: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toMealLogEntity(): MealLogEntity {
        val parsedCategory = DoseCategory.entries.firstOrNull { it.name == category }
            ?: DoseCategory.MEAL_BOLUS
        val parsedStatus = secondPartStatus?.let { raw ->
            SecondPartStatus.entries.firstOrNull { it.name == raw }
        } ?: if (isExtendedBolus) SecondPartStatus.PENDING else SecondPartStatus.NOT_APPLICABLE
        val parsedMode = deliveryModeUsed?.let { raw ->
            BolusDeliveryMode.entries.firstOrNull { it.name == raw }
        } ?: BolusDeliveryMode.PEN
        val safeInsulin = insulinUnits.coerceIn(0.0, 200.0)
        val safeImmUnits = immediateUnits?.coerceIn(0.0, 200.0) ?: if (isExtendedBolus) safeInsulin else 0.0
        val safeExtUnits = extendedUnits?.coerceIn(0.0, 200.0) ?: 0.0

        return MealLogEntity(
            id = stableNumericId(id),
            title = title.ifBlank { parsedCategory.labelIt },
            recognizedItemsSummary = recognizedItemsSummary,
            estimatedCarbsGrams = estimatedCarbsGrams.toInt().coerceIn(0, 1000),
            insulinUnits = safeInsulin,
            category = parsedCategory,
            glucoseMgDl = glucoseMgDl?.toInt()?.takeIf { it in 20..600 },
            usedCamera = usedCamera,
            note = note,
            timestampMillis = timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis(),
            cloudId = id,
            isExtendedBolus = isExtendedBolus,
            immediatePercent = (immediatePercent?.toInt() ?: 100).coerceIn(0, 100),
            immediateUnits = safeImmUnits,
            extendedUnits = safeExtUnits,
            extendedDurationHours = (extendedDurationHours?.toInt() ?: 0).coerceIn(0, 3),
            secondPartScheduledAtMillis = secondPartScheduledAtMillis?.takeIf { it > 0L },
            secondPartStatus = parsedStatus,
            secondPartActionAtMillis = secondPartActionAtMillis?.takeIf { it > 0L },
            secondPartLog = secondPartLog.orEmpty().take(500),
            deliveryModeUsed = parsedMode,
            postMealGlucose2hMgDl = postMealGlucose2hMgDl?.toInt()?.takeIf { it in 20..600 },
            postMealGlucose2hAtMillis = postMealGlucose2hAtMillis?.takeIf { it > 0L },
            carbsUncertaintyMinGrams = carbsUncertaintyMinGrams?.toInt()?.takeIf { it in 0..1000 },
            carbsUncertaintyMaxGrams = carbsUncertaintyMaxGrams?.toInt()?.takeIf { it in 0..1500 },
            twoHourReminderScheduled = twoHourReminderScheduled ?: false,
            isHypoEvent = isHypoEvent ?: false,
            hypoTreatmentFood = hypoTreatmentFood.orEmpty().take(200),
            hypoTreatmentCarbsGrams = hypoTreatmentCarbsGrams?.toInt()?.takeIf { it in 0..200 },
            hypoRecheckGlucoseMgDl = hypoRecheckGlucoseMgDl?.toInt()?.takeIf { it in 20..600 },
            hypoRecheckAtMillis = hypoRecheckAtMillis?.takeIf { it > 0L },
            hypoRecheckReminderScheduled = hypoRecheckReminderScheduled ?: false,
            structuredNotes = structuredNotes.orEmpty().take(100),
            predictedGlucose2hMgDl = predictedGlucose2hMgDl?.toInt()?.takeIf { it in 20..600 },
            ketonesMmolL = ketonesMmolL?.takeIf { !it.isNaN() && it in 0.0..15.0 },
            illnessDetails = illnessDetails.orEmpty().take(300)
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
data class FirestoreExtendedBolusPreset(
    val id: String = "",
    val label: String = "",
    val immediatePercent: Long = 60L,
    val durationHours: Long = 2L
) {
    fun toDomain(): ExtendedBolusPreset? {
        val cleanLabel = label.trim().take(40)
        if (cleanLabel.isEmpty()) return null
        return ExtendedBolusPreset(
            id = id.trim().ifBlank { "custom_${cleanLabel.lowercase().hashCode()}" }.take(64),
            label = cleanLabel,
            immediatePercent = immediatePercent.toInt().coerceIn(0, 100),
            durationHours = durationHours.toInt().coerceIn(1, 3),
            isBuiltIn = false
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
    // Optional personal safety, pump mode & extended bolus presets fields
    val useInsulinPump: Boolean? = null,
    val highDoseConfirmationThresholdUnits: Double? = null,
    val antiStackingIobThresholdUnits: Double? = null,
    val enableTwoHourGlucoseReminder: Boolean? = null,
    val extendedBolusPresets: List<FirestoreExtendedBolusPreset> = emptyList(),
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
        val cleanPresets = extendedBolusPresets
            .mapNotNull { it.toDomain() }
            .take(ExtendedBolusPresets.MAX_CUSTOM_PRESETS)
        return TherapySettings(
            glucoseUnit = unit,
            carbRatioGramsPerUnit = carbRatioGramsPerUnit.coerceIn(1.0, 100.0),
            correctionFactorMgDlPerUnit = correctionFactorMgDlPerUnit.coerceIn(5.0, 250.0),
            targetGlucoseMgDl = targetGlucoseMgDl.toInt().coerceIn(70, 200),
            roundingStep = step,
            insulinDurationHours = insulinDurationHours.toInt().coerceIn(3, 6),
            carbRatioSchedules = cleanSchedules,
            useInsulinPump = useInsulinPump ?: defaults.useInsulinPump,
            highDoseConfirmationThresholdUnits = (highDoseConfirmationThresholdUnits
                ?: defaults.highDoseConfirmationThresholdUnits).coerceIn(1.0, 100.0),
            antiStackingIobThresholdUnits = (antiStackingIobThresholdUnits
                ?: defaults.antiStackingIobThresholdUnits).coerceIn(0.1, 50.0),
            enableTwoHourGlucoseReminder = enableTwoHourGlucoseReminder
                ?: defaults.enableTwoHourGlucoseReminder,
            extendedBolusPresets = cleanPresets
        )
    }
}
