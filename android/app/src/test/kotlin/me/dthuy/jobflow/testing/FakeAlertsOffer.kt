package me.dthuy.jobflow.testing

import kotlinx.coroutines.flow.MutableStateFlow
import me.dthuy.jobflow.domain.notifications.AlertsOffer

class FakeAlertsOffer(open: Boolean = true) : AlertsOffer {
    override val isOpen = MutableStateFlow(open)

    override suspend fun close() {
        isOpen.value = false
    }
}
