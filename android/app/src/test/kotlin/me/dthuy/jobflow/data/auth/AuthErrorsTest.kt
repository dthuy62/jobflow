package me.dthuy.jobflow.data.auth

import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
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
    fun `anything else is a sign-in to try again`() {
        listOf(
            DataSourceError.ApiRejected(ApiErrorCode.AUTH_UNAVAILABLE),
            DataSourceError.SessionExpired,
            DataSourceError.ServerUnavailable,
            DataSourceError.Incompatible,
            DataSourceError.StorageUnavailable,
            DataSourceError.Unexpected,
        ).forEach { assertEquals(it.toString(), AuthError.SignInFailed, it.toAuthError()) }
    }
}
