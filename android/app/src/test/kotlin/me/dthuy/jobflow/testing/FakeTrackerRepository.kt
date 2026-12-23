package me.dthuy.jobflow.testing

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.TrackedJob
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.domain.repository.TrackerRepository

/** Filters and sorts [marks] as the Room query does; [error], when set, is what every observer gets instead. */
class FakeTrackerRepository(vararg marks: TrackedJob) : TrackerRepository {
    val marks = MutableStateFlow(marks.toList())
    var error: DataSourceError? = null

    /** How long [observeTracked] takes to answer, as Room does. */
    var answerAfterMillis = 0L

    /** Every [mark] call; [markResult] is what the next ones answer. */
    val marked = mutableListOf<Pair<Job, TrackerStatus?>>()
    var markResult: Either<DataSourceError, Unit> = Unit.right()

    override fun observeTracked(
        status: TrackerStatus?,
        sort: TrackerSort,
    ): Flow<Either<DataSourceError, List<TrackedJob>>> = this.marks.map { all ->
        delay(answerAfterMillis)
        error?.let { return@map Either.Left(it) }
        val shown = all.filter { status == null || it.status == status }.sortedBy { it.updatedAt }
        (if (sort == TrackerSort.NEWEST_FIRST) shown.reversed() else shown).right()
    }

    override fun observeStatus(jobId: String): Flow<TrackerStatus?> =
        marks.map { all -> all.firstOrNull { it.job.jobId == jobId }?.status }

    override suspend fun mark(job: Job, status: TrackerStatus?): Either<DataSourceError, Unit> {
        marked += job to status
        return markResult
    }
}
