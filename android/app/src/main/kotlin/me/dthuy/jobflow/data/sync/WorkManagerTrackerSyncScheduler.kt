package me.dthuy.jobflow.data.sync

import android.content.Context
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import me.dthuy.jobflow.core.common.ErrorReporter
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler

class WorkManagerTrackerSyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val errorReporter: ErrorReporter,
) : TrackerSyncScheduler {
    // Never throws: the mark is already in Room, and the next launch or sign-in sends it.
    @Suppress("TooGenericExceptionCaught")
    override fun schedule() {
        try {
            TrackerSyncWorker.enqueue(WorkManager.getInstance(context))
        } catch (error: Exception) {
            errorReporter.report(error, "Could not schedule the tracker sync")
        }
    }
}
