package me.dthuy.jobflow.data.sync

import android.content.Context
import androidx.work.WorkManager
import androidx.work.await
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.ErrorReporter
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.leftOrNull
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler

class WorkManagerTrackerSyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val errorReporter: ErrorReporter,
) : TrackerSyncScheduler {
    // Never throws: the mark is already in Room, and the next launch or sign-in sends it.
    override suspend fun schedule() {
        Either.catch(onError = { it }) { TrackerSyncWorker.enqueue(WorkManager.getInstance(context)) }
            .leftOrNull()
            ?.let { errorReporter.report(it, "Could not schedule the tracker sync") }
    }

    override suspend fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(TrackerSyncWorker.UNIQUE_WORK_NAME).await()
    }
}
