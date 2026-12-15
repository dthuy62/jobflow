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

/** Where a signed-in user starts: asking the server, Get Started, the tabs, or a failed check to retry. */
enum class StartStep { CHECKING, GET_STARTED, DONE, CHECK_FAILED }

data class StartState(
    val step: StartStep = StartStep.CHECKING,
    val screen: GetStartedState = GetStartedState(),
    val checkError: UiError? = null,
) : UiState

sealed interface StartIntent : UiIntent {
    data class Send(val sentence: String) : StartIntent

    data object CheckAgain : StartIntent
}

/**
 * MVI: the start check and the send share one step. The server decides who is new (empty preferences), never a flag on
 * the phone, so a reinstall or a guest who signs in lands in the right place.
 */
@HiltViewModel
class GetStartedViewModel @Inject constructor(private val repository: PreferencesRepository) :
    MviViewModel<StartState, StartIntent>(StartState()) {
    init {
        check()
    }

    override fun handleIntent(intent: StartIntent) {
        when (intent) {
            is StartIntent.Send -> send(intent.sentence)
            StartIntent.CheckAgain -> check()
        }
    }

    private fun check() {
        setState { copy(step = StartStep.CHECKING, checkError = null) }
        viewModelScope.launch {
            repository.get().fold(
                onLeft = { setState { copy(step = StartStep.CHECK_FAILED, checkError = it.toUiError()) } },
                onRight = { setState { copy(step = if (it.isEmpty) StartStep.GET_STARTED else StartStep.DONE) } },
            )
        }
    }

    private fun send(sentence: String) {
        if (state.value.screen.sending) return
        // The send button is off until there is a role, so this only guards a stray intent.
        val preferences = SentenceParser.parse(sentence).toPreferences() ?: return
        setState { copy(screen = screen.copy(sending = true, error = null)) }
        viewModelScope.launch {
            repository.save(preferences).fold(
                onLeft = { setState { copy(screen = screen.copy(sending = false, error = it.toUiError())) } },
                onRight = { setState { copy(step = StartStep.DONE) } },
            )
        }
    }
}
