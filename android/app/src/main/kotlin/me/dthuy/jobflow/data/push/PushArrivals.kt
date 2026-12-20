package me.dthuy.jobflow.data.push

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Each push this process receives. Only the dev build's test button listens; an object because FCM creates the
 * messaging service, not Hilt.
 */
object PushArrivals {
    private val received =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val flow: SharedFlow<Unit> = received.asSharedFlow()

    fun record() {
        received.tryEmit(Unit)
    }
}
