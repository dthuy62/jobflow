package me.dthuy.jobflow.data.push.firebase

import androidx.work.WorkManager
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.tasks.await
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.getOrNull
import me.dthuy.jobflow.data.push.PushMessage
import me.dthuy.jobflow.data.push.PushNotifications
import me.dthuy.jobflow.data.push.PushTokenSource
import me.dthuy.jobflow.data.push.RegisterDeviceWorker
import me.dthuy.jobflow.data.sync.FeedSyncWorker
import timber.log.Timber

/**
 * Where FCM delivers. It only hands work to WorkManager: FCM gives a message about 20 seconds, and network work done
 * here is lost if the process dies.
 */
@AndroidEntryPoint
class JobFlowMessagingService : FirebaseMessagingService() {
    @Inject
    lateinit var notifications: PushNotifications

    override fun onNewToken(token: String) {
        RegisterDeviceWorker.enqueue(WorkManager.getInstance(applicationContext))
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val push = PushMessage.parse(message.data) ?: return
        FeedSyncWorker.enqueue(WorkManager.getInstance(applicationContext))
        if (push is PushMessage.NewMatches) notifications.showNewJobs(push.count)
    }
}

class FirebasePushTokenSource @Inject constructor() : PushTokenSource {
    override suspend fun token(): String? = Either.catch(onError = {
        Timber.w(it, "Could not read the FCM token")
    }) {
        FirebaseMessaging.getInstance().token.await()
    }.getOrNull()
}
