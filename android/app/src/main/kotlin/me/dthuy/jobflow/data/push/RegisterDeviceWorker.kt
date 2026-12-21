package me.dthuy.jobflow.data.push

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Duration
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.network.ApiErrorMapper
import me.dthuy.jobflow.data.auth.InstallationIdSource
import me.dthuy.jobflow.data.remote.JobFlowApi
import me.dthuy.jobflow.data.remote.dto.DeviceUpdateRequest
import timber.log.Timber

/**
 * Tells the server where to push for the signed-in user: `PUT /me/devices/{installationId}` with this install's FCM
 * token. Runs when FCM hands out a new token and each time a user is signed in (app start included), so a lost
 * registration repairs itself at the next start. Never logs the token.
 */
@HiltWorker
class RegisterDeviceWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val tokens: PushTokenSource,
    private val installations: InstallationIdSource,
    private val api: JobFlowApi,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val token = tokens.token()
        val installationId = installations.id()
        if (token == null || installationId == null) return retryOrGiveUp()
        return Either.catch(onError = ApiErrorMapper::map) {
            api.putDevice(installationId, DeviceUpdateRequest(token))
        }.fold(
            onLeft = { error ->
                Timber.tag(TAG).i("Registration failed (attempt %d): %s", runAttemptCount, error)
                when (error) {
                    DataSourceError.NetworkUnavailable, DataSourceError.ServerUnavailable -> retryOrGiveUp()
                    // Signed out or refused: the next sign-in or new token tries again.
                    else -> Result.failure()
                }
            },
            onRight = { Result.success() },
        )
    }

    private fun retryOrGiveUp(): Result = if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()

    companion object {
        private const val UNIQUE_WORK_NAME = "register-device"
        private const val TAG = "RegisterDevice"
        private const val MAX_RETRIES = 3
        private val BACKOFF_DELAY: Duration = Duration.ofSeconds(30)

        /** REPLACE: the newest token and user win over a registration still waiting. */
        fun enqueue(workManager: WorkManager) {
            val request = OneTimeWorkRequestBuilder<RegisterDeviceWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_DELAY)
                .build()
            workManager.enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}
