package me.dthuy.jobflow.core.network

import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.testing.contractFixture
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ApiErrorMapperTest {
    @Test
    fun `io exception maps to Unreachable`() {
        assertEquals(DataSourceError.NetworkUnavailable, ApiErrorMapper.map(IOException()))
    }

    @Test
    fun `http 401 maps to Unauthorized`() {
        assertEquals(DataSourceError.SessionExpired, ApiErrorMapper.map(httpError(401, errorBody("UNAUTHORIZED"))))
    }

    @Test
    fun `http 401 means sign in again, whatever its body says`() {
        assertEquals(DataSourceError.SessionExpired, ApiErrorMapper.map(httpError(401, "oops")))
    }

    @Test
    fun `http 4xx carries the API error code`() {
        assertEquals(
            DataSourceError.ApiRejected(ApiErrorCode.CONFLICT),
            ApiErrorMapper.map(httpError(409, errorBody("CONFLICT"))),
        )
        assertEquals(
            DataSourceError.ApiRejected(ApiErrorCode.SIGN_IN_REQUIRED),
            ApiErrorMapper.map(httpError(403, contractFixture("errors/sign-in-required.json"))),
        )
    }

    @Test
    fun `http 4xx with an unparseable body is rejected with UNKNOWN`() {
        assertEquals(DataSourceError.ApiRejected(ApiErrorCode.UNKNOWN), ApiErrorMapper.map(httpError(400, "oops")))
    }

    @Test
    fun `a 429 from in front of the API still means rate limited`() {
        assertEquals(
            DataSourceError.ApiRejected(ApiErrorCode.RATE_LIMITED),
            ApiErrorMapper.map(httpError(429, "Rate exceeded")),
        )
    }

    @Test
    fun `a 429 with the API's own code keeps that code`() {
        assertEquals(
            DataSourceError.ApiRejected(ApiErrorCode.QUOTA_EXCEEDED),
            ApiErrorMapper.map(httpError(429, contractFixture("errors/quota-exceeded.json"))),
        )
    }

    @Test
    fun `a 404 from in front of the API is not the item being gone, so screens keep Retry`() {
        assertEquals(
            DataSourceError.ApiRejected(ApiErrorCode.UNKNOWN),
            ApiErrorMapper.map(httpError(404, "<html>Not Found</html>")),
        )
    }

    @Test
    fun `a 408 or 425 from in front of the API can pass later, like a 5xx`() {
        assertEquals(DataSourceError.ServerUnavailable, ApiErrorMapper.map(httpError(408, "")))
        assertEquals(DataSourceError.ServerUnavailable, ApiErrorMapper.map(httpError(425, "<html>Too Early</html>")))
    }

    @Test
    fun `unknown API code maps to the UNKNOWN entry`() {
        assertEquals(
            DataSourceError.ApiRejected(ApiErrorCode.UNKNOWN),
            ApiErrorMapper.map(httpError(422, errorBody("FUTURE_CODE"))),
        )
    }

    @Test
    fun `http 5xx without an API code maps to ServerFailure`() {
        assertEquals(DataSourceError.ServerUnavailable, ApiErrorMapper.map(httpError(503, "oops")))
    }

    @Test
    fun `http 5xx with an API code is rejected with that code`() {
        assertEquals(
            DataSourceError.ApiRejected(ApiErrorCode.AUTH_UNAVAILABLE),
            ApiErrorMapper.map(httpError(503, contractFixture("errors/auth-unavailable.json"))),
        )
    }

    @Test
    fun `a timestamp the contract did not promise maps to Incompatible`() {
        val malformed = assertThrows(DateTimeParseException::class.java) { Instant.parse("yesterday") }

        assertEquals(DataSourceError.Incompatible, ApiErrorMapper.map(malformed))
    }

    @Test
    fun `serialization exception maps to Incompatible`() {
        assertEquals(DataSourceError.Incompatible, ApiErrorMapper.map(SerializationException("bad json")))
    }

    @Test
    fun `cancellation is rethrown`() {
        assertThrows(CancellationException::class.java) { ApiErrorMapper.map(CancellationException()) }
    }

    @Test
    fun `unexpected exception is rethrown in debug`() {
        assertThrows(IllegalStateException::class.java) { ApiErrorMapper.map(IllegalStateException()) }
    }

    private fun errorBody(code: String) = """{"error":{"code":"$code","message":"x"}}"""

    private fun httpError(status: Int, body: String) =
        HttpException(Response.error<Any>(status, body.toResponseBody("application/json".toMediaType())))
}
