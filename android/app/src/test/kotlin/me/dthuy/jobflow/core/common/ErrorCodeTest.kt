package me.dthuy.jobflow.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ErrorCodeTest {
    @Test
    fun `every code has its own five-digit number`() {
        val numbers = ErrorCode.entries.map { it.number }

        assertEquals(numbers.size, numbers.toSet().size)
        numbers.forEach { assertEquals(it.toString(), 5, it.toString().length) }
    }

    @Test
    fun `failures the message cannot explain are numbered by where they happened`() {
        mapOf(
            DataSourceError.NetworkUnavailable to ErrorCode.NO_CONNECTION,
            DataSourceError.ServerUnavailable to ErrorCode.SERVER_UNAVAILABLE,
            DataSourceError.ApiRejected(ApiErrorCode.UNAVAILABLE) to ErrorCode.SERVER_UNAVAILABLE,
            DataSourceError.ApiRejected(ApiErrorCode.UNEXPECTED_ERROR) to ErrorCode.SERVER_ERROR,
            DataSourceError.ApiRejected(ApiErrorCode.UNKNOWN) to ErrorCode.API_REJECTED,
            DataSourceError.Incompatible to ErrorCode.API_INCOMPATIBLE,
            DataSourceError.StorageUnavailable to ErrorCode.STORAGE_FAILED,
            DataSourceError.Unexpected to ErrorCode.UNEXPECTED,
        ).forEach { (error, code) -> assertEquals(error.toString(), code, error.errorCode) }
    }

    @Test
    fun `failures whose message says what to do have no number`() {
        assertNull(DataSourceError.SessionExpired.errorCode)
        assertNull(DataSourceError.StorageFull.errorCode)
        assertNull(DataSourceError.ApiRejected(ApiErrorCode.VALIDATION_ERROR).errorCode)
    }
}
