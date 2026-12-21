package me.dthuy.jobflow.data.devpush

import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.push.PushArrivals
import me.dthuy.jobflow.data.remote.dto.DevPushDto
import me.dthuy.jobflow.data.remote.dto.DevPushRequest
import me.dthuy.jobflow.domain.devpush.DevPushOutcome
import me.dthuy.jobflow.domain.devpush.DevPushRepository
import me.dthuy.jobflow.domain.devpush.DevPushState
import me.dthuy.jobflow.domain.devpush.DevPushType
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

/** The server's development-only routes; they answer 404 outside development. */
interface DevPushApi {
    @POST("api/v1/dev/push")
    suspend fun send(@Body request: DevPushRequest): DevPushDto

    @GET("api/v1/dev/push/{pushId}")
    suspend fun status(@Path("pushId") id: String): DevPushDto
}

class DevPushRepositoryImpl @Inject constructor(private val api: DevPushApi) : DevPushRepository {
    override val arrivals: Flow<Unit> = PushArrivals.flow

    override suspend fun send(type: DevPushType): Either<DataSourceError, String> =
        Either.catch(onError = ApiErrorMapper::map) { api.send(type.toRequest()).id }

    override suspend fun status(id: String): Either<DataSourceError, DevPushOutcome> =
        Either.catch(onError = ApiErrorMapper::map) { api.status(id).toDomain() }
}

private fun DevPushType.toRequest() = when (this) {
    DevPushType.NEW_MATCHES -> DevPushRequest(type = "new_matches", count = TEST_COUNT)
    DevPushType.FEED_READY -> DevPushRequest(type = "feed_ready")
}

private fun DevPushDto.toDomain() = DevPushOutcome(
    state = when (state) {
        "sending" -> DevPushState.SENDING
        "sent" -> DevPushState.SENT
        "failed" -> DevPushState.FAILED
        else -> DevPushState.QUEUED
    },
    sent = sent,
    error = error,
)

/** What `npm run push:test` sends by default. */
private const val TEST_COUNT = 3L
