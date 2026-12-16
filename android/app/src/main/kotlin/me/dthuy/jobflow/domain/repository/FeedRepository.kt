package me.dthuy.jobflow.domain.repository

import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.model.FeedPage

/** The signed-in user's feed: a cached first page that a sync replaces, so the Job tab opens without the network. */
interface FeedRepository {
    /** The cached first page, or null before the first sync and while signed out. Emits again after each sync. */
    fun cachedFeed(): Flow<Either<DataSourceError, FeedPage?>>

    /**
     * Fetches the first page and caches it. The server resets its new-match count on every fetch, so the cache adds it
     * up: a background sync passes [seen] false and keeps counting; the screen passes true, gets every unseen match in
     * the returned page's count and starts the stored count again at zero.
     */
    suspend fun sync(seen: Boolean): Either<DataSourceError, FeedPage>
}
