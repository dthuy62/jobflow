package me.dthuy.jobflow.core.common

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CatchToEitherTest {
    @Test
    fun `values become Right and the first failure ends the stream as one Left`() = runBlocking {
        val stream = flow {
            emit(1)
            emit(2)
            error("disk")
        }

        val result = stream.catchToEither { "failed: ${it.message}" }.toList()

        assertEquals(listOf(Either.Right(1), Either.Right(2), Either.Left("failed: disk")), result)
    }

    @Test
    fun `cancellation is not turned into a value`() {
        val stream = flow<Int> { throw CancellationException("stop") }

        assertThrows(CancellationException::class.java) {
            runBlocking { stream.catchToEither { it }.toList() }
        }
    }

    @Test
    fun `fatal errors are not turned into values`() {
        val stream = flow<Int> { throw OutOfMemoryError() }

        assertThrows(OutOfMemoryError::class.java) {
            runBlocking { stream.catchToEither { it }.toList() }
        }
    }
}
