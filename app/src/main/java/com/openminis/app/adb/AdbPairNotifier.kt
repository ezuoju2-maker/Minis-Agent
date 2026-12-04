package com.openminis.app.adb

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.openminis.app.MainActivity
import com.openminis.app.R
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.runBlocking

/**
 * Pairs from the shade: the notification carries a RemoteInput, so the six-digit
 * code is typed without leaving whatever screen shows it.
 */
object AdbPairNotifier {

    private const val TAG = "AdbPairNotifier"
    const val CHANNEL_ID = "minis_adb_pair"
    const val KEY_CODE = "adb_pair_code"
    const val ACTION_PAIR = "com.openminis.app.action.ADB_PAIR"
    const val ACTION_CANCEL = "com.openminis.app.action.ADB_PAIR_CANCEL"
    private const val NOTIFICATION_ID = 0xADB

    fun canPost(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun requestInput(context: Context, pairPort: Int) {
        val manager = NotificationManagerCompat.from(context)
        ensureChannel(context)
        val remoteInput = RemoteInput.Builder(KEY_CODE)
            .setLabel(context.getString(R.string.adb_pairr_input_label))
            .build()
        val pairIntent = PendingIntent.getBroadcast(
            context,
            1,
            Intent(context, AdbPairReceiver::class.java).setAction(ACTION_PAIR),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val action = NotificationCompat.Action.Builder(
            R.drawable.ic_notification_hourglass,
            context.getString(R.string.adb_pairr_action),
            pairIntent,
        ).addRemoteInput(remoteInput).setAllowGeneratedReplies(true).build()

        val cancelIntent = PendingIntent.getBroadcast(
            context,
            2,
            Intent(context, AdbPairReceiver::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val body = if (pairPort > 0) {
            context.getString(R.string.adb_pairr_text, pairPort.toString())
        } else {
            context.getString(R.string.adb_pairr_text_auto)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.adb_pairr_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(action)
            .addAction(
                NotificationCompat.Action.Builder(
                    R.drawable.ic_notification_question,
                    context.getString(R.string.common_cancel),
                    cancelIntent,
                ).build(),
            )
            .build()

        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            AppLogger.info(TAG, "notify denied: ${e.message}")
        }
    }

    fun showResult(context: Context, ok: Boolean, message: String) {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context,
            3,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val body = if (pairPort > 0) {
            context.getString(R.string.adb_pairr_text, pairPort.toString())
        } else {
            context.getString(R.string.adb_pairr_text_auto)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(
                context.getString(if (ok) R.string.adb_pairr_ok_title else R.string.adb_pairr_fail_title),
            )
            .setContentText(message.take(140))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.take(600)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    fun clear(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.adb_pairr_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.adb_pairr_channel_desc)
                setShowBadge(false)
            },
        )
    }
}

class AdbPairReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AdbPairNotifier.ACTION_CANCEL) {
            AdbPairNotifier.clear(context)
            return
        }
        val typed = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(AdbPairNotifier.KEY_CODE)
            ?.toString()
            .orEmpty()
        val digits = typed.filter(Char::isDigit)
        val app = context.applicationContext
        AdbManager.init(app)

        if (digits.length < 6) {
            AdbPairNotifier.showResult(app, false, app.getString(R.string.adb_pairr_bad_code))
            return
        }

        val pending = goAsync()
        Thread {
            val ok = try {
                runBlocking {
                    AdbManager.ensureBinary()
                    if (!AdbManager.isInstalled()) {
                        AdbPairNotifier.showResult(
                            app,
                            false,
                            app.getString(R.string.adb_pairr_not_ready),
                        )
                        return@runBlocking false
                    }
                    val pair = AdbManager.pairWithCode(digits)
                    if (!pair.succeeded) {
                        AdbPairNotifier.showResult(app, false, pair.combined.ifBlank { "pair failed" })
                        false
                    } else {
                        val state = AdbManager.snapshot()
                        val message = if (state.state == AdbManager.State.CONNECTED) {
                            app.getString(R.string.adb_pairr_connected, state.serial)
                        } else {
                            app.getString(R.string.adb_pairr_paired_only)
                        }
                        AdbPairNotifier.showResult(app, state.state == AdbManager.State.CONNECTED, message)
                        state.state == AdbManager.State.CONNECTED
                    }
                }
            } catch (t: Throwable) {
                AdbPairNotifier.showResult(app, false, t.message ?: t.javaClass.simpleName)
                false
            } finally {
                pending.finish()
            }
            AppLogger.info("AdbPairReceiver", "shade pairing finished ok=$ok")
        }.start()
    }
}
