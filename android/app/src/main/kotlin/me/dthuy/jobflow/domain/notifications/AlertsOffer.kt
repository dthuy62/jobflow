package me.dthuy.jobflow.domain.notifications

import kotlinx.coroutines.flow.Flow

/** Whether the Job tab still offers new-job alerts. Asked once per install: closed when the user answers either way. */
interface AlertsOffer {
    val isOpen: Flow<Boolean>

    suspend fun close()
}
