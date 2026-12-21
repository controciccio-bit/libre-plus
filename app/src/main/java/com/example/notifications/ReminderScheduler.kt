package com.example.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.GlucoPulseApplication
import com.example.MainActivity
import com.example.R
import com.example.data.BolusCalculator
import com.example.data.ReminderRescheduleAction
import com.example.data.ReminderReschedulePlanner
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object ReminderScheduler {
    const val CHANNEL_EXTENDED_BOLUS = "extended_bolus_reminders"
    const val CHANNEL_GLUCOSE_CHECK = "glucose_check_reminders"
    const val CHANNEL_CONTEXTUAL_ADVICE = "contextual_advice_tips"
    const val CHANNEL_DEVICE_REMINDERS = "device_change_reminders"

    const val ACTION_SECOND_PART_TRIGGER = "com.example.action.SECOND_PART_TRIGGER"
    const val ACTION_SECOND_PART_REPEAT = "com.example.action.SECOND_PART_REPEAT"
    const val ACTION_SECOND_PART_DONE = "com.example.action.SECOND_PART_DONE"
    const val ACTION_SECOND_PART_SNOOZE = "com.example.action.SECOND_PART_SNOOZE"
    const val ACTION_SECOND_PART_SKIP = "com.example.action.SECOND_PART_SKIP"
    const val ACTION_GLUCOSE_2H_TRIGGER = "com.example.action.GLUCOSE_2H_TRIGGER"
    const val ACTION_HYPO_RECHECK_TRIGGER = "com.example.action.HYPO_RECHECK_TRIGGER"
    const val ACTION_SENSOR_REMINDER_TRIGGER = "com.example.action.SENSOR_REMINDER_TRIGGER"
    const val ACTION_SITE_REMINDER_TRIGGER = "com.example.action.SITE_REMINDER_TRIGGER"
    const val ACTION_SENSOR_REPLACED_NOW = "com.example.action.SENSOR_REPLACED_NOW"
    const val ACTION_SITE_REPLACED_NOW = "com.example.action.SITE_REPLACED_NOW"

    const val EXTRA_CLOUD_ID = "extra_cloud_id"
    const val EXTRA_USER_ID = "extra_user_id"
    const val EXTRA_MEAL_TITLE = "extra_meal_title"
    const val EXTRA_EXTENDED_UNITS = "extra_extended_units"
    const val EXTRA_SCHEDULED_AT_MILLIS = "extra_scheduled_at_millis"
    const val EXTRA_OPEN_GLUCOSE_2H_CLOUD_ID = "extra_open_glucose_2h_cloud_id"
    const val EXTRA_OPEN_HYPO_RECHECK_CLOUD_ID = "extra_open_hypo_recheck_cloud_id"
    const val EXTRA_OPEN_DIARY = "extra_open_diary"
    const val EXTRA_OPEN_ADVICE = "extra_open_advice"
    const val EXTRA_OPEN_SETTINGS = "extra_open_settings"

    private const val REPEAT_REQUEST_CODE_OFFSET = 5_000

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val bolusChannel = NotificationChannel(
            CHANNEL_EXTENDED_BOLUS,
            "Promemoria seconda parte bolo",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Avvisi locali per somministrare la seconda parte del bolo prolungato in modalità penna."
        }
        val glucoseChannel = NotificationChannel(
            CHANNEL_GLUCOSE_CHECK,
            "Controllo glicemia a 2 ore",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Promemoria facoltativo per controllare e registrare la glicemia 2 ore dopo il pasto."
        }
        val adviceChannel = NotificationChannel(
            CHANNEL_CONTEXTUAL_ADVICE,
            "Osservazioni contestuali",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Avvisi informativi non ripetuti sui pattern osservati nei dati."
        }
        val deviceChannel = NotificationChannel(
            CHANNEL_DEVICE_REMINDERS,
            "Promemoria sensore e ago/set",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Avvisi personali per sostituzione sensore, ago penna o set microinfusore."
        }
        nm.createNotificationChannel(bolusChannel)
        nm.createNotificationChannel(glucoseChannel)
        nm.createNotificationChannel(adviceChannel)
        nm.createNotificationChannel(deviceChannel)
    }

    fun secondPartNotificationId(cloudId: String): Int =
        10_000 + abs(cloudId.hashCode() % 40_000)

    fun secondPartRepeatRequestCode(cloudId: String): Int =
        secondPartNotificationId(cloudId) + REPEAT_REQUEST_CODE_OFFSET

    fun glucose2hNotificationId(cloudId: String): Int =
        60_000 + abs(cloudId.hashCode() % 30_000)

    fun hypoRecheckNotificationId(cloudId: String): Int =
        95_000 + abs(cloudId.hashCode() % 20_000)

    fun scheduleSecondPartReminder(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        extendedUnits: Double,
        triggerAtMillis: Long
    ): Boolean {
        if (cloudId.isBlank() || extendedUnits <= 0.0) return true
        ensureChannels(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SECOND_PART_TRIGGER
            putExtra(EXTRA_CLOUD_ID, cloudId)
            putExtra(EXTRA_USER_ID, userId)
            putExtra(EXTRA_MEAL_TITLE, mealTitle)
            putExtra(EXTRA_EXTENDED_UNITS, extendedUnits)
            putExtra(EXTRA_SCHEDULED_AT_MILLIS, triggerAtMillis)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            secondPartNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return scheduleAlarmSafely(alarmManager, triggerAtMillis, pending)
    }

    fun scheduleSecondPartRepeat(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        extendedUnits: Double,
        originalScheduledAtMillis: Long,
        repeatTriggerAtMillis: Long
    ): Boolean {
        if (cloudId.isBlank() || extendedUnits <= 0.0) return true
        ensureChannels(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SECOND_PART_REPEAT
            putExtra(EXTRA_CLOUD_ID, cloudId)
            putExtra(EXTRA_USER_ID, userId)
            putExtra(EXTRA_MEAL_TITLE, mealTitle)
            putExtra(EXTRA_EXTENDED_UNITS, extendedUnits)
            putExtra(EXTRA_SCHEDULED_AT_MILLIS, originalScheduledAtMillis)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            secondPartRepeatRequestCode(cloudId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return scheduleAlarmSafely(alarmManager, repeatTriggerAtMillis, pending)
    }

    fun cancelSecondPartReminder(context: Context, cloudId: String) {
        if (cloudId.isBlank()) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val triggerIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SECOND_PART_TRIGGER
        }
        PendingIntent.getBroadcast(
            context,
            secondPartNotificationId(cloudId),
            triggerIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let {
            alarmManager.cancel(it)
            it.cancel()
        }

        val repeatIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SECOND_PART_REPEAT
        }
        PendingIntent.getBroadcast(
            context,
            secondPartRepeatRequestCode(cloudId),
            repeatIntent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let {
            alarmManager.cancel(it)
            it.cancel()
        }

        NotificationManagerCompat.from(context).cancel(secondPartNotificationId(cloudId))
    }

    fun scheduleTwoHourGlucoseReminder(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        mealTimestampMillis: Long
    ): Boolean {
        if (cloudId.isBlank()) return true
        ensureChannels(context)
        val triggerAt = mealTimestampMillis + ReminderReschedulePlanner.TWO_HOURS_MILLIS
        if (triggerAt <= System.currentTimeMillis() + 5_000L) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_GLUCOSE_2H_TRIGGER
            putExtra(EXTRA_CLOUD_ID, cloudId)
            putExtra(EXTRA_USER_ID, userId)
            putExtra(EXTRA_MEAL_TITLE, mealTitle)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            glucose2hNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return scheduleAlarmSafely(alarmManager, triggerAt, pending)
    }

    fun cancelTwoHourGlucoseReminder(context: Context, cloudId: String) {
        if (cloudId.isBlank()) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_GLUCOSE_2H_TRIGGER
        }
        PendingIntent.getBroadcast(
            context,
            glucose2hNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
        NotificationManagerCompat.from(context).cancel(glucose2hNotificationId(cloudId))
    }

    fun scheduleHypoRecheckReminder(
        context: Context,
        cloudId: String,
        userId: String,
        eventTimestampMillis: Long
    ): Boolean {
        if (cloudId.isBlank()) return true
        ensureChannels(context)
        val triggerAt = eventTimestampMillis + com.example.data.HypoEventHelper.RECHECK_DELAY_MILLIS
        if (triggerAt <= System.currentTimeMillis() + 5_000L) return true
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_HYPO_RECHECK_TRIGGER
            putExtra(EXTRA_CLOUD_ID, cloudId)
            putExtra(EXTRA_USER_ID, userId)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            hypoRecheckNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return scheduleAlarmSafely(alarmManager, triggerAt, pending)
    }

    fun cancelHypoRecheckReminder(context: Context, cloudId: String) {
        if (cloudId.isBlank()) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_HYPO_RECHECK_TRIGGER
        }
        PendingIntent.getBroadcast(
            context,
            hypoRecheckNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
        NotificationManagerCompat.from(context).cancel(hypoRecheckNotificationId(cloudId))
    }

    suspend fun rescheduleAllFromLocalDb(
        context: Context,
        userIdOverride: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val app = context.applicationContext as? GlucoPulseApplication ?: return canScheduleExactAlarms(context)
        val repo = app.repository
        val localLogs = repo.getAllLocalLogs()
        val uid = userIdOverride?.takeIf { it.isNotBlank() }
            ?: runCatching { Firebase.auth.currentUser?.uid }.getOrNull().orEmpty()
        val actions = ReminderReschedulePlanner.plan(localLogs, nowMillis)
        var allExact = canScheduleExactAlarms(context)

        actions.forEach { action ->
            when (action) {
                is ReminderRescheduleAction.ScheduleSecondPart -> {
                    val key = action.entry.cloudId.ifBlank { "local_${action.entry.id}" }
                    val exact = scheduleSecondPartReminder(
                        context = context,
                        cloudId = key,
                        userId = uid,
                        mealTitle = action.entry.title,
                        extendedUnits = action.entry.effectiveExtendedUnits(),
                        triggerAtMillis = action.triggerAtMillis
                    )
                    if (!exact) allExact = false
                }
                is ReminderRescheduleAction.NotifyOverdueUnder2h -> {
                    val key = action.entry.cloudId.ifBlank { "local_${action.entry.id}" }
                    showOverdueSecondPartNotification(
                        context = context,
                        cloudId = key,
                        userId = uid,
                        mealTitle = action.entry.title,
                        extendedUnits = action.entry.effectiveExtendedUnits(),
                        scheduledAtMillis = action.scheduledAtMillis
                    )
                    val nextRepeat = nowMillis + ReminderReschedulePlanner.REPEAT_INTERVAL_MILLIS
                    if (nextRepeat - action.scheduledAtMillis < ReminderReschedulePlanner.OVERDUE_EXPIRATION_MILLIS) {
                        val exact = scheduleSecondPartRepeat(
                            context = context,
                            cloudId = key,
                            userId = uid,
                            mealTitle = action.entry.title,
                            extendedUnits = action.entry.effectiveExtendedUnits(),
                            originalScheduledAtMillis = action.scheduledAtMillis,
                            repeatTriggerAtMillis = nextRepeat
                        )
                        if (!exact) allExact = false
                    }
                }
                is ReminderRescheduleAction.MarkExpiredOver2h -> {
                    val key = action.entry.cloudId.ifBlank { "local_${action.entry.id}" }
                    cancelSecondPartReminder(context, key)
                    repo.markSecondPartExpired(action.entry, nowMillis)
                }
                is ReminderRescheduleAction.ScheduleGlucose2h -> {
                    val key = action.entry.cloudId.ifBlank { "local_${action.entry.id}" }
                    val exact = scheduleTwoHourGlucoseReminder(
                        context = context,
                        cloudId = key,
                        userId = uid,
                        mealTitle = action.entry.title,
                        mealTimestampMillis = action.entry.timestampMillis
                    )
                    if (!exact) allExact = false
                }
            }
        }
        // Also reschedule pending 15-min hypo rechecks
        localLogs.filter { it.isHypoEvent && it.hypoRecheckReminderScheduled && it.hypoRecheckGlucoseMgDl == null }
            .forEach { hypo ->
                val triggerAt = hypo.timestampMillis + com.example.data.HypoEventHelper.RECHECK_DELAY_MILLIS
                if (triggerAt > nowMillis + 5_000L) {
                    val key = hypo.cloudId.ifBlank { "local_${hypo.id}" }
                    val exact = scheduleHypoRecheckReminder(context, key, uid, hypo.timestampMillis)
                    if (!exact) allExact = false
                }
            }
        val deviceConfig = runCatching {
            com.example.data.TherapyPreferences(context).getDeviceReminderConfig()
        }.getOrNull()
        if (deviceConfig != null) {
            if (!rescheduleDeviceReminders(context, deviceConfig, nowMillis, notifyIfOverdue = true)) {
                allExact = false
            }
        }
        return allExact
    }

    private const val SENSOR_REMINDER_ID = 140_001
    private const val SITE_REMINDER_ID = 140_002

    fun rescheduleDeviceReminders(
        context: Context,
        config: com.example.data.DeviceReminderConfig,
        nowMillis: Long = System.currentTimeMillis(),
        notifyIfOverdue: Boolean = false
    ): Boolean {
        ensureChannels(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val plan = com.example.data.DeviceReminderPlanner.plan(config, nowMillis)
        var allExact = true

        cancelDeviceAlarm(context, alarmManager, ACTION_SENSOR_REMINDER_TRIGGER, SENSOR_REMINDER_ID)
        when (val s = plan.sensorStatus) {
            is com.example.data.DeviceReminderPlanStatus.Scheduled -> {
                val pending = buildDeviceReminderPending(context, ACTION_SENSOR_REMINDER_TRIGGER, SENSOR_REMINDER_ID)
                if (!scheduleAlarmSafely(alarmManager, s.triggerAtMillis, pending)) allExact = false
            }
            is com.example.data.DeviceReminderPlanStatus.Overdue -> {
                if (notifyIfOverdue) {
                    showDeviceReminderNotification(
                        context = context,
                        kind = com.example.data.DeviceReminderKind.SENSOR_EXPIRY,
                        isOverdue = true,
                        siteIsInfusionSet = config.siteIsInfusionSet
                    )
                }
            }
            else -> Unit
        }

        cancelDeviceAlarm(context, alarmManager, ACTION_SITE_REMINDER_TRIGGER, SITE_REMINDER_ID)
        when (val s = plan.siteStatus) {
            is com.example.data.DeviceReminderPlanStatus.Scheduled -> {
                val pending = buildDeviceReminderPending(context, ACTION_SITE_REMINDER_TRIGGER, SITE_REMINDER_ID)
                if (!scheduleAlarmSafely(alarmManager, s.triggerAtMillis, pending)) allExact = false
            }
            is com.example.data.DeviceReminderPlanStatus.Overdue -> {
                if (notifyIfOverdue) {
                    showDeviceReminderNotification(
                        context = context,
                        kind = com.example.data.DeviceReminderKind.NEEDLE_OR_SITE_CHANGE,
                        isOverdue = true,
                        siteIsInfusionSet = config.siteIsInfusionSet
                    )
                }
            }
            else -> Unit
        }
        return allExact
    }

    internal fun cancelDeviceNotification(context: Context, kind: com.example.data.DeviceReminderKind) {
        val id = if (kind == com.example.data.DeviceReminderKind.SENSOR_EXPIRY) SENSOR_REMINDER_ID else SITE_REMINDER_ID
        NotificationManagerCompat.from(context).cancel(id)
    }

    private fun cancelDeviceAlarm(context: Context, alarmManager: AlarmManager, action: String, reqId: Int) {
        val intent = Intent(context, ReminderReceiver::class.java).apply { this.action = action }
        PendingIntent.getBroadcast(
            context,
            reqId,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }

    private fun buildDeviceReminderPending(context: Context, action: String, reqId: Int): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(
            context,
            reqId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    internal fun showDeviceReminderNotification(
        context: Context,
        kind: com.example.data.DeviceReminderKind,
        isOverdue: Boolean,
        siteIsInfusionSet: Boolean
    ) {
        ensureChannels(context)
        val notifId = if (kind == com.example.data.DeviceReminderKind.SENSOR_EXPIRY) SENSOR_REMINDER_ID else SITE_REMINDER_ID
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_SETTINGS, true)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val replaceAction = if (kind == com.example.data.DeviceReminderKind.SENSOR_EXPIRY) {
            ACTION_SENSOR_REPLACED_NOW
        } else {
            ACTION_SITE_REPLACED_NOW
        }
        val replacePending = PendingIntent.getBroadcast(
            context,
            notifId + 100,
            Intent(context, ReminderReceiver::class.java).apply { action = replaceAction },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (kind) {
            com.example.data.DeviceReminderKind.SENSOR_EXPIRY ->
                if (isOverdue) "Scadenza sensore raggiunta" else "Promemoria cambio sensore"
            com.example.data.DeviceReminderKind.NEEDLE_OR_SITE_CHANGE -> {
                val targetLabel = if (siteIsInfusionSet) "set infusione" else "ago penna"
                if (isOverdue) "Cambio $targetLabel scaduto" else "Promemoria cambio $targetLabel"
            }
        }
        val body = when (kind) {
            com.example.data.DeviceReminderKind.SENSOR_EXPIRY ->
                "È previsto il termine/cambio del sensore glicemico. Verifica e sostituisci quando opportuno."
            com.example.data.DeviceReminderKind.NEEDLE_OR_SITE_CHANGE ->
                if (siteIsInfusionSet) "Ricordati di sostituire il set/cannula del microinfusore secondo il tuo piano."
                else "Ricordati di cambiare regolarmente l'ago della penna."
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_DEVICE_REMINDERS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .addAction(0, "Segna sostituito ora", replacePending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    internal fun showSecondPartNotification(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        extendedUnits: Double,
        scheduledAtMillis: Long = System.currentTimeMillis()
    ) {
        ensureChannels(context)
        val notifId = secondPartNotificationId(cloudId)
        val contentPending = buildDiaryContentIntent(context, notifId)

        val unitsLabel = BolusCalculator.formatUnits(extendedUnits)
        val notification = NotificationCompat.Builder(context, CHANNEL_EXTENDED_BOLUS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Seconda parte bolo: $unitsLabel")
            .setContentText("$mealTitle — tocca Fatto dopo la somministrazione o scegli un'azione.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .addAction(0, "Fatto", buildSecondPartActionPending(context, notifId, ACTION_SECOND_PART_DONE, 1, cloudId, userId, mealTitle, extendedUnits, scheduledAtMillis))
            .addAction(0, "Rimanda 15 min", buildSecondPartActionPending(context, notifId, ACTION_SECOND_PART_SNOOZE, 2, cloudId, userId, mealTitle, extendedUnits, scheduledAtMillis))
            .addAction(0, "Salta", buildSecondPartActionPending(context, notifId, ACTION_SECOND_PART_SKIP, 3, cloudId, userId, mealTitle, extendedUnits, scheduledAtMillis))
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    internal fun showOverdueSecondPartNotification(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        extendedUnits: Double,
        scheduledAtMillis: Long
    ) {
        ensureChannels(context)
        val notifId = secondPartNotificationId(cloudId)
        val contentPending = buildDiaryContentIntent(context, notifId)
        val timeLabel = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(scheduledAtMillis))
        val unitsLabel = BolusCalculator.formatUnits(extendedUnits)

        val notification = NotificationCompat.Builder(context, CHANNEL_EXTENDED_BOLUS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Seconda parte bolo scaduta alle $timeLabel — l’hai fatta?")
            .setContentText("$mealTitle ($unitsLabel) — conferma se l'hai somministrata o saltala.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .addAction(0, "Fatto", buildSecondPartActionPending(context, notifId, ACTION_SECOND_PART_DONE, 1, cloudId, userId, mealTitle, extendedUnits, scheduledAtMillis))
            .addAction(0, "Salta", buildSecondPartActionPending(context, notifId, ACTION_SECOND_PART_SKIP, 3, cloudId, userId, mealTitle, extendedUnits, scheduledAtMillis))
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    internal fun showGlucose2hNotification(
        context: Context,
        cloudId: String,
        mealTitle: String
    ) {
        ensureChannels(context)
        val notifId = glucose2hNotificationId(cloudId)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DIARY, true)
            putExtra(EXTRA_OPEN_GLUCOSE_2H_CLOUD_ID, cloudId)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_GLUCOSE_CHECK)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Controllo glicemia 2h: $mealTitle")
            .setContentText("Tocca per registrare la glicemia post-prandiale nel diario.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    internal fun showHypoRecheckNotification(
        context: Context,
        cloudId: String
    ) {
        ensureChannels(context)
        val notifId = hypoRecheckNotificationId(cloudId)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DIARY, true)
            putExtra(EXTRA_OPEN_HYPO_RECHECK_CLOUD_ID, cloudId)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_EXTENDED_BOLUS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Ricontrollo glicemia ipo (15 min)")
            .setContentText("Tocca per registrare il nuovo valore nella stessa voce di diario.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    fun showContextualAdviceNotification(
        context: Context,
        signature: String,
        title: String,
        message: String
    ) {
        if (!com.example.data.AdviceSafetyValidator.isSafe(message)) return
        ensureChannels(context)
        val notifId = 120_000 + abs(signature.hashCode() % 15_000)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_ADVICE, true)
        }
        val pending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_CONTEXTUAL_ADVICE)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(notifId, notification)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun openExactAlarmSettings(context: Context) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val exactAlarmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        }.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallbackIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(exactAlarmIntent)
        }.onFailure {
            runCatching { context.startActivity(fallbackIntent) }
        }
    }

    private fun buildDiaryContentIntent(context: Context, notifId: Int): PendingIntent {
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DIARY, true)
        }
        return PendingIntent.getActivity(
            context,
            notifId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildSecondPartActionPending(
        context: Context,
        notifId: Int,
        action: String,
        reqOffset: Int,
        cloudId: String,
        userId: String,
        mealTitle: String,
        extendedUnits: Double,
        scheduledAtMillis: Long
    ): PendingIntent {
        val i = Intent(context, ReminderReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_CLOUD_ID, cloudId)
            putExtra(EXTRA_USER_ID, userId)
            putExtra(EXTRA_MEAL_TITLE, mealTitle)
            putExtra(EXTRA_EXTENDED_UNITS, extendedUnits)
            putExtra(EXTRA_SCHEDULED_AT_MILLIS, scheduledAtMillis)
        }
        return PendingIntent.getBroadcast(
            context,
            notifId + reqOffset,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    internal fun scheduleAlarmSafely(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ): Boolean {
        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1_000L)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
                true
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
                false
            }
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
            true
        }
    }
}
