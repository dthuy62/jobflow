package me.dthuy.jobflow.testing

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.model.JobPosting
import me.dthuy.jobflow.domain.repository.FeedRepository

/**
 * Answers each sync with the next of [answers], then keeps repeating the last one. A successful sync is written to
 * [cache] as the real repository does: marking the feed seen stores a new count of zero.
 */
class FakeFeedRepository(vararg answers: Either<DataSourceError, FeedPage>, cached: FeedPage? = null) : FeedRepository {
    private val queue = ArrayDeque(answers.toList())
    val cache = MutableStateFlow<Either<DataSourceError, FeedPage?>>(cached.right())
    val calls = mutableListOf<String>()

    /** How long the server takes to answer, in ms; it acts on a call (its seen marker moves) as the call starts. */
    var latency = 0L

    override fun observeFeed(): Flow<Either<DataSourceError, FeedPage?>> = cache

    override suspend fun sync(): Either<DataSourceError, FeedPage> = answer(SYNC, markSeen = false)

    override suspend fun syncAndMarkSeen(): Either<DataSourceError, FeedPage> = answer(MARK_SEEN, markSeen = true)

    /** What [job] answers; a job never set is not found. */
    var posting: Either<DataSourceError, JobPosting> = DataSourceError.Unexpected.left()

    override suspend fun job(jobId: String): Either<DataSourceError, JobPosting> {
        calls += JOB
        return posting
    }

    private suspend fun answer(call: String, markSeen: Boolean): Either<DataSourceError, FeedPage> {
        calls += call
        val answer = if (queue.size > 1) queue.removeFirst() else queue.first()
        delay(latency)
        if (answer is Either.Right) {
            val page = answer.value
            cache.value = (if (markSeen) page.copy(overview = page.overview?.copy(newCount = 0)) else page).right()
        }
        return answer
    }

    companion object {
        const val SYNC = "sync"
        const val JOB = "job"
        const val MARK_SEEN = "syncAndMarkSeen"
    }
}
