package me.dthuy.jobflow.core.mvi

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Everything the screen needs to render. Immutable, one per screen. */
interface UiState

/** Everything the user (or system) can ask the screen to do. A sealed hierarchy per screen. */
interface UiIntent

/**
 * Unidirectional data flow base for screens with non-trivial state.
 *
 *   View --onIntent--> ViewModel --setState--> [state] --> View
 *
 * Rules: the only public way in is [onIntent]; the only way to change state is [setState].
 * There is no effect channel: events the ViewModel raises live in [state] (ADR 18).
 */
abstract class MviViewModel<S : UiState, I : UiIntent>(initialState: S) : ViewModel() {
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<S> = _state.asStateFlow()

    fun onIntent(intent: I) = handleIntent(intent)

    protected abstract fun handleIntent(intent: I)

    protected fun setState(reduce: S.() -> S) = _state.update { it.reduce() }
}
