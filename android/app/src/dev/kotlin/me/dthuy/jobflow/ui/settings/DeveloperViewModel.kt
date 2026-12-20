package me.dthuy.jobflow.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.domain.devpush.DevPushOutcome
import me.dthuy.jobflow.domain.devpush.DevPushRepository
import me.dthuy.jobflow.domain.devpush.DevPushState
import me.dthuy.jobflow.domain.devpush.DevPushType
import me.dthuy.jobflow.ui.components.toUiError

sealed interface DevPushStatus {
    data object Idle : DevPushStatus

    data object Sending : DevPushStatus

    data object Waiting : DevPushStatus

    data object Received : DevPushStatus

    data class SentNotReceived(val devices: Long) : DevPushStatus

    data object StillQueued : DevPushStatus

    data object StillSending : DevPushStatus

    data class Failed(val code: String) : DevPushStatus

    data class Error(val error: UiError) : DevPushStatus
}

@Immutable
data class DevPushUiState(
    val type: DevPushType = DevPushType.NEW_MATCHES,
    val status: DevPushStatus = DevPushStatus.Idle,
) {
    val busy: Boolean get() = status == DevPushStatus.Sending || status == DevPushStatus.Waiting
}

/** MVVM-lite, like Settings. No polling: the push arriving is the proof; the server is asked once, after the wait. */
@HiltViewModel
class DeveloperViewModel @Inject constructor(private val repository: DevPushRepository) : ViewModel() {
    private val _uiState = MutableStateFlow(DevPushUiState())
    val uiState: StateFlow<DevPushUiState> = _uiState.asStateFlow()

    fun onTypeChosen(type: DevPushType) = _uiState.update { it.copy(type = type) }

    fun onSend() {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(status = DevPushStatus.Sending) }
        viewModelScope.launch {
            // Listening before sending, so a push faster than the send's answer is not missed.
            // shortcut: any push counts, not only this one; fine while one developer taps one button.
            val arrival = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeoutOrNull(RECEIVE_WAIT) { repository.arrivals.first() }
            }
            val status = repository.send(_uiState.value.type).fold(
                onLeft = {
                    arrival.cancel()
                    DevPushStatus.Error(it.toUiError())
                },
                onRight = { id ->
                    _uiState.update { it.copy(status = DevPushStatus.Waiting) }
                    if (arrival.await() != null) {
                        DevPushStatus.Received
                    } else {
                        repository.status(id).fold(onLeft = {
                            DevPushStatus.Error(it.toUiError())
                        }, onRight = ::explain)
                    }
                },
            )
            _uiState.update { it.copy(status = status) }
        }
    }

    private fun explain(outcome: DevPushOutcome): DevPushStatus = when {
        outcome.error != null -> DevPushStatus.Failed(outcome.error)
        outcome.state == DevPushState.SENT -> DevPushStatus.SentNotReceived(outcome.sent)
        outcome.state == DevPushState.SENDING -> DevPushStatus.StillSending
        else -> DevPushStatus.StillQueued
    }

    private companion object {
        val RECEIVE_WAIT = 20.seconds
    }
}
