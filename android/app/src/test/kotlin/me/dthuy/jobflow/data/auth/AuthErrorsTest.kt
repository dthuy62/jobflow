package me.dthuy.jobflow.data.auth

import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.ErrorCode
import me.dthuy.jobflow.domain.auth.AuthError
import org.junit.Assert.assertEquals
import org.junit.Test

class AuthErrorsTest {
    @Test
    fun `no connection says so`() {
        assertEquals(AuthError.Network, DataSourceError.NetworkUnavailable.toAuthError())
    }

    @Test
    fun `too many requests says so`() {
        assertEquals(
            AuthError.TooManyAttempts,
            DataSourceError.ApiRejected(ApiErrorCode.RATE_LIMITED).toAuthError(),
        )
    }

    @Test
    fun `anything else is a sign-in to try again, numbered by where it failed`() {
        mapOf(
            DataSourceError.ApiRejected(ApiErrorCode.AUTH_UNAVAILABLE) to ErrorCode.AUTH_SERVER_UNAVAILABLE,
            DataSourceError.ApiRejected(ApiErrorCode.UNAUTHORIZED) to ErrorCode.API_REJECTED,
            DataSourceError.SessionExpired to ErrorCode.API_REJECTED,
            DataSourceError.ServerUnavailable to ErrorCode.SERVER_UNAVAILABLE,
            DataSourceError.Incompatible to ErrorCode.API_INCOMPATIBLE,
            DataSourceError.StorageUnavailable to ErrorCode.STORAGE_FAILED,
            DataSourceError.StorageFull to ErrorCode.STORAGE_FAILED,
            DataSourceError.Unexpected to ErrorCode.UNEXPECTED,
        ).forEach { (error, code) -> assertEquals(error.toString(), AuthError.SignInFailed(code), error.toAuthError()) }
    }
}
