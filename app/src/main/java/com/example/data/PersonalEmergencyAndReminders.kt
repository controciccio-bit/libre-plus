package com.example.data

import com.example.data.MiniJson.optBoolean
import com.example.data.MiniJson.optInt
import com.example.data.MiniJson.optLongOrNull
import com.example.data.MiniJson.optString

data class DeviceReminderConfig(
    val sensorReminderEnabled: Boolean = false,
    val sensorInsertedAtMillis: Long? = null,
    val sensorDurationDays: Int = 14,
    val sensorAdvanceHours: Int = 12,
    val siteReminderEnabled: Boolean = false,
    val siteChangedAtMillis: Long? = null,
    val siteIntervalHours: Int = 72,
    val siteIsInfusionSet: Boolean = false
)

enum class DeviceReminderKind {
    SENSOR_EXPIRY,
    NEEDLE_OR_SITE_CHANGE
}

sealed interface DeviceReminderPlanStatus {
    data object Disabled : DeviceReminderPlanStatus
    data object MissingStartTimestamp : DeviceReminderPlanStatus
    data class Scheduled(val triggerAtMillis: Long, val dueAtMillis: Long) : DeviceReminderPlanStatus
    data class Overdue(val dueAtMillis: Long, val overdueMillis: Long) : DeviceReminderPlanStatus
}

data class DeviceReminderPlan(
    val sensorStatus: DeviceReminderPlanStatus,
    val siteStatus: DeviceReminderPlanStatus
)

object DeviceReminderPlanner {
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L
    const val MIN_RESCHEDULE_LEAD_MS = 10_000L

    fun plan(config: DeviceReminderConfig, nowMillis: Long = System.currentTimeMillis()): DeviceReminderPlan {
        val sensorStatus = planSensor(config, nowMillis)
        val siteStatus = planSite(config, nowMillis)
        return DeviceReminderPlan(sensorStatus = sensorStatus, siteStatus = siteStatus)
    }

    private fun planSensor(config: DeviceReminderConfig, nowMillis: Long): DeviceReminderPlanStatus {
        if (!config.sensorReminderEnabled) return DeviceReminderPlanStatus.Disabled
        val insertedAt = config.sensorInsertedAtMillis?.takeIf { it > 0L }
            ?: return DeviceReminderPlanStatus.MissingStartTimestamp
        val durationMs = config.sensorDurationDays.coerceIn(1, 30).toLong() * DAY_MS
        val dueAt = insertedAt + durationMs
        val advanceMs = config.sensorAdvanceHours.coerceIn(0, 72).toLong() * HOUR_MS
        val triggerAt = (dueAt - advanceMs).coerceAtLeast(insertedAt + HOUR_MS)

        return when {
            nowMillis >= dueAt -> DeviceReminderPlanStatus.Overdue(
                dueAtMillis = dueAt,
                overdueMillis = nowMillis - dueAt
            )
            nowMillis >= triggerAt -> DeviceReminderPlanStatus.Overdue(
                dueAtMillis = dueAt,
                overdueMillis = nowMillis - triggerAt
            )
            else -> DeviceReminderPlanStatus.Scheduled(
                triggerAtMillis = triggerAt.coerceAtLeast(nowMillis + MIN_RESCHEDULE_LEAD_MS),
                dueAtMillis = dueAt
            )
        }
    }

    private fun planSite(config: DeviceReminderConfig, nowMillis: Long): DeviceReminderPlanStatus {
        if (!config.siteReminderEnabled) return DeviceReminderPlanStatus.Disabled
        val changedAt = config.siteChangedAtMillis?.takeIf { it > 0L }
            ?: return DeviceReminderPlanStatus.MissingStartTimestamp
        val intervalMs = config.siteIntervalHours.coerceIn(6, 240).toLong() * HOUR_MS
        val dueAt = changedAt + intervalMs

        return if (nowMillis >= dueAt) {
            DeviceReminderPlanStatus.Overdue(
                dueAtMillis = dueAt,
                overdueMillis = nowMillis - dueAt
            )
        } else {
            DeviceReminderPlanStatus.Scheduled(
                triggerAtMillis = dueAt.coerceAtLeast(nowMillis + MIN_RESCHEDULE_LEAD_MS),
                dueAtMillis = dueAt
            )
        }
    }

