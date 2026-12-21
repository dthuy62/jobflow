package me.dthuy.jobflow.data.sync

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.data.push.PushNotifications
import me.dthuy.jobflow.domain.model.FeedOverview
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.testing.FakeFeedRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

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
    fun `a passing failure gives up after three retries until the next push or visit`() = runTest {
        val result = run(FakeFeedRepository(DataSourceError.ServerUnavailable.left()), attempts = 3)

        assertEquals(ListenableWorker.Result.failure(), result)
    }

    @Test
    fun `a push while a sync waits replaces it, so the newest matches are always read`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val workManager = WorkManager.getInstance(context)

        FeedSyncWorker.enqueue(workManager)
        val first = live(workManager).single().id
        FeedSyncWorker.enqueue(workManager)

        // KEEP would leave the first one waiting; REPLACE removes it, so only the new one is left.
        assertNotEquals(first, live(workManager).single().id)
    }

    @Test
    fun `a sync after a new-jobs push shows the unseen count the server answered`() = runTest {
        val repository =
            FakeFeedRepository(
                page.copy(overview = FeedOverview(newCount = 7, totalCount = 9, lastScanAt = null)).right(),
            )

        run(repository, alert = true)

        assertEquals(listOf("7 new jobs match you"), notifications().map { shadowOf(it).contentTitle.toString() })
    }

    @Test
    fun `a new-jobs push enqueued through WorkManager reaches the worker as an alert`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PushNotifications(context).createChannels()
        val repository =
            FakeFeedRepository(
                page.copy(overview = FeedOverview(newCount = 2, totalCount = 9, lastScanAt = null)).right(),
            )
        val configuration = Configuration.Builder()
            .setExecutor(SynchronousExecutor())
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(
                        appContext: Context,
                        workerClassName: String,
                        workerParameters: WorkerParameters,
                    ) = FeedSyncWorker(appContext, workerParameters, repository, PushNotifications(appContext))
                },
            )
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, configuration)
        val workManager = WorkManager.getInstance(context)

        FeedSyncWorker.enqueue(workManager, alert = true)
        WorkManagerTestInitHelper.getTestDriver(context)!!.setAllConstraintsMet(live(workManager).single().id)

        assertEquals(listOf("2 new jobs match you"), notifications().map { shadowOf(it).contentTitle.toString() })
    }

    @Test
    fun `a failed sync shows no alert, so a signed-out phone hears nothing`() = runTest {
        run(FakeFeedRepository(DataSourceError.SessionExpired.left()), alert = true)

        assertEquals(0, notifications().size)
    }

    @Test
    fun `a feed_ready sync shows no alert`() = runTest {
        run(
            FakeFeedRepository(
                page.copy(overview = FeedOverview(newCount = 7, totalCount = 9, lastScanAt = null)).right(),
            ),
        )

        assertEquals(0, notifications().size)
    }

    private fun live(workManager: WorkManager) =
        workManager.getWorkInfosForUniqueWork(FeedSyncWorker.UNIQUE_WORK_NAME).get().filterNot { it.state.isFinished }

    private fun notifications(): List<android.app.Notification> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        return shadowOf(manager).allNotifications
    }

    @Test
    fun `a signed out user is not retried`() = runTest {
        assertEquals(ListenableWorker.Result.failure(), run(FakeFeedRepository(DataSourceError.SessionExpired.left())))
    }

    private suspend fun run(
        repository: FakeFeedRepository,
        attempts: Int = 0,
        alert: Boolean = false,
    ): ListenableWorker.Result {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PushNotifications(context).createChannels()
        return TestListenableWorkerBuilder<FeedSyncWorker>(context)
            .setInputData(FeedSyncWorker.input(alert))
            .setRunAttemptCount(attempts)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(context: Context, className: String, params: WorkerParameters) =
                        FeedSyncWorker(context, params, repository, PushNotifications(context))
                },
            )
            .build()
            .doWork()
    }
}
