package me.dthuy.jobflow.data.repository.impl

import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.map
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.toDomain
import me.dthuy.jobflow.data.remote.healthOrThrow
import me.dthuy.jobflow.domain.model.HealthSnapshot
import me.dthuy.jobflow.domain.repository.HealthRepository

/** App-scoped, so the last check's answer outlives the screen that asked for it. Every check asks the server. */
@Singleton
class HealthRepositoryImpl @Inject constructor(private val api: JobFlowApi, private val clock: Clock) :
    HealthRepository {
    private val _latest = MutableStateFlow<HealthSnapshot?>(null)
    override val latest: StateFlow<HealthSnapshot?> = _latest.asStateFlow()

    override suspend fun refresh(): HealthSnapshot = HealthSnapshot(
        result = Either.catch(onError = ApiErrorMapper::map) { api.getHealth().healthOrThrow() }
            .map { it.toDomain() },
        checkedAt = clock.instant(),
    ).also { _latest.value = it }
}
