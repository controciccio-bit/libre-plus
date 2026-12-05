package com.example.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.data.GlucoseFormatter
import com.example.data.GlucoseReadingEntity
import com.example.data.GlucoseStatus
import com.example.data.UserSettings

class GlucoseNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_LIVE_ID = "glucose_live_channel_v1"
        const val CHANNEL_ALERT_ID = "glucose_alert_channel_v1"
        const val LIVE_NOTIFICATION_ID = 1001
        const val ALERT_NOTIFICATION_ID = 1002

        const val ACTION_REFRESH = "com.example.action.REFRESH_NOTIFICATION"
        const val ACTION_SILENCE = "com.example.action.SILENCE_ALERTS"
    }

    private val systemNotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private var lastAlertTimestamp: Long = 0L
    private var lastAlertStatus: GlucoseStatus? = null

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val liveChannel = NotificationChannel(
            CHANNEL_LIVE_ID,
            context.getString(R.string.channel_live_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_live_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        val alertChannel = NotificationChannel(
            CHANNEL_ALERT_ID,
            context.getString(R.string.channel_alert_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_alert_desc)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            enableLights(true)
            enableVibration(true)
            lightColor = Color.RED
        }

        systemNotificationManager.createNotificationChannel(liveChannel)
        systemNotificationManager.createNotificationChannel(alertChannel)
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun buildLiveNotification(
        reading: GlucoseReadingEntity?,
        settings: UserSettings
    ): Notification {
        ensureChannels()

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val refreshIntent = Intent(context, GlucoseMonitorService::class.java).apply {
            action = ACTION_REFRESH
        }
        val refreshPendingIntent = PendingIntent.getService(
            context,
            1,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val visibility = if (settings.publicLockscreenEnabled) {
            NotificationCompat.VISIBILITY_PUBLIC
        } else {
            NotificationCompat.VISIBILITY_PRIVATE
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_LIVE_ID)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setVisibility(visibility)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .addAction(
                R.drawable.ic_glucose_notification,
                context.getString(R.string.notif_action_refresh),
                refreshPendingIntent
            )

        if (reading == null) {
            builder
                .setSmallIcon(R.drawable.ic_glucose_notification)
                .setContentTitle(context.getString(R.string.notif_waiting_title))
                .setContentText(context.getString(R.string.notif_waiting_body))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(context.getString(R.string.notif_waiting_body))
                )
        } else {
            val formattedValue = GlucoseFormatter.formatValue(reading.valueMgDl, settings.unit)
            val formattedWithUnit = GlucoseFormatter.formatWithUnit(reading.valueMgDl, settings.unit)
            val deltaFormatted = GlucoseFormatter.formatDelta(reading.deltaMgDl, settings.unit)
            val deltaPart = deltaFormatted?.let { " ($it)" } ?: ""
            val status = GlucoseFormatter.evaluateStatus(reading.valueMgDl, settings)
            val elapsed = GlucoseFormatter.formatElapsedTime(reading.timestampMillis)

            val title = "$formattedWithUnit ${reading.trendArrow.symbol}$deltaPart"
            val summaryLine = "${status.labelIt} • $elapsed"
            val expandedText = buildString {
                append("${status.labelIt} • ${reading.trendArrow.labelIt}")
                append("\nAggiornato $elapsed (${reading.source.shortLabel})")
            }

            if (settings.dynamicStatusBarIcon) {
                val bitmapIcon = createNumericStatusBitmap(formattedValue)
                builder.setSmallIcon(IconCompat.createWithBitmap(bitmapIcon))
            } else {
                builder.setSmallIcon(R.drawable.ic_glucose_notification)
            }

            builder
                .setWhen(reading.timestampMillis)
                .setColor(statusAccentColor(status))
                .setContentTitle(title)
                .setContentText(summaryLine)
                .setSubText(reading.source.shortLabel)
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .setBigContentTitle(title)
                        .bigText(expandedText)
                )
        }

        return builder.build()
    }

    fun postOrUpdateLiveNotification(reading: GlucoseReadingEntity?, settings: UserSettings) {
        if (!hasNotificationPermission()) return
        val notification = buildLiveNotification(reading, settings)
        systemNotificationManager.notify(LIVE_NOTIFICATION_ID, notification)
    }

    fun maybeTriggerThresholdAlert(reading: GlucoseReadingEntity, settings: UserSettings) {
        if (!settings.alertsEnabled || !hasNotificationPermission()) return
        val now = System.currentTimeMillis()
        if (now < settings.silencedUntilMillis) return

        val status = GlucoseFormatter.evaluateStatus(reading.valueMgDl, settings)
        if (status == GlucoseStatus.IN_RANGE) {
            lastAlertStatus = null
            return
        }

        // Cooldown di 10 minuti per lo stesso stato di allarme
        if (lastAlertStatus == status && (now - lastAlertTimestamp) < 10 * 60_000L) {
            return
        }

        lastAlertStatus = status
        lastAlertTimestamp = now

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            2,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val silenceIntent = Intent(context, GlucoseMonitorService::class.java).apply {
            action = ACTION_SILENCE
        }
        val silencePendingIntent = PendingIntent.getService(
            context,
            3,
            silenceIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val formatted = GlucoseFormatter.formatWithUnit(reading.valueMgDl, settings.unit)
        val visibility = if (settings.publicLockscreenEnabled) {
            NotificationCompat.VISIBILITY_PUBLIC
        } else {
            NotificationCompat.VISIBILITY_PRIVATE
        }

        val alertNotification = NotificationCompat.Builder(context, CHANNEL_ALERT_ID)
            .setSmallIcon(R.drawable.ic_glucose_notification)
            .setColor(statusAccentColor(status))
            .setContentTitle("${status.labelIt}: $formatted ${reading.trendArrow.symbol}")
            .setContentText("Rilevato da ${reading.source.labelIt}. Tocca per aprire i dettagli.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(visibility)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                R.drawable.ic_glucose_notification,
                context.getString(R.string.notif_action_silence),
                silencePendingIntent
            )
            .build()

        systemNotificationManager.notify(ALERT_NOTIFICATION_ID, alertNotification)
    }

    fun cancelLiveNotification() {
        systemNotificationManager.cancel(LIVE_NOTIFICATION_ID)
    }

    private fun statusAccentColor(status: GlucoseStatus): Int {
        return when (status) {
            GlucoseStatus.CRITICAL_LOW, GlucoseStatus.LOW -> Color.parseColor("#EF4444")
            GlucoseStatus.IN_RANGE -> Color.parseColor("#0D9488")
            GlucoseStatus.HIGH, GlucoseStatus.CRITICAL_HIGH -> Color.parseColor("#F59E0B")
        }
    }

    private fun createNumericStatusBitmap(text: String): Bitmap {
        val size = 72
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = when {
                text.length <= 2 -> 48f
                text.length == 3 -> 38f
                else -> 30f
            }
        }
        val fontMetrics = paint.fontMetrics
        val x = size / 2f
        val y = size / 2f - (fontMetrics.ascent + fontMetrics.descent) / 2f
        canvas.drawText(text, x, y, paint)
        return bitmap
    }
}
