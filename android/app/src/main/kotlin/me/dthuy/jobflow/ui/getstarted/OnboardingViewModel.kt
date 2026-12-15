package me.dthuy.jobflow.ui.getstarted

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.mvi.MviViewModel
import me.dthuy.jobflow.core.mvi.UiIntent
import me.dthuy.jobflow.core.mvi.UiState
import me.dthuy.jobflow.domain.preferences.SentenceParser
import me.dthuy.jobflow.domain.preferences.toPreferences
import me.dthuy.jobflow.domain.repository.PreferencesRepository
import me.dthuy.jobflow.ui.components.toUiError

/** Whether a signed-in user still has to tell what they want before reaching the tabs. */
sealed interface OnboardingStatus {
    data object Checking : OnboardingStatus

    /** No preferences yet: show Get Started. */
    data object Required : OnboardingStatus

    data object Completed : OnboardingStatus

    /** The check itself failed; a known user must not be sent back to Get Started. */
    data class CheckFailed(val error: UiError) : OnboardingStatus
}

/** [form] is what [GetStartedContent] shows while [status] is [OnboardingStatus.Required]. */
data class OnboardingState(
    val status: OnboardingStatus = OnboardingStatus.Checking,
    val form: GetStartedState = GetStartedState(),
) : UiState

sealed interface OnboardingIntent : UiIntent {
    data class Send(val sentence: String) : OnboardingIntent

    data object RetryCheck : OnboardingIntent
}

/**
 * MVI: the check and the send move one status. The server decides who is new (empty preferences), never a flag on the
 * phone, so a reinstall or a guest who signs in lands in the right place.
 */
@HiltViewModel
class OnboardingViewModel @Inject constructor(private val repository: PreferencesRepository) :
    MviViewModel<OnboardingState, OnboardingIntent>(OnboardingState()) {
    init {
        checkPreferences()
    }

    override fun handleIntent(intent: OnboardingIntent) {
        when (intent) {
            is OnboardingIntent.Send -> send(intent.sentence)
            OnboardingIntent.RetryCheck -> checkPreferences()
        }
    }

    private fun checkPreferences() {
        setState { copy(status = OnboardingStatus.Checking) }
        viewModelScope.launch {
            repository.get().fold(
                onLeft = { setState { copy(status = OnboardingStatus.CheckFailed(it.toUiError())) } },
                onRight = {
                    val status = if (it.isEmpty) OnboardingStatus.Required else OnboardingStatus.Completed
                    setState { copy(status = status) }
                },
            )
        }
    }

    private fun send(sentence: String) {
        if (state.value.form.sending) return
        // The send button is off until there is a role, so this only guards a stray intent.
        val preferences = SentenceParser.parse(sentence).toPreferences() ?: return
        setState { copy(form = form.copy(sending = true, error = null)) }
        viewModelScope.launch {
            repository.save(preferences).fold(
                onLeft = { setState { copy(form = form.copy(sending = false, error = it.toUiError())) } },
                onRight = { setState { copy(status = OnboardingStatus.Completed) } },
            )
        }
    }
}
