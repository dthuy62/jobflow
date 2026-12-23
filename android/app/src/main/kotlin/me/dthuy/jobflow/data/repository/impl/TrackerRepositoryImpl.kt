package me.dthuy.jobflow.data.repository.impl

import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import me.dthuy.jobflow.core.common.CoreErrorMapper
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.catchToEither
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.map
import me.dthuy.jobflow.data.local.dao.TrackerDao
import me.dthuy.jobflow.data.local.entity.toDomain
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.data.remote.toWireEnum
import me.dthuy.jobflow.domain.auth.AuthenticationService
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.TrackedJob
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.domain.repository.TrackerRepository
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler

class TrackerRepositoryImpl @Inject constructor(
    private val dao: TrackerDao,
    private val authentication: AuthenticationService,
    private val scheduler: TrackerSyncScheduler,
    private val clock: Clock,
) : TrackerRepository {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeTracked(
        status: TrackerStatus?,
        sort: TrackerSort,
    ): Flow<Either<DataSourceError, List<TrackedJob>>> = authentication.session
        .flatMapLatest { session ->
            val owner = session.userId?.value ?: return@flatMapLatest flowOf(emptyList<TrackedJob>())
            dao.observeMarked(owner, status?.wireValue, sort == TrackerSort.NEWEST_FIRST).map { rows ->
                rows.mapNotNull { row ->
                    val rowStatus = row.entry.status?.toWireEnum(TrackerStatus::wireValue)
                    // An unknown status came from a newer server: it has no place in a list this app version can show.
                    if (rowStatus == null || rowStatus == TrackerStatus.UNKNOWN) {
                        null
                    } else {
                        TrackedJob(row.job.toDomain(), rowStatus, row.entry.updatedAt)
                    }
                }
            }
        }
        .catchToEither(CoreErrorMapper::map)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeStatus(jobId: String): Flow<TrackerStatus?> = authentication.session.flatMapLatest { session ->
        val owner = session.userId?.value ?: return@flatMapLatest flowOf(null)
        dao.observeStatus(owner, jobId).map { it?.toWireEnum(TrackerStatus::wireValue) }
    }

    override suspend fun mark(job: Job, status: TrackerStatus?): Either<DataSourceError, Unit> {
        val owner = authentication.session.value.userId?.value ?: return DataSourceError.SessionExpired.left()
        // Room keeps epoch millis and the worker matches updatedAt exactly, so the value is cut to millis here.
        val now = Instant.now(clock).truncatedTo(ChronoUnit.MILLIS)
        val written = Either.catch(onError = CoreErrorMapper::map) {
            dao.mark(owner, job.toEntity(), job.jobId, status?.wireValue, now)
        }
        return written.map { scheduler.schedule() }
    }
}
