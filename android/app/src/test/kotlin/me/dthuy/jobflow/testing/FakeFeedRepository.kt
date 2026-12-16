package me.dthuy.jobflow.testing

import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.repository.FeedRepository

/** Answers each [firstPage] call with the next of [answers], then keeps repeating the last one. */
class FakeFeedRepository(vararg answers: Either<DataSourceError, FeedPage>) : FeedRepository {
    private val queue = ArrayDeque(answers.toList())
    var calls = 0

    override suspend fun firstPage(): Either<DataSourceError, FeedPage> {
        calls++
        return if (queue.size > 1) queue.removeFirst() else queue.first()
    }
}
