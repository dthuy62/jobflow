package me.dthuy.jobflow.domain.devpush

import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either

/** The two pushes the server sends: one that shows a notification, one that only refreshes the feed. */
enum class DevPushType { NEW_MATCHES, FEED_READY }

enum class DevPushState { QUEUED, SENDING, SENT, FAILED }

/** What the server knows about a test push. [error] is FCM's or the worker's code; set while it is retried too. */
data class DevPushOutcome(val state: DevPushState, val sent: Long, val error: String?)

/** Development only: sends a test push to this user's devices through the real queue, worker and FCM. */
interface DevPushRepository {
    /** Each push this phone receives while the app runs, whoever sent it. */
    val arrivals: Flow<Unit>

    /** Queues the push and returns its id. */
    suspend fun send(type: DevPushType): Either<DataSourceError, String>

    suspend fun status(id: String): Either<DataSourceError, DevPushOutcome>
}
