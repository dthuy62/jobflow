package me.dthuy.jobflow.data.repository.impl

import javax.inject.Inject
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.toDomain
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.repository.FeedRepository

// shortcut: no cache, the ViewModel keeps the last page while the screen lives; add the Room cache (FeedDao) with the
// overview when the feed must open offline.
class FeedRepositoryImpl @Inject constructor(private val api: JobFlowApi) : FeedRepository {
    override suspend fun firstPage(): Either<DataSourceError, FeedPage> =
        Either.catch(onError = ApiErrorMapper::map) { api.getFeed().toDomain() }
}
