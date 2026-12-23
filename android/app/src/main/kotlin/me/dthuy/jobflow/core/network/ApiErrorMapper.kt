package me.dthuy.jobflow.core.network

import java.io.IOException
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.CoreErrorMapper
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.ErrorMapper
import me.dthuy.jobflow.core.common.toApiErrorCode
import retrofit2.HttpException
import timber.log.Timber

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_NOT_FOUND = 404
private const val HTTP_TOO_MANY_REQUESTS = 429

// Request Timeout and Too Early: a proxy's answer about this attempt, not about the request itself.
private val HTTP_TRY_AGAIN = setOf(408, 425)
private val CLIENT_ERRORS = 400..499

/**
 * The hosted API's mapper: the only code that knows Retrofit, OkHttp and serialization exception types. It reads the
 * API's stable error code and hands anything else to [CoreErrorMapper]. Use it as
 * `Either.catch(onError = ApiErrorMapper::map) { api.call() }`.
 */
object ApiErrorMapper : ErrorMapper<Throwable, DataSourceError> {
    override fun map(error: Throwable): DataSourceError = when (error) {
        is CancellationException -> throw error
        is HttpException -> error.toHttpError()
        // Around an HTTP call every IO failure is the connection, never local storage.
        is IOException -> DataSourceError.NetworkUnavailable
        is SerializationException, is DateTimeParseException -> {
            Timber.w(error, "API response did not match the contract")
            DataSourceError.Incompatible
        }
        else -> CoreErrorMapper.map(error)
    }
}

// The API sends its stable error code with 4xx and 5xx statuses alike (AUTH_UNAVAILABLE is a 503), so the
// body is read for every failure; only a failure without a known code falls back to the status.
private fun HttpException.toHttpError(): DataSourceError {
    val status = code()
    val apiCode = apiErrorCode().toApiErrorCode()
    return when {
        status == HTTP_UNAUTHORIZED -> DataSourceError.SessionExpired
        apiCode != ApiErrorCode.UNKNOWN -> DataSourceError.ApiRejected(apiCode)
        // A proxy or the platform in front of the API can answer these too, without the API's body.
        status == HTTP_NOT_FOUND -> DataSourceError.ApiRejected(ApiErrorCode.NOT_FOUND)
        status == HTTP_TOO_MANY_REQUESTS -> DataSourceError.ApiRejected(ApiErrorCode.RATE_LIMITED)
        status in HTTP_TRY_AGAIN -> DataSourceError.ServerUnavailable
        status in CLIENT_ERRORS -> DataSourceError.ApiRejected(ApiErrorCode.UNKNOWN)
        else -> {
            Timber.w(this, "API failed with status %d", status)
            DataSourceError.ServerUnavailable
        }
    }
}

private fun HttpException.apiErrorCode(): String? {
    val body = response()?.errorBody()?.string() ?: return null
    return try {
        ApiJson.decodeFromString<ErrorResponseDto>(body).error.code
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
