package me.dthuy.jobflow.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.data.push.PushNotifications
import me.dthuy.jobflow.domain.repository.FeedRepository
import timber.log.Timber

/**
 * Refreshes the cached feed when the server pushes, so the Job tab opens on what it just matched. The server scans and
 * matches; this only downloads the result. Expedited, so it runs at once even with the app closed; out of quota it
 * runs as ordinary work. Watch runs in logcat (tag `FeedSync`) or in Android Studio's App Inspection, Background Task
 * Inspector.
 */
@HiltWorker
class FeedSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val feedRepository: FeedRepository,
    private val notifications: PushNotifications,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = feedRepository.sync().fold(
        onLeft = { error ->
            Timber.tag(TAG).i("Sync failed (attempt %d): %s", runAttemptCount, error)
            when (error) {
                // Passing failures: WorkManager retries with backoff.
                DataSourceError.NetworkUnavailable, DataSourceError.ServerUnavailable,
                DataSourceError.StorageUnavailable,
                -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
                // Signed out, an old app or a full disk: retrying cannot help; the next push or visit syncs again.
                else -> Result.failure()
            }
        },
        onRight = { page ->
            val unseen = page.overview?.newCount ?: 0
            Timber.tag(TAG).i("Synced %d jobs, %d unseen", page.items.size, unseen)
            // Only after a sync: it proves someone is signed in, and its count is the server's unseen total.
            if (inputData.getBoolean(KEY_ALERT, false) && unseen > 0) notifications.showNewJobs(unseen)
            Result.success()
        },
    )

    // Below Android 12 expedited work runs as a foreground service, which must show a notification.
    override suspend fun getForegroundInfo(): ForegroundInfo = notifications.syncInProgress()

    companion object {
        const val UNIQUE_WORK_NAME = "feed-sync-on-push"
        private const val TAG = "FeedSync"
        private const val MAX_RETRIES = 3
        private val BACKOFF_DELAY: Duration = Duration.ofSeconds(30)
        private const val KEY_ALERT = "alert"

        /**
         * [alert]: after the sync, show the new-jobs notification. shortcut: a feed_ready push that replaces a waiting
         * new_matches sync drops that alert; both come minutes apart in practice. Merge the flags if they ever do not.
         */
        fun input(alert: Boolean): Data = workDataOf(KEY_ALERT to alert)

        /**
         * REPLACE: a push while a sync waits or runs starts one fresh sync, which reads the newest matches. A running
         * sync may have read the feed before them; letting it finish (KEEP) would drop the push.
         */
        fun enqueue(workManager: WorkManager, alert: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<FeedSyncWorker>()
                .setInputData(input(alert))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
