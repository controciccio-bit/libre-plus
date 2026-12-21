package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.GlucoPulseApplication
import com.example.data.ReminderReschedulePlanner
import com.example.data.SecondPartAction
import com.example.data.SecondPartOutcomeHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val cloudId = intent.getStringExtra(ReminderScheduler.EXTRA_CLOUD_ID).orEmpty()
        val userId = intent.getStringExtra(ReminderScheduler.EXTRA_USER_ID).orEmpty()
        val mealTitle = intent.getStringExtra(ReminderScheduler.EXTRA_MEAL_TITLE).orEmpty()
            .ifBlank { "Pasto" }
        val extendedUnits = intent.getDoubleExtra(ReminderScheduler.EXTRA_EXTENDED_UNITS, 0.0)
        val scheduledAt = intent.getLongExtra(
            ReminderScheduler.EXTRA_SCHEDULED_AT_MILLIS,
            System.currentTimeMillis()
        )

        when (action) {
            ReminderScheduler.ACTION_SECOND_PART_TRIGGER,
            ReminderScheduler.ACTION_SECOND_PART_REPEAT -> {
                val pendingResult = goAsync()
                val app = context.applicationContext as? GlucoPulseApplication
                val now = System.currentTimeMillis()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repo = app?.repository
                        val entry = if (repo != null && cloudId.isNotBlank()) {
                            repo.getLocalLogByCloudId(cloudId)
                                ?: if (userId.isNotBlank()) repo.getMealLogByCloudId(userId, cloudId) else null
                        } else null

                        if (entry != null && !entry.isPendingSecondPart()) {
                            ReminderScheduler.cancelSecondPartReminder(context, cloudId)
                            return@launch
                        }

                        val effectiveScheduled = entry?.secondPartScheduledAtMillis ?: scheduledAt
                        val overdueMillis = now - effectiveScheduled

                        if (entry != null && overdueMillis >= ReminderReschedulePlanner.OVERDUE_EXPIRATION_MILLIS) {
                            ReminderScheduler.cancelSecondPartReminder(context, cloudId)
                            repo?.markSecondPartExpired(entry, now)
                            return@launch
                        }

                        if (action == ReminderScheduler.ACTION_SECOND_PART_REPEAT || overdueMillis > 5 * 60_000L) {
                            ReminderScheduler.showOverdueSecondPartNotification(
                                context = context,
                                cloudId = cloudId,
                                userId = userId,
                                mealTitle = entry?.title ?: mealTitle,
                                extendedUnits = entry?.effectiveExtendedUnits() ?: extendedUnits,
                                scheduledAtMillis = effectiveScheduled
                            )
                        } else {
                            ReminderScheduler.showSecondPartNotification(
                                context = context,
                                cloudId = cloudId,
                                userId = userId,
                                mealTitle = entry?.title ?: mealTitle,
                                extendedUnits = entry?.effectiveExtendedUnits() ?: extendedUnits,
                                scheduledAtMillis = effectiveScheduled
                            )
                        }

                        // Repeat every 30 min until DONE / SNOOZE / SKIP or 2h expiration
                        val nextRepeat = now + ReminderReschedulePlanner.REPEAT_INTERVAL_MILLIS
                        val shouldScheduleRepeat = if (entry != null) {
                            ReminderReschedulePlanner.shouldRepeatSecondPart(entry, nextRepeat)
                        } else {
                            nextRepeat - effectiveScheduled < ReminderReschedulePlanner.OVERDUE_EXPIRATION_MILLIS
                        }
                        if (shouldScheduleRepeat && cloudId.isNotBlank()) {
                            ReminderScheduler.scheduleSecondPartRepeat(
                                context = context,
                                cloudId = cloudId,
                                userId = userId,
                                mealTitle = entry?.title ?: mealTitle,
                                extendedUnits = entry?.effectiveExtendedUnits() ?: extendedUnits,
                                originalScheduledAtMillis = effectiveScheduled,
                                repeatTriggerAtMillis = nextRepeat
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            ReminderScheduler.ACTION_GLUCOSE_2H_TRIGGER -> {
                ReminderScheduler.showGlucose2hNotification(
                    context = context,
                    cloudId = cloudId,
                    mealTitle = mealTitle
                )
            }

            ReminderScheduler.ACTION_HYPO_RECHECK_TRIGGER -> {
                ReminderScheduler.showHypoRecheckNotification(
                    context = context,
                    cloudId = cloudId
                )
            }

            ReminderScheduler.ACTION_SECOND_PART_DONE,
            ReminderScheduler.ACTION_SECOND_PART_SNOOZE,
            ReminderScheduler.ACTION_SECOND_PART_SKIP -> {
                ReminderScheduler.cancelSecondPartReminder(context, cloudId)

                val outcomeAction = when (action) {
                    ReminderScheduler.ACTION_SECOND_PART_DONE -> SecondPartAction.MARK_DONE
                    ReminderScheduler.ACTION_SECOND_PART_SNOOZE -> SecondPartAction.SNOOZE_15M
                    else -> SecondPartAction.SKIP
                }

                if (outcomeAction == SecondPartAction.SNOOZE_15M && cloudId.isNotBlank()) {
                    ReminderScheduler.scheduleSecondPartReminder(
                        context = context,
                        cloudId = cloudId,
                        userId = userId,
                        mealTitle = mealTitle,
                        extendedUnits = extendedUnits,
                        triggerAtMillis = System.currentTimeMillis() + SecondPartOutcomeHelper.SNOOZE_DURATION_MILLIS
                    )
                }

                if (cloudId.isBlank()) return
                val pendingResult = goAsync()
                val app = context.applicationContext as? GlucoPulseApplication
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val repo = app?.repository ?: return@launch
                        val localEntry = repo.getLocalLogByCloudId(cloudId)
                        val entry = localEntry ?: (if (userId.isNotBlank()) repo.getMealLogByCloudId(userId, cloudId) else null)
                            ?: return@launch
                        repo.recordSecondPartOutcome(entry, outcomeAction)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}
