package me.dthuy.jobflow.data.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.testing.FakeFeedRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedSyncWorkerTest {
    private val page = FeedPage(items = emptyList(), nextCursor = null, isMatching = false, overview = null)

    @Test
    fun `a background sync leaves the new count running`() = runTest {
        val repository = FakeFeedRepository(page.right())

        assertEquals(ListenableWorker.Result.success(), run(repository))
        assertEquals(listOf(FakeFeedRepository.SYNC), repository.calls)
    }

    @Test
    fun `a passing failure retries`() = runTest {
        assertEquals(
            ListenableWorker.Result.retry(),
            run(FakeFeedRepository(DataSourceError.NetworkUnavailable.left())),
        )
    }

    @Test
    fun `a passing failure gives up after three retries until the next period`() = runTest {
        val result = run(FakeFeedRepository(DataSourceError.ServerUnavailable.left()), attempts = 3)

        assertEquals(ListenableWorker.Result.failure(), result)
    }

    @Test
    fun `a signed out user is not retried`() = runTest {
        assertEquals(ListenableWorker.Result.failure(), run(FakeFeedRepository(DataSourceError.SessionExpired.left())))
    }

    private suspend fun run(repository: FakeFeedRepository, attempts: Int = 0): ListenableWorker.Result =
        TestListenableWorkerBuilder<FeedSyncWorker>(ApplicationProvider.getApplicationContext<Context>())
            .setRunAttemptCount(attempts)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(context: Context, className: String, params: WorkerParameters) =
                        FeedSyncWorker(context, params, repository)
                },
            )
            .build()
            .doWork()
}
