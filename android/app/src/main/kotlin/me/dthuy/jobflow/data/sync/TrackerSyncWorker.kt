package me.dthuy.jobflow.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.SerializationException
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.CoreErrorMapper
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.ErrorReporter
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.flatMap
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.map
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.local.dao.TrackerDao
import me.dthuy.jobflow.data.local.entity.TrackerEntryEntity
import me.dthuy.jobflow.data.local.entity.TrackerEntryWithJob
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.TrackerEntryDto
import me.dthuy.jobflow.data.remote.dto.TrackerUpdateRequest
import me.dthuy.jobflow.domain.auth.AuthenticationService
import retrofit2.HttpException
import timber.log.Timber

/**
 * Sends the signed-in user's tracker marks that Room holds as dirty, then reads the server's whole list back. Each sent
 * row is settled only if it is still the one sent, so a tap made during the send stays dirty for the next run. Carries
 * no user id or token: it reads the session when it runs and sends only that user's rows. Sign-out cancels
 * `tracker-sync`, then clears Room (`DatabaseUserData`), so a run cannot write the old user's rows back.
 *
 * shortcut: a mark not yet sent is lost when the data becomes someone else's (sign-out, a member's expired session,
 * a guest ended with no sign-in sent, another account, a guest the backend did not merge), because `DatabaseUserData`
 * clears Room and this worker sends only the current user's rows. Accepted 2026-12-21. Send before clearing if users
 * report lost marks. A guest merged into an account loses none: their rows change owner, and the run their sign-in
 * starts sends them.
 */
