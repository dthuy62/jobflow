package me.dthuy.jobflow.domain.repository

import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.model.JobPosting

/** The signed-in user's feed: a cached first page that a sync replaces, so the Job tab opens without the network. */
interface FeedRepository {
    /** The cached first page, or null before the first sync and while signed out. Emits again after each sync. */
    fun observeFeed(): Flow<Either<DataSourceError, FeedPage?>>

    /** Fetches the first page and caches it, leaving the server's "new since last seen" count running. */
    suspend fun sync(): Either<DataSourceError, FeedPage>

    /**
     * Fetches the first page as the user opens the feed. The returned page counts what is new since their last visit;
     * the server then starts counting again, so the cached count drops to zero.
     */
    suspend fun syncAndMarkSeen(): Either<DataSourceError, FeedPage>

    /** One job with its description, from the server: the cache holds no description. */
    suspend fun job(jobId: String): Either<DataSourceError, JobPosting>
}
