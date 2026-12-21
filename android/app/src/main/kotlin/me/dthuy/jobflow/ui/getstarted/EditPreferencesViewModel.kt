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
import me.dthuy.jobflow.domain.repository.FeedRepository
import me.dthuy.jobflow.domain.repository.PreferencesRepository
import me.dthuy.jobflow.ui.components.toUiError

sealed interface EditPreferencesStatus {
    data object Loading : EditPreferencesStatus

    /** [sentence] is what the user wrote last time, ready to change. */
    data class Ready(val sentence: String) : EditPreferencesStatus

    data class LoadFailed(val error: UiError) : EditPreferencesStatus

    /** Stored; the screen closes. */
    data object Saved : EditPreferencesStatus
}

/** [form] is what the composer shows while [status] is [EditPreferencesStatus.Ready]. */
data class EditPreferencesState(
    val status: EditPreferencesStatus = EditPreferencesStatus.Loading,
    val form: GetStartedState = GetStartedState(),
) : UiState

sealed interface EditPreferencesIntent : UiIntent {
    data class Save(val sentence: String) : EditPreferencesIntent

    data object RetryLoad : EditPreferencesIntent
}

/**
 * MVI: loading, saving and closing move one status. A save replaces every preference with what the new sentence says,
 * as Get Started does, then syncs the feed so the Job tab shows that matching has started again.
 */
@HiltViewModel
class EditPreferencesViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val feedRepository: FeedRepository,
) : MviViewModel<EditPreferencesState, EditPreferencesIntent>(EditPreferencesState()) {
    init {
        load()
    }

    override fun handleIntent(intent: EditPreferencesIntent) {
        when (intent) {
            is EditPreferencesIntent.Save -> save(intent.sentence)
            EditPreferencesIntent.RetryLoad -> load()
        }
    }

    private fun load() {
        setState { copy(status = EditPreferencesStatus.Loading) }
        viewModelScope.launch {
            preferencesRepository.get().fold(
                onLeft = { setState { copy(status = EditPreferencesStatus.LoadFailed(it.toUiError())) } },
                onRight = { setState { copy(status = EditPreferencesStatus.Ready(it.aim.orEmpty())) } },
            )
        }
    }

    private fun save(sentence: String) {
        if (state.value.form.sending) return
        // The send button is off until there is a role, so this only guards a stray intent.
        val preferences = SentenceParser.parse(sentence).toPreferences() ?: return
        setState { copy(form = form.copy(sending = true, error = null)) }
        viewModelScope.launch {
            preferencesRepository.save(preferences).fold(
                onLeft = { setState { copy(form = form.copy(sending = false, error = it.toUiError())) } },
                onRight = {
                    // Best effort: the cache then says matching, and the Job tab polls until the new feed is ready.
                    // If it fails, the Job tab's own sync on its next visit catches up.
                    feedRepository.sync()
                    setState { copy(status = EditPreferencesStatus.Saved) }
                },
            )
        }
    }
}
