package me.dthuy.jobflow.data.push

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import java.io.IOException
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.DeviceUpdateRequest
import me.dthuy.jobflow.data.remote.dto.FeedPageDto
import me.dthuy.jobflow.data.remote.dto.HealthDto
import me.dthuy.jobflow.data.remote.dto.JobDto
import me.dthuy.jobflow.data.remote.dto.PreferencesDto
import me.dthuy.jobflow.data.remote.dto.TrackerEntryDto
import me.dthuy.jobflow.data.remote.dto.TrackerPageDto
import me.dthuy.jobflow.data.remote.dto.TrackerUpdateRequest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.HttpException
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
class RegisterDeviceWorkerTest {
    @Test
    fun `sends this install's token to the server`() = runTest {
        val api = DevicesApi()

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(listOf("install-1" to DeviceUpdateRequest("token-1")), api.puts)
    }

    @Test
    fun `retries while FCM has no token yet`() = runTest {
        val api = DevicesApi()

        assertEquals(ListenableWorker.Result.retry(), run(api, token = null))
        assertEquals(emptyList<Pair<String, DeviceUpdateRequest>>(), api.puts)
    }

    @Test
    fun `retries a network failure`() = runTest {
        assertEquals(ListenableWorker.Result.retry(), run(DevicesApi { throw IOException("offline") }))
    }

    @Test
    fun `gives up after three retries`() = runTest {
        assertEquals(ListenableWorker.Result.failure(), run(DevicesApi { throw IOException("offline") }, attempts = 3))
    }

    @Test
    fun `does not retry when nobody is signed in, the next sign-in registers again`() = runTest {
        val unauthorized = DevicesApi { throw HttpException(Response.error<Unit>(401, "".toResponseBody())) }

        assertEquals(ListenableWorker.Result.failure(), run(unauthorized))
    }

    private suspend fun run(api: DevicesApi, token: String? = "token-1", attempts: Int = 0): ListenableWorker.Result =
        TestListenableWorkerBuilder<RegisterDeviceWorker>(ApplicationProvider.getApplicationContext<Context>())
            .setRunAttemptCount(attempts)
            .setWorkerFactory(
                object : WorkerFactory() {
                    override fun createWorker(context: Context, className: String, params: WorkerParameters) =
                        RegisterDeviceWorker(context, params, { token }, { "install-1" }, api)
                },
            )
            .build()
            .doWork()

    private class DevicesApi(private val answer: suspend () -> Unit = {}) : JobFlowApi {
        val puts = mutableListOf<Pair<String, DeviceUpdateRequest>>()

        override suspend fun putDevice(installationId: String, request: DeviceUpdateRequest) {
            answer()
            puts += installationId to request
        }

        override suspend fun getHealth(): Response<HealthDto> = error("not used")

        override suspend fun getPreferences(): PreferencesDto = error("not used")

        override suspend fun putPreferences(preferences: PreferencesDto): PreferencesDto = error("not used")

        override suspend fun getFeed(cursor: String?, markSeen: Boolean?): FeedPageDto = error("not used")

        override suspend fun getJob(jobId: String): JobDto = error("not used")

        override suspend fun putTracker(jobId: String, request: TrackerUpdateRequest): Response<TrackerEntryDto> =
            error("not used")

        override suspend fun deleteTracker(jobId: String, updatedAt: String) = error("not used")

        override suspend fun getTracker(cursor: String?, limit: Int?): TrackerPageDto = error("not used")
    }
}
