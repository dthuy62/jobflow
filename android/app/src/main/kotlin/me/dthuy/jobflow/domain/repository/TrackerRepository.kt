package me.dthuy.jobflow.domain.repository

import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.TrackedJob
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus

interface TrackerRepository {
    /** [status] null means every status. */
    fun observeTracked(status: TrackerStatus?, sort: TrackerSort): Flow<Either<DataSourceError, List<TrackedJob>>>

    fun observeStatus(jobId: String): Flow<TrackerStatus?>

    /** null removes the mark. Written to Room at once; the worker sends it. */
    suspend fun mark(job: Job, status: TrackerStatus?): Either<DataSourceError, Unit>
}

/** Asks for the marks waiting in Room to be sent, once there is a network. */
interface TrackerSyncScheduler {
    suspend fun schedule()

    /** Stops a queued or running sync; throws if it could not. */
    suspend fun cancel()
}
