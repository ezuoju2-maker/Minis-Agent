package com.openminis.app.offload

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.openminis.app.logging.AppLogger

class AlarmReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "AlarmReceiver"
        private const val NOTIFICATION_GROUP = "minis_alarm_group"
    }

    override fun onReceive(context: Context, intent: Intent) {
        // Board 16: the official exact-alarm permission-state broadcast.
        // Before this board a task already degraded to setAndAllowWhileIdle
        // stayed inexact forever after the user granted the permission. The
        // platform sends this as a foreground broadcast to manifest receivers
        // too, but STILL requires a fresh canScheduleExactAlarms() read — the
        // permission may have been revoked again by delivery time.
        val exactGuard = com.openminis.app.scheduled.contract.ExactAlarmPermissionGuard
        if (intent.action == exactGuard.ACTION) {
            val canSchedule = if (android.os.Build.VERSION.SDK_INT >= exactGuard.MIN_API) {
                runCatching {
                    context.getSystemService(android.app.AlarmManager::class.java)
                        ?.canScheduleExactAlarms() ?: false
                }.getOrDefault(false)
            } else {
                true
            }
            val verdict = exactGuard.onBroadcast(intent.action, canSchedule)
            AppLogger.info(TAG, exactGuard.line(verdict))
            if (verdict.shouldReschedule) {
                try {
                    com.openminis.app.scheduled.ScheduledTaskManager(context).rescheduleAll()
                } catch (t: Throwable) {
                    AppLogger.warning(TAG, "permission-state rescheduleAll failed: ${t.message}")
                }
            }
            return
        }

        // Clock / timezone / date / locale changes. These are named
        // Android 12 background-FGS-start exemptions AND they move absolute
        // RTC_WAKEUP triggers, so board 16's documented clock_change_rearm_gap
        // is closed here. The EARLY return matters: the fall-through branch
        // below reads EXTRA_ALARM_ID (default "unknown" / "Alarm") and would
        // otherwise post a spurious "Minis Alarm" notification.
        val recovery = com.openminis.app.service.contract.SystemBroadcastRecoveryGuard
        if (recovery.isRecoveryAction(intent.action)) {
            val verdict = recovery.onBroadcast(intent.action)
            AppLogger.info(TAG, recovery.line(verdict))
            val startPolicy = com.openminis.app.service.contract.ForegroundServiceStartPolicy
            AppLogger.info(TAG, startPolicy.line(startPolicy.onSystemBroadcast(intent.action)))
            if (verdict.shouldReschedule) {
                try {
                    com.openminis.app.scheduled.ScheduledTaskManager(context).rescheduleAll()
                } catch (t: Throwable) {
                    AppLogger.warning(TAG, "clock-change rescheduleAll failed: ${t.message}")
                }
            }
            return
        }

        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            AppLogger.info(TAG, "${intent.action} — re-registering scheduled task alarms")
            try {
                com.openminis.app.scheduled.ScheduledTaskManager(context).rescheduleAll()
            } catch (t: Throwable) {
                AppLogger.warning(TAG, "scheduled-task rescheduleAll failed: ${t.message}")
            }
            return
        }

        val alarmId = intent.getStringExtra(AlarmOffloadManager.EXTRA_ALARM_ID) ?: "unknown"
        val label = intent.getStringExtra(AlarmOffloadManager.EXTRA_ALARM_LABEL) ?: "Alarm"

        AppLogger.debug(TAG, "Alarm triggered: id=$alarmId label=$label")

        if (alarmId != "unknown") {
            try {
                AlarmOffloadManager(context).onAlarmFired(alarmId)
            } catch (e: Throwable) {
                AppLogger.warning(TAG, "onAlarmFired($alarmId) failed: ${e.message}")
            }
        }

        val notificationId = alarmId.hashCode() and 0x7FFFFFFF

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val contentPi = if (launchIntent != null) {
            PendingIntent.getActivity(
                context,
                notificationId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        } else {
            null
        }

        val notification = NotificationCompat.Builder(context, AlarmOffloadManager.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Minis Alarm")
            .setContentText(label)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setGroup(NOTIFICATION_GROUP)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .apply { if (contentPi != null) setContentIntent(contentPi) }
            .build()

        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as android.app.NotificationManager
            nm.notify(notificationId, notification)
        } catch (e: SecurityException) {
            AppLogger.error(TAG, "Cannot post notification – missing POST_NOTIFICATIONS permission: ${e.message}")
        }
    }
}
