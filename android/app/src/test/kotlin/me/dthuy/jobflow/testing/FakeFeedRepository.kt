package me.dthuy.jobflow.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.repository.FeedRepository

/**
 * Answers each [sync] call with the next of [answers], then keeps repeating the last one. A successful sync is also
 * written to [cache], as the real repository does.
 */
class FakeFeedRepository(vararg answers: Either<DataSourceError, FeedPage>, cached: FeedPage? = null) : FeedRepository {
    private val queue = ArrayDeque(answers.toList())
    val cache = MutableStateFlow<Either<DataSourceError, FeedPage?>>(cached.right())
    var calls = 0
    var lastSeen: Boolean? = null

    override fun cachedFeed(): Flow<Either<DataSourceError, FeedPage?>> = cache

    override suspend fun sync(seen: Boolean): Either<DataSourceError, FeedPage> {
        calls++
        lastSeen = seen
        val answer = if (queue.size > 1) queue.removeFirst() else queue.first()
        if (answer is Either.Right) cache.value = answer.value.right()
        return answer
    }
}
