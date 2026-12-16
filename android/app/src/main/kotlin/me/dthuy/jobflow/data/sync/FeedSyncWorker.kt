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
import java.util.concurrent.TimeUnit
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.domain.repository.FeedRepository

/**
 * Refreshes the cached feed in the background, so the Job tab opens on recent matches. The server scans and matches;
 * this only downloads what it found. WorkManager picks the moment (Doze and standby buckets can delay a run), so
 * [SYNC_HOURS] is a minimum gap, not a clock time.
 */
@HiltWorker
class FeedSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val feed: FeedRepository,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = feed.sync(seen = false).fold(
        onLeft = { error ->
            when (error) {
                // Passing failures: WorkManager retries with backoff inside this period.
                DataSourceError.NetworkUnavailable, DataSourceError.ServerUnavailable,
                DataSourceError.StorageUnavailable,
                -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
                // Signed out, an old app or a full disk: retrying cannot help, the next period tries again.
                else -> Result.failure()
            }
        },
        onRight = { Result.success() },
    )

    companion object {
        private const val NAME = "feed-sync"
        private const val SYNC_HOURS = 3L
        private const val MAX_RETRIES = 3

        /** Schedules the sync once per install; calling it again keeps the existing schedule. */
        fun schedule(workManager: WorkManager) {
            val request = PeriodicWorkRequestBuilder<FeedSyncWorker>(SYNC_HOURS, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
                .build()
            workManager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        private const val BACKOFF_MINUTES = 10L
    }
}
