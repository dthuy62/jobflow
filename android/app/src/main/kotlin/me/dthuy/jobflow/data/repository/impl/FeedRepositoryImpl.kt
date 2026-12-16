package me.dthuy.jobflow.data.repository.impl

import java.time.Instant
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
import me.dthuy.jobflow.data.local.entity.FeedOverviewEntity
import me.dthuy.jobflow.data.local.entity.toDomain
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.domain.auth.AuthenticationService
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.model.FeedOverview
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
        .catchToEither(CoreErrorMapper::map)

    override suspend fun sync(seen: Boolean): Either<DataSourceError, FeedPage> {
        val owner = authentication.session.value.ownerId() ?: return DataSourceError.SessionExpired.left()
        return Either.catch(onError = ApiErrorMapper::map) { api.getFeed() }.flatMap { dto ->
            Either.catch(onError = CoreErrorMapper::map) {
                val overview = FeedOverviewEntity(
                    ownerUserId = owner,
                    newCount = dto.overview?.newCount?.toInt() ?: 0,
                    totalCount = dto.overview?.totalCount?.toInt() ?: dto.items.size,
                    lastScanAtEpochMillis = dto.overview?.lastScanAt?.let { Instant.parse(it).toEpochMilli() },
                    matching = dto.state == "matching",
                )
                val items = dto.items.mapIndexed { position, item -> item.toEntity(owner, position) }
                val unseen = dao.saveFeed(owner, items, overview, seen)
                FeedPage(
                    items = items.map { it.toDomain() },
                    nextCursor = dto.nextCursor,
                    matching = overview.matching,
                    overview = FeedOverview(
                        newCount = unseen,
                        totalCount = overview.totalCount,
                        lastScanAt = overview.toDomain().lastScanAt,
                    ),
                )
            }
        }
    }

    private fun Session.ownerId(): String? = when (this) {
        is Session.Guest -> userId.value
        is Session.Member -> userId.value
        else -> null
    }
}
