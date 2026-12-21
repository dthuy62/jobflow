package me.dthuy.jobflow.data.remote

import me.dthuy.jobflow.data.remote.dto.DeviceUpdateRequest
import me.dthuy.jobflow.data.remote.dto.FeedPageDto
import me.dthuy.jobflow.data.remote.dto.HealthDto
import me.dthuy.jobflow.data.remote.dto.JobDto
import me.dthuy.jobflow.data.remote.dto.PreferencesDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Endpoints of the hosted API (`contracts/` at the repo root). Calls throw on failure; repositories wrap them with
 * `Either.catch(onError = ApiErrorMapper::map) { ... }`.
 */
interface JobFlowApi {
    /** A [Response], because health answers 503 with a normal body when a dependency is down: see [healthOrThrow]. */
    @GET("api/v1/health")
    suspend fun getHealth(): Response<HealthDto>

    @GET("api/v1/me/preferences")
    suspend fun getPreferences(): PreferencesDto

    @GET("api/v1/feed")
    suspend fun getFeed(
        @Query("cursor") cursor: String? = null,
        // false: a background fetch that leaves the server's "new since last seen" count as it is.
        @Query("markSeen") markSeen: Boolean? = null,
    ): FeedPageDto

    @GET("api/v1/jobs/{jobId}")
    suspend fun getJob(@Path("jobId") jobId: String): JobDto

    /** Replaces every field; the answer is what the server stored. */
    @PUT("api/v1/me/preferences")
    suspend fun putPreferences(@Body preferences: PreferencesDto): PreferencesDto

    /** Where to push for the signed-in user: this install's FCM token. Answers 204. */
    @PUT("api/v1/me/devices/{installationId}")
    suspend fun putDevice(@Path("installationId") installationId: String, @Body request: DeviceUpdateRequest)
}
