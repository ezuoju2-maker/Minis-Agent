package com.openminis.app.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.openminis.app.R
import com.openminis.app.logging.AppLogger

/**
 * Warns the user when the Keystore failed and credentials fell back to plain-text
 * storage. The downgrade used to be a log line only; users deserve to know their
 * API keys are unencrypted at rest until the Keystore recovers.
 */
object CredentialStorageNotifier {
    private const val TAG = "CredentialStorage"
    const val CHANNEL_ID = "minis_credential_storage"
    private const val NOTIFICATION_ID = 0x4D53 //"MS"

    fun notifyDegraded(context: Context, fileName: String) {
        try {
            ensureChannel(context)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.notif_credential_plain_title))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(context.getString(R.string.notif_credential_plain_body, fileName)),
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            val manager = ContextCompat.getSystemService(context, NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, notification)
        } catch (se: SecurityException) {
            AppLogger.info(TAG, "notify denied (POST_NOTIFICATIONS not granted)")
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "notifyDegraded failed: ${t.message}")
        }
    }

    private fun ensureChannel(context: Context) {
        val manager = ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notif_credential_plain_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        )
        manager.createNotificationChannel(channel)
    }
}
