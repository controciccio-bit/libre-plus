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
import com.example.MainActivity
import com.example.R
import com.example.data.BolusCalculator
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlin.math.abs

object ReminderScheduler {
    const val CHANNEL_EXTENDED_BOLUS = "extended_bolus_reminders"
    const val CHANNEL_GLUCOSE_CHECK = "glucose_check_reminders"

    const val ACTION_SECOND_PART_TRIGGER = "com.example.action.SECOND_PART_TRIGGER"
    const val ACTION_SECOND_PART_DONE = "com.example.action.SECOND_PART_DONE"
    const val ACTION_SECOND_PART_SNOOZE = "com.example.action.SECOND_PART_SNOOZE"
    const val ACTION_SECOND_PART_SKIP = "com.example.action.SECOND_PART_SKIP"
    const val ACTION_GLUCOSE_2H_TRIGGER = "com.example.action.GLUCOSE_2H_TRIGGER"

    const val EXTRA_CLOUD_ID = "extra_cloud_id"
    const val EXTRA_USER_ID = "extra_user_id"
    const val EXTRA_MEAL_TITLE = "extra_meal_title"
    const val EXTRA_EXTENDED_UNITS = "extra_extended_units"
    const val EXTRA_OPEN_GLUCOSE_2H_CLOUD_ID = "extra_open_glucose_2h_cloud_id"
    const val EXTRA_OPEN_DIARY = "extra_open_diary"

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
        nm.createNotificationChannel(bolusChannel)
        nm.createNotificationChannel(glucoseChannel)
    }

    fun secondPartNotificationId(cloudId: String): Int =
        10_000 + abs(cloudId.hashCode() % 40_000)

    fun glucose2hNotificationId(cloudId: String): Int =
        60_000 + abs(cloudId.hashCode() % 30_000)

    fun scheduleSecondPartReminder(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        extendedUnits: Double,
        triggerAtMillis: Long
    ) {
        if (cloudId.isBlank() || extendedUnits <= 0.0) return
        ensureChannels(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SECOND_PART_TRIGGER
            putExtra(EXTRA_CLOUD_ID, cloudId)
            putExtra(EXTRA_USER_ID, userId)
            putExtra(EXTRA_MEAL_TITLE, mealTitle)
            putExtra(EXTRA_EXTENDED_UNITS, extendedUnits)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            secondPartNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        scheduleAlarmSafely(alarmManager, triggerAtMillis, pending)
    }

    fun cancelSecondPartReminder(context: Context, cloudId: String) {
        if (cloudId.isBlank()) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_SECOND_PART_TRIGGER
        }
        val pending = PendingIntent.getBroadcast(
            context,
            secondPartNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
        NotificationManagerCompat.from(context).cancel(secondPartNotificationId(cloudId))
    }

    fun scheduleTwoHourGlucoseReminder(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        mealTimestampMillis: Long
    ) {
        if (cloudId.isBlank()) return
        ensureChannels(context)
        val triggerAt = mealTimestampMillis + 2 * 3_600_000L
        if (triggerAt <= System.currentTimeMillis() + 5_000L) return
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
        scheduleAlarmSafely(alarmManager, triggerAt, pending)
    }

    fun cancelTwoHourGlucoseReminder(context: Context, cloudId: String) {
        if (cloudId.isBlank()) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_GLUCOSE_2H_TRIGGER
        }
        val pending = PendingIntent.getBroadcast(
            context,
            glucose2hNotificationId(cloudId),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pending != null) {
            alarmManager.cancel(pending)
            pending.cancel()
        }
        NotificationManagerCompat.from(context).cancel(glucose2hNotificationId(cloudId))
    }

    internal fun showSecondPartNotification(
        context: Context,
        cloudId: String,
        userId: String,
        mealTitle: String,
        extendedUnits: Double
    ) {
        ensureChannels(context)
        val notifId = secondPartNotificationId(cloudId)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DIARY, true)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        fun actionPending(action: String, reqOffset: Int): PendingIntent {
            val i = Intent(context, ReminderReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_CLOUD_ID, cloudId)
                putExtra(EXTRA_USER_ID, userId)
                putExtra(EXTRA_MEAL_TITLE, mealTitle)
                putExtra(EXTRA_EXTENDED_UNITS, extendedUnits)
            }
            return PendingIntent.getBroadcast(
                context,
                notifId + reqOffset,
                i,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val unitsLabel = BolusCalculator.formatUnits(extendedUnits)
        val notification = NotificationCompat.Builder(context, CHANNEL_EXTENDED_BOLUS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Seconda parte bolo: $unitsLabel")
            .setContentText("$mealTitle — tocca Fatto dopo la somministrazione o scegli un'azione.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(contentPending)
            .addAction(0, "Fatto", actionPending(ACTION_SECOND_PART_DONE, 1))
            .addAction(0, "Rimanda 15 min", actionPending(ACTION_SECOND_PART_SNOOZE, 2))
            .addAction(0, "Salta", actionPending(ACTION_SECOND_PART_SKIP, 3))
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

    private fun scheduleAlarmSafely(
        alarmManager: AlarmManager,
        triggerAtMillis: Long,
        pendingIntent: PendingIntent
    ) {
        val safeTrigger = triggerAtMillis.coerceAtLeast(System.currentTimeMillis() + 1_000L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
            }
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pendingIntent)
        }
    }
}