    fun markSensorReplaced(config: DeviceReminderConfig, nowMillis: Long = System.currentTimeMillis()): DeviceReminderConfig =
        config.copy(sensorInsertedAtMillis = nowMillis, sensorReminderEnabled = true)

    fun markSiteReplaced(config: DeviceReminderConfig, nowMillis: Long = System.currentTimeMillis()): DeviceReminderConfig =
        config.copy(siteChangedAtMillis = nowMillis, siteReminderEnabled = true)

    fun encodeJson(config: DeviceReminderConfig): String {
        val map = linkedMapOf<String, Any?>(
            "sensorReminderEnabled" to config.sensorReminderEnabled,
            "sensorInsertedAtMillis" to config.sensorInsertedAtMillis,
            "sensorDurationDays" to config.sensorDurationDays.coerceIn(1, 30),
            "sensorAdvanceHours" to config.sensorAdvanceHours.coerceIn(0, 72),
            "siteReminderEnabled" to config.siteReminderEnabled,
            "siteChangedAtMillis" to config.siteChangedAtMillis,
            "siteIntervalHours" to config.siteIntervalHours.coerceIn(6, 240),
            "siteIsInfusionSet" to config.siteIsInfusionSet
        )
        return MiniJson.encode(map)
    }

    fun decodeJson(raw: String?): DeviceReminderConfig {
        if (raw.isNullOrBlank()) return DeviceReminderConfig()
        return runCatching {
            val obj = MiniJson.parseObject(raw)
            DeviceReminderConfig(
                sensorReminderEnabled = obj.optBoolean("sensorReminderEnabled", false),
                sensorInsertedAtMillis = obj.optLongOrNull("sensorInsertedAtMillis")?.takeIf { it > 0L },
                sensorDurationDays = obj.optInt("sensorDurationDays", 14).coerceIn(1, 30),
                sensorAdvanceHours = obj.optInt("sensorAdvanceHours", 12).coerceIn(0, 72),
                siteReminderEnabled = obj.optBoolean("siteReminderEnabled", false),
                siteChangedAtMillis = obj.optLongOrNull("siteChangedAtMillis")?.takeIf { it > 0L },
                siteIntervalHours = obj.optInt("siteIntervalHours", 72).coerceIn(6, 240),
                siteIsInfusionSet = obj.optBoolean("siteIsInfusionSet", false)
            )
        }.getOrDefault(DeviceReminderConfig())
    }
}

data class EmergencyCardData(
    val fullName: String = "",
    val therapySummary: String = "",
    val allergies: String = "",
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
    val extraNotes: String = ""
) {
    val isConfigured: Boolean
        get() = fullName.isNotBlank() ||
            therapySummary.isNotBlank() ||
            allergies.isNotBlank() ||
            emergencyContactName.isNotBlank() ||
            emergencyContactPhone.isNotBlank() ||
            extraNotes.isNotBlank()
}

object EmergencyCardCodec {
    fun encodeJson(data: EmergencyCardData): String {
        val map = linkedMapOf<String, Any?>(
            "fullName" to data.fullName.trim().take(80),
            "therapySummary" to data.therapySummary.trim().take(300),
            "allergies" to data.allergies.trim().take(200),
            "emergencyContactName" to data.emergencyContactName.trim().take(80),
            "emergencyContactPhone" to data.emergencyContactPhone.trim().take(40),
            "extraNotes" to data.extraNotes.trim().take(300)
        )
        return MiniJson.encode(map)
    }

    fun decodeJson(raw: String?): EmergencyCardData {
        if (raw.isNullOrBlank()) return EmergencyCardData()
        return runCatching {
            val obj = MiniJson.parseObject(raw)
            EmergencyCardData(
                fullName = obj.optString("fullName").trim().take(80),
                therapySummary = obj.optString("therapySummary").trim().take(300),
                allergies = obj.optString("allergies").trim().take(200),
                emergencyContactName = obj.optString("emergencyContactName").trim().take(80),
                emergencyContactPhone = obj.optString("emergencyContactPhone").trim().take(40),
                extraNotes = obj.optString("extraNotes").trim().take(300)
            )
        }.getOrDefault(EmergencyCardData())
    }
}