@HiltWorker
class TrackerSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val dao: TrackerDao,
    private val api: JobFlowApi,
    private val authentication: AuthenticationService,
    private val errorReporter: ErrorReporter,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val owner = currentOwner() ?: return Result.failure()
        // A 404 means the job is gone, or that this server has no tracker API yet. Only a list that then loads tells
        // them apart, so these rows are dropped after the pull and stay dirty if it fails.
        val notFound = mutableListOf<TrackerEntryEntity>()
        return push(owner, notFound).flatMap { pull(owner) }.flatMap { drop(notFound) }.fold(
            onLeft = { error ->
                Timber.tag(TAG).i("Tracker sync failed (attempt %d): %s", runAttemptCount, error)
                when {
                    // The user changed mid-run: nothing is left to do for the old one, and a failure would also fail
                    // the new user's run appended behind this one.
                    currentOwner() != owner -> Result.success()
                    // Passing failures: the rows stay dirty and WorkManager retries with backoff.
                    error.isPassing() -> if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
                    // Signed out, an old app or a full disk: the rows stay dirty for the next mark, start or sign-in.
                    else -> Result.failure()
                }
            },
            onRight = { Result.success() },
        )
    }

    /** Sends every dirty row; those the server answers 404 to are added to [notFound], still dirty. */
    private suspend fun push(owner: String, notFound: MutableList<TrackerEntryEntity>): Either<DataSourceError, Unit> =
        local {
            dao.dirty(owner)
        }.flatMap { rows ->
            // Stops at the first row that ends the run; the rest stay dirty.
            rows.fold(Unit.right() as Either<DataSourceError, Unit>) { done, row ->
                done.flatMap { push(owner, row, notFound) }
            }
        }

    private suspend fun push(
        owner: String,
        row: TrackerEntryEntity,
        notFound: MutableList<TrackerEntryEntity>,
    ): Either<DataSourceError, Unit> {
        // The token belongs to whoever is signed in now: never send another owner's row with it.
        if (currentOwner() != owner) return DataSourceError.SessionExpired.left()
        return send(owner, row).fold(
            onLeft = { error ->
                when (error) {
                    NOT_FOUND -> {
                        notFound += row
                        Unit.right()
                    }
                    // Any other 4xx (a 401 is SessionExpired), with or without the API's body: retrying cannot fix
                    // the request, so the row goes and the later rows are still sent.
                    is DataSourceError.ApiRejected if !error.isPassing() -> {
                        errorReporter.report(IllegalStateException("Tracker mark rejected: ${error.code}"), TAG)
                        dropIfUnchanged(row)
                    }
                    else -> error.left()
                }
            },
            onRight = { entry ->
                if (entry == null) dropIfUnchanged(row) else local { dao.acceptFromServer(entry, row.updatedAt) }
            },
        )
    }

    /** The server's entry after a PUT 200, or null when the row is gone: a sent removal, or a PUT 204. */
    private suspend fun send(owner: String, row: TrackerEntryEntity): Either<DataSourceError, TrackerEntryWithJob?> =
        // Any 404, a proxy's page included: whether the job is gone is settled by the pull.
        Either.catch(
            onError = { if (it is HttpException && it.code() == HTTP_NOT_FOUND) NOT_FOUND else ApiErrorMapper.map(it) },
        ) {
            val updatedAt = row.updatedAt.toString()
            if (row.status == null) {
                api.deleteTracker(row.jobId, updatedAt)
                null
            } else {
                val response = api.putTracker(row.jobId, TrackerUpdateRequest(row.status, updatedAt))
                if (!response.isSuccessful) throw HttpException(response)
                // 204: a newer removal won on the server; it has no body.
                response.body()?.toEntity(owner)
            }
        }

    private suspend fun pull(owner: String): Either<DataSourceError, Unit> {
        val entries = mutableListOf<TrackerEntryWithJob>()
        var cursor: String? = null
        do {
            val page = Either.catch(onError = ApiErrorMapper::map) {
                val page = api.getTracker(cursor)
                // A server that repeats its cursor would keep this loop running until memory runs out.
                if (page.nextCursor != null && page.nextCursor == cursor) {
                    throw SerializationException("Tracker page repeated its cursor")
                }
                page.also { entries += it.items.map { item -> item.toEntity(owner) } }
            }.fold(onLeft = { return it.left() }, onRight = { it })
            cursor = page.nextCursor
        } while (cursor != null)
        // After a sign-out or switch the list is another user's: the new user's own run reads theirs.
        return local { if (currentOwner() == owner) dao.replaceFromServer(owner, entries) }
    }

    private suspend fun drop(gone: List<TrackerEntryEntity>): Either<DataSourceError, Unit> {
        if (gone.isNotEmpty()) Timber.tag(TAG).i("Dropping %d marks: the server no longer has the jobs", gone.size)
        return gone.fold(Unit.right() as Either<DataSourceError, Unit>) { done, row ->
            done.flatMap { dropIfUnchanged(row) }
        }
    }

    private suspend fun dropIfUnchanged(row: TrackerEntryEntity): Either<DataSourceError, Unit> =
        local { dao.deleteIfUnchanged(row.ownerUserId, row.jobId, row.updatedAt) }.map {}

    private suspend inline fun <T> local(block: () -> T): Either<DataSourceError, T> =
        Either.catch(onError = CoreErrorMapper::map, block = block)

    private fun currentOwner(): String? = authentication.session.value.userId?.value

    private fun DataSourceError.isPassing(): Boolean = when (this) {
        DataSourceError.NetworkUnavailable, DataSourceError.ServerUnavailable, DataSourceError.StorageUnavailable,
        -> true
        is DataSourceError.ApiRejected -> code in PASSING_CODES
        else -> false
    }

    private fun TrackerEntryDto.toEntity(owner: String) = TrackerEntryWithJob(
        TrackerEntryEntity(owner, job.jobId, status, Instant.parse(updatedAt), dirty = false),
        job.toEntity(),
    )

    companion object {
        const val UNIQUE_WORK_NAME = "tracker-sync"
        private const val TAG = "TrackerSync"
        private const val MAX_RETRIES = 3
        private const val HTTP_NOT_FOUND = 404
        private val BACKOFF_DELAY: Duration = Duration.ofSeconds(30)
        private val NOT_FOUND = DataSourceError.ApiRejected(ApiErrorCode.NOT_FOUND)

        // The API's codes for a 5xx or a limit: the same request can pass later.
        private val PASSING_CODES = setOf(
            ApiErrorCode.UNAVAILABLE,
            ApiErrorCode.UNEXPECTED_ERROR,
            ApiErrorCode.AUTH_UNAVAILABLE,
            ApiErrorCode.RATE_LIMITED,
        )

        /**
         * APPEND_OR_REPLACE: a mark made while a run waits or runs queues one more run after it. REPLACE (the other
         * workers' policy) would cancel a run mid-send and could starve under repeated taps; KEEP would drop the mark
         * once the running sync is past its push step. Runs appended behind a run that fails fail too, but the next
         * enqueue replaces the failed chain and dirty rows stay dirty, so a mark is only late, never lost.
         */
        fun enqueue(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<TrackerSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
