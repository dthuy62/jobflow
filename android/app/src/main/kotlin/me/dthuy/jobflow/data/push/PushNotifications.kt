package me.dthuy.jobflow.data.push

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.OPEN_JOBS_ACTION

/**
 * The app's notifications: the "New jobs" alert, and the quiet one Android shows while a sync runs as a foreground
 * service (only below Android 12, where expedited work needs one). Channels are created at app start.
 */
@Singleton
class PushNotifications @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        manager.createNotificationChannelsCompat(
            listOf(
                NotificationChannelCompat.Builder(NEW_JOBS_CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                    .setName(context.getString(R.string.notification_channel_new_jobs))
                    .build(),
                NotificationChannelCompat.Builder(SYNC_CHANNEL, NotificationManagerCompat.IMPORTANCE_MIN)
                    .setName(context.getString(R.string.notification_channel_sync))
                    .build(),
            ),
        )
    }

    /** One notification id, so a later alert replaces the earlier one: its count is the unseen total. */
    fun showNewJobs(count: Int) {
        // Denied (Android 13+) or switched off: the data message still keeps the feed fresh, only the alert is missing.
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val text = context.resources.getQuantityString(R.plurals.notification_new_jobs, count, count)
        val notification = NotificationCompat.Builder(context, NEW_JOBS_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(text)
            .setContentIntent(openJobs())
            .setAutoCancel(true)
            .build()
        manager.notify(NEW_JOBS_ID, notification)
    }

    /** For a sync that runs as a foreground service. */
    fun syncInProgress(): ForegroundInfo {
        val notification = NotificationCompat.Builder(context, SYNC_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_sync))
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(SYNC_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(SYNC_ID, notification)
        }
    }

    // The launcher activity, told to show the Job tab; brought forward if it is already open.
    private fun openJobs(): PendingIntent {
        val intent = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent())
            .setAction(OPEN_JOBS_ACTION)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private companion object {
        const val NEW_JOBS_CHANNEL = "new_jobs"
        const val SYNC_CHANNEL = "sync"
        const val NEW_JOBS_ID = 1
        const val SYNC_ID = 2
    }
}
