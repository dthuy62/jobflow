package me.dthuy.jobflow.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import me.dthuy.jobflow.BuildConfig
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.domain.repository.FeedRepository
import timber.log.Timber

/**
 * Refreshes the cached feed in the background, so the Job tab opens on recent matches. The server scans and matches;
 * this only downloads what it found. WorkManager picks the moment (Doze and standby buckets can delay a run), so
 * the interval is a minimum gap, not a clock time. Watch runs in logcat (tag `FeedSync`) or in Android Studio's
 * App Inspection, Background Task Inspector.
 */
@HiltWorker
class FeedSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val feedRepository: FeedRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = feedRepository.sync().fold(
        onLeft = { error ->
            Timber.tag(TAG).i("Sync failed (attempt %d): %s", runAttemptCount, error)
            when (error) {
                // Passing failures: WorkManager retries with backoff inside this period.
                DataSourceError.NetworkUnavailable, DataSourceError.ServerUnavailable,
                DataSourceError.StorageUnavailable,
                -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
                // Signed out, an old app or a full disk: retrying cannot help, the next period tries again.
                else -> Result.failure()
            }
        },
        onRight = { page ->
            Timber.tag(TAG).i("Synced %d jobs, %d unseen", page.items.size, page.overview?.newCount ?: 0)
            Result.success()
        },
    )

    companion object {
        private const val UNIQUE_WORK_NAME = "feed-sync"
        private const val TAG = "FeedSync"

        // Debug builds use WorkManager's shortest period, 15 minutes, so a run can be watched while testing.
        private val SYNC_PERIOD: Duration = if (BuildConfig.DEBUG) Duration.ofMinutes(15) else Duration.ofHours(3)
        private const val MAX_RETRIES = 3
        private val BACKOFF_DELAY: Duration = Duration.ofMinutes(10)

        /** Schedules the sync once per install; calling it again keeps the schedule and its next run time. */
        fun schedule(workManager: WorkManager) {
            val request = PeriodicWorkRequestBuilder<FeedSyncWorker>(SYNC_PERIOD)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY)
                .build()
            // UPDATE keeps the next run time but applies a changed interval or constraints from a new app version.
            workManager.enqueueUniquePeriodicWork(UNIQUE_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
