package me.dthuy.jobflow.data.repository.impl

import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import me.dthuy.jobflow.core.common.CoreErrorMapper
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.catchToEither
import me.dthuy.jobflow.core.common.flatMap
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.local.dao.FeedDao
import me.dthuy.jobflow.data.local.entity.toDomain
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.data.local.entity.toOverviewEntity
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.toDomain
import me.dthuy.jobflow.domain.auth.AuthenticationService
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.repository.FeedRepository

class FeedRepositoryImpl @Inject constructor(
    private val api: JobFlowApi,
    private val dao: FeedDao,
    private val authentication: AuthenticationService,
) : FeedRepository {
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun cachedFeed(): Flow<Either<DataSourceError, FeedPage?>> = authentication.session
        .flatMapLatest { session ->
            val owner = session.ownerId() ?: return@flatMapLatest flowOf(null)
            combine(dao.observeFeed(owner), dao.observeOverview(owner)) { items, overview ->
                overview?.let {
                    FeedPage(
                        items = items.map { item -> item.toDomain() },
                        nextCursor = null,
                        matching = it.matching,
                        overview = it.toDomain(),
                    )
                }
            }
        }
        // A Room failure ends the stream with one Left; the screen keeps what it showed until it is opened again.
        .catchToEither(CoreErrorMapper::map)

    override suspend fun sync(): Either<DataSourceError, FeedPage> = fetchAndStore(markSeen = false)

    override suspend fun syncAndMarkSeen(): Either<DataSourceError, FeedPage> = fetchAndStore(markSeen = true)

    private suspend fun fetchAndStore(markSeen: Boolean): Either<DataSourceError, FeedPage> {
        val owner = authentication.session.value.ownerId() ?: return DataSourceError.SessionExpired.left()
        return Either.catch(onError = ApiErrorMapper::map) { api.getFeed(seen = markSeen) }.flatMap { dto ->
            Either.catch(onError = CoreErrorMapper::map) {
                val overview = dto.toOverviewEntity(owner)
                // Once marked seen the server counts from zero again, and the cache keeps its count.
                dao.saveFeed(
                    ownerUserId = owner,
                    feed = dto.items.mapIndexed { position, item -> item.toEntity(owner, position) },
                    overview = if (markSeen) overview.copy(newCount = 0) else overview,
                )
                dto.toDomain()
            }
        }
    }

    private fun Session.ownerId(): String? = when (this) {
        is Session.Guest -> userId.value
        is Session.Member -> userId.value
        else -> null
    }
}
