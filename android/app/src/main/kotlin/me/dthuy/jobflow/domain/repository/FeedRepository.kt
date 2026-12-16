package me.dthuy.jobflow.domain.repository

import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.model.FeedPage

interface FeedRepository {
    /** The first page of the signed-in user's matches, with the overview. Fetching it resets the new-match count. */
    suspend fun firstPage(): Either<DataSourceError, FeedPage>
}
