package me.dthuy.jobflow.data.repository.impl

import javax.inject.Inject
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.toDomain
import me.dthuy.jobflow.data.remote.dto.toDto
import me.dthuy.jobflow.domain.model.Preferences
import me.dthuy.jobflow.domain.repository.PreferencesRepository

/** No cache: the server is the only copy, and a guest's preferences move to the member on sign-in. */
class PreferencesRepositoryImpl @Inject constructor(private val api: JobFlowApi) : PreferencesRepository {
    override suspend fun get(): Either<DataSourceError, Preferences> =
        Either.catch(onError = ApiErrorMapper::map) { api.getPreferences().toDomain() }

    override suspend fun save(preferences: Preferences): Either<DataSourceError, Preferences> =
        Either.catch(onError = ApiErrorMapper::map) { api.putPreferences(preferences.toDto()).toDomain() }
}
